package com.francoestaile.fotosfaceis.filter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import com.francoestaile.fotosfaceis.lut.LutAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Renderiza um bitmap de teste (cartão com tons de pele, escala de cinza e cores)
 * pelo [FilterRenderer] offscreen em `LIGHT` e `PHOTO`, para a tela de Diagnóstico.
 * Nunca lança: erros viram [DiagnosticsResult.error].
 */
object TestPatternRenderer {

    private const val TAG = "TestPatternRenderer"

    data class DiagnosticsResult(
        val light: Bitmap?,
        val photo: Bitmap?,
        val info: GlInfo?,
        val lutWarning: String?,
        val error: String?,
    )

    fun render(
        recipe: FilterRecipe,
        lutId: String?,
        atlas: LutAtlas?,
        width: Int = 480,
        height: Int = 360,
    ): DiagnosticsResult {
        val ctx = GlOffscreenContext("DiagGl")
        return try {
            val result = ctx.runOrNull {
                renderOnCurrentContext(recipe, lutId, atlas, width, height) { ctx.info }
            }
            result ?: DiagnosticsResult(null, null, ctx.info, null, "Não foi possível iniciar o OpenGL ES offscreen neste aparelho.")
        } catch (t: Throwable) {
            Log.w(TAG, "diagnóstico falhou: ${t.message}")
            DiagnosticsResult(null, null, ctx.info, null, "Falha ao renderizar o teste: ${t.message ?: "erro desconhecido"}")
        } finally {
            ctx.release()
        }
    }

    private fun renderOnCurrentContext(
        recipe: FilterRecipe,
        lutId: String?,
        atlas: LutAtlas?,
        width: Int,
        height: Int,
        infoProvider: () -> GlInfo?,
    ): DiagnosticsResult {
        val renderer = FilterRenderer()
        val source = createTestBitmap(width, height)
        var sourceTex = 0
        var targetTex = 0
        var fbo = 0
        var lutWarning: String? = null
        try {
            val texIds = IntArray(2)
            GLES20.glGenTextures(2, texIds, 0)
            sourceTex = texIds[0]
            targetTex = texIds[1]
            if (sourceTex == 0 || targetTex == 0) {
                return DiagnosticsResult(null, null, infoProvider(), null, "Não foi possível criar texturas GL.")
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sourceTex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, targetTex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )

            val fboIds = IntArray(1)
            GLES20.glGenFramebuffers(1, fboIds, 0)
            fbo = fboIds[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, targetTex, 0,
            )
            val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                return DiagnosticsResult(null, null, infoProvider(), null, "Framebuffer GL incompleto (0x${Integer.toHexString(status)}).")
            }

            if (lutId != null && atlas != null) {
                if (!renderer.bindLut(lutId, atlas)) {
                    lutWarning = renderer.lastWarning
                }
            }

            val light = renderOne(renderer, sourceTex, recipe, FilterQuality.LIGHT, width, height, fbo)
            val photo = renderOne(renderer, sourceTex, recipe, FilterQuality.PHOTO, width, height, fbo)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            return DiagnosticsResult(light, photo, infoProvider(), lutWarning, null)
        } catch (t: Throwable) {
            Log.w(TAG, "erro no diagnóstico: ${t.message}")
            return DiagnosticsResult(null, null, infoProvider(), lutWarning, "Falha ao renderizar o teste: ${t.message ?: "erro desconhecido"}")
        } finally {
            runCatching { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0) }
            runCatching { renderer.release() }
            runCatching { if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0) }
            runCatching { if (sourceTex != 0 || targetTex != 0) GLES20.glDeleteTextures(2, intArrayOf(sourceTex, targetTex), 0) }
            runCatching { source.recycle() }
        }
    }

    private fun renderOne(
        renderer: FilterRenderer,
        sourceTex: Int,
        recipe: FilterRecipe,
        quality: FilterQuality,
        width: Int,
        height: Int,
        fbo: Int,
    ): Bitmap? {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        val result = renderer.render(
            inputTexture = sourceTex,
            inputKind = InputKind.TWO_D,
            recipe = recipe,
            quality = quality,
            viewportWidth = width,
            viewportHeight = height,
            inputWidth = width,
            inputHeight = height,
            texMatrix = FLIP_V_MATRIX,
            flipHorizontal = false,
            seed = 0f,
        )
        if (result !is RenderResult.Rendered) return null
        val buffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        buffer.position(0)
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
        val bytes = buffer.array()
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val srcRow = (height - 1 - y) * width
            val dstRow = y * width
            for (x in 0 until width) {
                val o = (srcRow + x) * 4
                val r = bytes[o].toInt() and 0xFF
                val g = bytes[o + 1].toInt() and 0xFF
                val b = bytes[o + 2].toInt() and 0xFF
                val a = bytes[o + 3].toInt() and 0xFF
                pixels[dstRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return runCatching { Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888) }.getOrNull()
    }

    /** Cartão de teste sintético: gradiente, rosto em tom de pele, escala de cinza e barras de cor. */
    fun createTestBitmap(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bg = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(Color.rgb(40, 92, 132), Color.rgb(168, 140, 96), Color.rgb(64, 42, 86)),
                null, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)

        val w = width.toFloat()
        val h = height.toFloat()
        // Rosto estilizado em tom de pele (gera máscara de pele no shader)
        val face = Paint().apply { color = Color.rgb(224, 172, 140); isAntiAlias = true }
        canvas.drawOval(w * 0.12f, h * 0.14f, w * 0.48f, h * 0.82f, face)
        val shadow = Paint().apply { color = Color.rgb(176, 120, 96); isAntiAlias = true }
        canvas.drawOval(w * 0.15f, h * 0.52f, w * 0.45f, h * 0.80f, shadow)
        val eye = Paint().apply { color = Color.rgb(40, 32, 30); isAntiAlias = true }
        canvas.drawOval(w * 0.20f, h * 0.38f, w * 0.27f, h * 0.44f, eye)
        canvas.drawOval(w * 0.34f, h * 0.38f, w * 0.41f, h * 0.44f, eye)
        val lip = Paint().apply { color = Color.rgb(186, 72, 82); isAntiAlias = true }
        canvas.drawOval(w * 0.24f, h * 0.62f, w * 0.37f, h * 0.68f, lip)

        // Escala de cinza (10 degraus)
        for (i in 0 until 10) {
            val v = (255 * i / 9)
            val p = Paint().apply { color = Color.rgb(v, v, v) }
            val left = w * 0.55f + (w * 0.40f) * i / 10f
            val right = w * 0.55f + (w * 0.40f) * (i + 1) / 10f
            canvas.drawRect(left, h * 0.12f, right, h * 0.30f, p)
        }
        // Barras de cor saturadas
        val colors = intArrayOf(
            Color.rgb(230, 40, 40), Color.rgb(240, 150, 30), Color.rgb(240, 220, 50),
            Color.rgb(50, 190, 80), Color.rgb(40, 140, 230), Color.rgb(140, 70, 200),
        )
        for (i in colors.indices) {
            val p = Paint().apply { color = colors[i] }
            val left = w * 0.55f + (w * 0.40f) * i / colors.size
            val right = w * 0.55f + (w * 0.40f) * (i + 1) / colors.size
            canvas.drawRect(left, h * 0.34f, right, h * 0.52f, p)
        }
        // Texto para avaliar nitidez/contraste
        val text = Paint().apply {
            color = Color.WHITE
            textSize = h * 0.085f
            isAntiAlias = true
            isFakeBoldText = true
        }
        canvas.drawText("Fotos Fáceis", w * 0.55f, h * 0.66f, text)
        val small = Paint().apply {
            color = Color.rgb(20, 20, 24)
            textSize = h * 0.055f
            isAntiAlias = true
        }
        canvas.drawText("Teste de filtro 123", w * 0.55f, h * 0.76f, small)
        return bitmap
    }

    /** Matriz column-major que inverte V (Bitmap tem linha 0 no topo; textura GL tem v=0 embaixo). */
    private val FLIP_V_MATRIX = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, -1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 1f, 0f, 1f,
    )
}
