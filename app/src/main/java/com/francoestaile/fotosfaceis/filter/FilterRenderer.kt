package com.francoestaile.fotosfaceis.filter

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.util.Log
import com.francoestaile.fotosfaceis.lut.LutAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/** LUT pronta para uso na GPU: id estável + atlas 2D (gerado em thread de background). */
data class LutBinding(val id: String, val atlas: LutAtlas)

sealed interface RenderResult {
    data class Rendered(
        val usedFallbackShader: Boolean,
        val lutApplied: Boolean,
        val warning: String? = null,
    ) : RenderResult

    data class Failed(val message: String) : RenderResult
}

/**
 * Renderiza o pipeline de filtro em um framebuffer já vinculado (FBO ou surface do preview),
 * usando o contexto GL atual do thread chamador. Deve ser criado e usado no mesmo thread/contexto
 * GL; chame [release] antes de destruir o contexto.
 *
 * - Programas cacheados por (entrada OES/2D, qualidade, HAS_LUT).
 * - No máximo 2 atlas de LUT em memória (texturas GL), com remoção do mais antigo.
 * - Falha de compilação do shader → shader de passagem (sem filtro) + aviso, nunca crash.
 */
class FilterRenderer {

    private data class ProgramKey(
        val input: InputKind,
        val quality: FilterQuality,
        val hasLut: Boolean,
    )

    private class LutTexture(val textureId: Int, val atlas: LutAtlas)

    private val programs = HashMap<ProgramKey, ShaderProgram>()
    private val fallbackPrograms = HashMap<InputKind, ShaderProgram>()
    private val lutTextures = object : LinkedHashMap<String, LutTexture>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LutTexture>?): Boolean =
            size > MAX_LUT_ATLASES
    }

    private var boundLutId: String? = null
    private var released = false

    @Volatile
    var lastWarning: String? = null
        private set

    private val positionBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 2)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

    private val texCoordBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 2)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    private val identityMatrix = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    /**
     * Vincula (ou remove, com null) a LUT a ser aplicada nos próximos [render].
     * Consulta `GL_MAX_TEXTURE_SIZE`: se o atlas não couber, não vincula, define
     * [lastWarning] e retorna false (o chamador mostra a mensagem amigável).
     */
    fun bindLut(lutId: String?, atlas: LutAtlas?): Boolean {
        if (released) return false
        if (lutId == null || atlas == null) {
            boundLutId = null
            lastWarning = null
            return true
        }
        val existing = lutTextures[lutId]
        if (existing != null) {
            boundLutId = lutId
            lastWarning = null
            return true
        }
        val maxSize = queryMaxTextureSize()
        if (maxSize > 0 && (atlas.width > maxSize || atlas.height > maxSize)) {
            boundLutId = null
            lastWarning = "Esta LUT é grande demais para a GPU deste aparelho (${atlas.width}x${atlas.height} > $maxSize)."
            return false
        }
        // Garante espaço: remove a textura mais antiga antes de inserir a nova.
        while (lutTextures.size >= MAX_LUT_ATLASES) {
            val it = lutTextures.entries.iterator()
            if (!it.hasNext()) break
            val eldest = it.next()
            deleteTexture(eldest.value.textureId)
            it.remove()
        }
        val textureId = uploadLutTexture(atlas)
        if (textureId == 0) {
            boundLutId = null
            lastWarning = "Não foi possível enviar a LUT para a GPU."
            return false
        }
        lutTextures[lutId] = LutTexture(textureId, atlas)
        boundLutId = lutId
        lastWarning = null
        return true
    }

    fun unbindLut() {
        boundLutId = null
    }

    fun currentLutId(): String? = boundLutId

    /**
     * Renderiza o filtro da [recipe] na textura [inputTexture] para o framebuffer atual
     * (previamente vinculado pelo chamador), com viewport [viewportWidth]×[viewportHeight].
     *
     * @param inputWidth/inputHeight dimensões da textura de entrada (para texel size e raio da pele).
     * @param texMatrix matriz 4x4 (column-major) de coordenadas de textura; null = identidade.
     * @param flipHorizontal espelha horizontalmente na saída (ex.: selfie espelhada no arquivo).
     * @param seed semente do grão: fixa (0) em fotos; animada com o tempo em vídeo.
     */
    fun render(
        inputTexture: Int,
        inputKind: InputKind,
        recipe: FilterRecipe,
        quality: FilterQuality,
        viewportWidth: Int,
        viewportHeight: Int,
        inputWidth: Int,
        inputHeight: Int,
        texMatrix: FloatArray? = null,
        flipHorizontal: Boolean = false,
        seed: Float = 0f,
    ): RenderResult {
        if (released) return RenderResult.Failed("Renderizador já foi liberado.")
        if (viewportWidth <= 0 || viewportHeight <= 0) return RenderResult.Failed("Dimensões de saída inválidas.")
        if (inputWidth <= 0 || inputHeight <= 0) return RenderResult.Failed("Dimensões da entrada inválidas.")
        if (inputTexture == 0) return RenderResult.Failed("Textura de entrada inválida.")

        val uniforms = RecipeToUniforms.from(recipe)
        val lutTexture = boundLutId?.let { lutTextures[it] }
        val wantsLut = lutTexture != null && uniforms.lutIntensity > 0.0001f

        var warning: String? = null
        var usedFallback = false
        var lutApplied = wantsLut

        val key = ProgramKey(inputKind, quality, wantsLut)
        var program: ShaderProgram? = programs[key]
        if (program == null) {
            val compiled = ShaderProgram.compile(
                ShaderSource.vertex(),
                ShaderSource.fragment(inputKind, quality, wantsLut),
                "filtro(${inputKind.define},${quality.define},lut=$wantsLut)",
            )
            if (compiled != null) {
                programs[key] = compiled
                program = compiled
            } else {
                warning = "O filtro não pôde ser compilado nesta GPU; a imagem será exibida sem efeito."
            }
        }
        if (program == null) {
            usedFallback = true
            lutApplied = false
            var fb = fallbackPrograms[inputKind]
            if (fb == null) {
                fb = ShaderProgram.compile(
                    ShaderSource.vertex(),
                    ShaderSource.passthroughFragment(inputKind),
                    "passagem(${inputKind.define})",
                )
                if (fb != null) fallbackPrograms[inputKind] = fb
            }
            program = fb
        }
        if (program == null) {
            val msg = "Não foi possível desenhar nesta GPU."
            lastWarning = listOfNotNull(warning, msg).joinToString(" ")
            return RenderResult.Failed(lastWarning!!)
        }

        val p = program
        val matrix = if (texMatrix != null && texMatrix.size == 16) texMatrix else identityMatrix
        val inputTarget = if (inputKind == InputKind.OES) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D

        return try {
            GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            GLES20.glDisable(GLES20.GL_STENCIL_TEST)
            GLES20.glColorMask(true, true, true, true)

            GLES20.glUseProgram(p.id)
            val aPosition = p.attrib("aPosition")
            val aTexCoord = p.attrib("aTexCoord")
            if (aPosition >= 0) {
                GLES20.glEnableVertexAttribArray(aPosition)
                GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, positionBuffer)
            }
            if (aTexCoord >= 0) {
                GLES20.glEnableVertexAttribArray(aTexCoord)
                GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)
            }

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(inputTarget, inputTexture)
            GLES20.glUniform1i(p.uniform("uTexture"), 0)
            GLES20.glUniformMatrix4fv(p.uniform("uTexMatrix"), 1, false, matrix, 0)
            GLES20.glUniform1f(p.uniform("uFlip"), if (flipHorizontal) 1f else 0f)

            if (!usedFallback) {
                GLES20.glUniform2f(p.uniform("uTexelSize"), 1f / inputWidth, 1f / inputHeight)
                val radiusPx = max(1f, min(inputWidth, inputHeight) * BEAUTY_RADIUS_FRACTION)
                GLES20.glUniform2f(p.uniform("uBeautyRadius"), radiusPx / inputWidth, radiusPx / inputHeight)
                GLES20.glUniform2f(p.uniform("uViewport"), viewportWidth.toFloat(), viewportHeight.toFloat())
                GLES20.glUniform1f(p.uniform("uAspect"), viewportWidth.toFloat() / viewportHeight.toFloat())
                GLES20.glUniform1f(p.uniform("uBeauty"), uniforms.beauty)
                GLES20.glUniform1f(p.uniform("uExposure"), uniforms.exposure)
                GLES20.glUniform1f(p.uniform("uContrast"), uniforms.contrast)
                GLES20.glUniform1f(p.uniform("uWarmth"), uniforms.warmth)
                GLES20.glUniform1f(p.uniform("uSaturation"), uniforms.saturation)
                GLES20.glUniform1f(p.uniform("uFade"), uniforms.fade)
                GLES20.glUniform1f(p.uniform("uGrain"), uniforms.grain)
                GLES20.glUniform1f(p.uniform("uVignette"), uniforms.vignette)
                GLES20.glUniform1f(p.uniform("uSharpness"), uniforms.sharpness)
                GLES20.glUniform1f(p.uniform("uDenoise"), uniforms.denoise)
                GLES20.glUniform1f(p.uniform("uClarity"), uniforms.clarity)
                GLES20.glUniform1f(p.uniform("uSharpen"), uniforms.sharpen)
                GLES20.glUniform1f(p.uniform("uHdrStrength"), uniforms.hdrStrength)
                GLES20.glUniform1f(p.uniform("uSeed"), seed)

                if (lutApplied && lutTexture != null) {
                    val atlas = lutTexture.atlas
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture.textureId)
                    GLES20.glUniform1i(p.uniform("uLut"), 1)
                    GLES20.glUniform1f(p.uniform("uLutIntensity"), uniforms.lutIntensity)
                    GLES20.glUniform1f(p.uniform("uLutSize"), atlas.size.toFloat())
                    GLES20.glUniform2f(p.uniform("uLutGrid"), atlas.cols.toFloat(), atlas.rows.toFloat())
                    GLES20.glUniform3f(
                        p.uniform("uLutDomainMin"),
                        atlas.domainMin[0], atlas.domainMin[1], atlas.domainMin[2],
                    )
                    GLES20.glUniform3f(
                        p.uniform("uLutDomainMax"),
                        atlas.domainMax[0], atlas.domainMax[1], atlas.domainMax[2],
                    )
                }
            }

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            if (aPosition >= 0) GLES20.glDisableVertexAttribArray(aPosition)
            if (aTexCoord >= 0) GLES20.glDisableVertexAttribArray(aTexCoord)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(inputTarget, 0)
            GLES20.glUseProgram(0)

            val glError = GLES20.glGetError()
            if (glError != GLES20.GL_NO_ERROR) {
                val glWarning = "Aviso da GPU ao desenhar (0x${Integer.toHexString(glError)})."
                warning = listOfNotNull(warning, glWarning).joinToString(" ")
            }
            lastWarning = warning
            RenderResult.Rendered(usedFallback, lutApplied, warning)
        } catch (t: Throwable) {
            Log.w(TAG, "erro ao renderizar: ${t.message}")
            val msg = "Falha ao renderizar a imagem (${t.message ?: "erro desconhecido"})."
            lastWarning = msg
            RenderResult.Failed(msg)
        }
    }

    /** Libera programas e texturas de LUT. Chamar no thread do contexto GL antes de destruí-lo. */
    fun release() {
        if (released) return
        released = true
        runCatching { programs.values.forEach { it.release() } }
        runCatching { fallbackPrograms.values.forEach { it.release() } }
        programs.clear()
        fallbackPrograms.clear()
        runCatching {
            for (entry in lutTextures.values) deleteTexture(entry.textureId)
        }
        lutTextures.clear()
        boundLutId = null
    }

    private fun queryMaxTextureSize(): Int {
        return try {
            val arr = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, arr, 0)
            arr[0]
        } catch (_: Throwable) {
            0
        }
    }

    private fun uploadLutTexture(atlas: LutAtlas): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texture = ids[0]
        if (texture == 0) return 0
        try {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val bytes = atlas.rgbaBytes()
            val buffer = ByteBuffer.allocateDirect(bytes.size)
                .order(ByteOrder.nativeOrder())
                .put(bytes)
                .apply { position(0) }
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                atlas.width,
                atlas.height,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                buffer,
            )
            val error = GLES20.glGetError()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            if (error != GLES20.GL_NO_ERROR) {
                deleteTexture(texture)
                return 0
            }
            return texture
        } catch (_: Throwable) {
            deleteTexture(texture)
            return 0
        }
    }

    private fun deleteTexture(textureId: Int) {
        if (textureId == 0) return
        runCatching { GLES20.glDeleteTextures(1, intArrayOf(textureId), 0) }
    }

    companion object {
        private const val TAG = "FilterRenderer"
        const val MAX_LUT_ATLASES = 2

        /** Raio espacial da suavização de pele como fração da menor dimensão da imagem. */
        private const val BEAUTY_RADIUS_FRACTION = 0.012f
    }
}
