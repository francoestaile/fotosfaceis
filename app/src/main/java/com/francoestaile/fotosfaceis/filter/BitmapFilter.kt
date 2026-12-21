package com.francoestaile.fotosfaceis.filter

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import com.francoestaile.fotosfaceis.lut.LutAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pipeline offscreen reutilizável: bitmap de origem → textura 2D → [FilterRenderer] em FBO
 * (mesma dimensão da origem) → `glReadPixels` → bitmap ARGB_8888.
 *
 * Deve ser criado, usado e liberado ([release]) no thread com o contexto GL atual.
 * Erros de GL/bitmap viram null + [lastWarning]; [OutOfMemoryError] propaga para o
 * chamador tratar (ex.: tentar em resolução reduzida).
 */
class BitmapFilterPipeline {

    private val renderer = FilterRenderer()

    private var sourceTex = 0
    private var sourceW = 0
    private var sourceH = 0
    private var targetTex = 0
    private var targetFbo = 0
    private var targetW = 0
    private var targetH = 0
    private var released = false

    @Volatile
    var lastWarning: String? = null
        private set

    /**
     * Renderiza [source] com a [recipe] na [quality] pedida (LUT opcional já convertida em
     * [atlas]). [seed] = 0 (fixo, fotos). Devolve NOVO bitmap (o chamador recicla).
     */
    fun render(
        source: Bitmap,
        recipe: FilterRecipe,
        quality: FilterQuality,
        lutId: String?,
        atlas: LutAtlas?,
        seed: Float = 0f,
    ): Bitmap? {
        if (released || source.isRecycled || source.width <= 0 || source.height <= 0) return null
        val w = source.width
        val h = source.height
        if (!ensureSource(source)) return null
        if (!ensureTarget(w, h)) return null

        if (lutId != null && atlas != null) {
            if (!renderer.bindLut(lutId, atlas)) lastWarning = renderer.lastWarning
        } else {
            renderer.unbindLut()
        }

        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo)
            val result = renderer.render(
                inputTexture = sourceTex,
                inputKind = InputKind.TWO_D,
                recipe = recipe,
                quality = quality,
                viewportWidth = w,
                viewportHeight = h,
                inputWidth = w,
                inputHeight = h,
                texMatrix = FLIP_V_MATRIX,
                flipHorizontal = false,
                seed = seed,
            )
            if (result !is RenderResult.Rendered) {
                if (result is RenderResult.Failed) lastWarning = result.message
                return null
            }
            if (result.warning != null) lastWarning = result.warning

            val buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            buffer.position(0)
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
            val err = GLES20.glGetError()
            if (err != GLES20.GL_NO_ERROR) {
                lastWarning = "Aviso da GPU ao ler a imagem (0x${Integer.toHexString(err)})."
            }
            val bytes = buffer.array()
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val srcRow = (h - 1 - y) * w
                val dstRow = y * w
                for (x in 0 until w) {
                    val o = (srcRow + x) * 4
                    val r = bytes[o].toInt() and 0xFF
                    val g = bytes[o + 1].toInt() and 0xFF
                    val b = bytes[o + 2].toInt() and 0xFF
                    val a = bytes[o + 3].toInt() and 0xFF
                    pixels[dstRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao renderizar bitmap: ${t.message}")
            lastWarning = t.message
            return null
        } finally {
            runCatching { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0) }
        }
    }

    private fun ensureSource(source: Bitmap): Boolean {
        if (sourceTex != 0 && sourceW == source.width && sourceH == source.height) {
            // Reenvia o conteúdo (o bitmap pode ter mudado de dono entre chamadas).
        } else if (sourceTex == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            sourceTex = ids[0]
            if (sourceTex == 0) return false
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sourceTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        sourceW = source.width
        sourceH = source.height
        return true
    }

    private fun ensureTarget(w: Int, h: Int): Boolean {
        if (targetTex != 0 && targetFbo != 0 && targetW == w && targetH == h) return true
        releaseTarget()
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        targetTex = ids[0]
        if (targetTex == 0) return false
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, targetTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        val fboIds = IntArray(1)
        GLES20.glGenFramebuffers(1, fboIds, 0)
        targetFbo = fboIds[0]
        if (targetFbo == 0) return false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, targetTex, 0)
        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            lastWarning = "Framebuffer GL incompleto (0x${Integer.toHexString(status)})."
            releaseTarget()
            return false
        }
        targetW = w
        targetH = h
        return true
    }

    private fun releaseTarget() {
        runCatching { if (targetFbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(targetFbo), 0) }
        runCatching { if (targetTex != 0) GLES20.glDeleteTextures(1, intArrayOf(targetTex), 0) }
        targetFbo = 0
        targetTex = 0
        targetW = 0
        targetH = 0
    }

    /** Libera shaders, texturas e FBO. Chamar no thread do contexto GL. */
    fun release() {
        if (released) return
        released = true
        runCatching { renderer.release() }
        releaseTarget()
        runCatching { if (sourceTex != 0) GLES20.glDeleteTextures(1, intArrayOf(sourceTex), 0) }
        sourceTex = 0
        sourceW = 0
        sourceH = 0
    }

    private companion object {
        const val TAG = "BitmapFilterPipeline"

        /** Bitmap tem a linha 0 no topo; textura GL tem v=0 embaixo → inverte V. */
        val FLIP_V_MATRIX = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, -1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 1f, 0f, 1f,
        )
    }
}
