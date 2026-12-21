package com.francoestaile.fotosfaceis.frames

import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Nitidez de quadros pela variância do Laplaciano no plano Y reduzido.
 * Tudo em Kotlin puro (FloatArray) para ser testável em JVM; a extração do plano Y
 * (crop/stride/pixelStride) fica em [downsampleYPlane].
 */
object SharpnessScorer {

    /** Largura alvo do plano Y reduzido (por média de blocos). */
    const val TARGET_WIDTH = 480

    data class LumaImage(val width: Int, val height: Int, val luma: FloatArray)

    /**
     * Lê o plano Y (buffer, rowStride, pixelStride, cropRetângulo) e reduz por média de
     * blocos até ~[targetWidth] de largura. Devolve null se os parâmetros forem inválidos.
     */
    fun downsampleYPlane(
        yBuffer: ByteBuffer,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rowStride: Int,
        pixelStride: Int,
        targetWidth: Int = TARGET_WIDTH,
    ): LumaImage? {
        if (cropWidth <= 0 || cropHeight <= 0 || rowStride <= 0 || pixelStride <= 0) return null
        if (cropLeft < 0 || cropTop < 0) return null
        val step = (cropWidth + targetWidth - 1) / targetWidth
        val s = step.coerceAtLeast(1)
        val outW = (cropWidth / s).coerceAtLeast(1)
        val outH = (cropHeight / s).coerceAtLeast(1)
        val out = FloatArray(outW * outH)
        val limit = yBuffer.limit()
        val dup = yBuffer.duplicate()
        dup.position(0)
        try {
            val area = (s * s).toFloat()
            for (oy in 0 until outH) {
                val baseY = cropTop + oy * s
                val rowBase = oy * outW
                for (ox in 0 until outW) {
                    val baseX = cropLeft + ox * s
                    var sum = 0f
                    for (dy in 0 until s) {
                        val y = baseY + dy
                        if (y < 0) continue
                        val rowStart = y * rowStride
                        for (dx in 0 until s) {
                            val x = baseX + dx
                            val idx = rowStart + x * pixelStride
                            if (idx in 0 until limit) {
                                sum += (dup.get(idx).toInt() and 0xFF).toFloat()
                            }
                        }
                    }
                    out[rowBase + ox] = sum / area
                }
            }
        } catch (_: Throwable) {
            return null
        }
        return LumaImage(outW, outH, out)
    }

    /**
     * Variância do Laplaciano (kernel de 4 vizinhos: 4*centro - cima - baixo - esquerda - direita)
     * sobre os pixels internos. Valores maiores = mais nítido. Imagens menores que 3×3 → 0.
     */
    fun varianceOfLaplacian(image: LumaImage): Float {
        val w = image.width
        val h = image.height
        if (w < 3 || h < 3) return 0f
        val l = image.luma
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            val row = y * w
            val up = row - w
            val down = row + w
            for (x in 1 until w - 1) {
                val idx = row + x
                val lap = 4f * l[idx] - l[up + x] - l[down + x] - l[idx - 1] - l[idx + 1]
                sum += lap
                sumSq += lap.toDouble() * lap.toDouble()
                n++
            }
        }
        if (n == 0) return 0f
        val mean = sum / n
        val variance = sumSq / n - mean * mean
        return if (variance.isFinite() && variance > 0.0) variance.toFloat() else 0f
    }

    fun varianceOfLaplacian(luma: FloatArray, width: Int, height: Int): Float =
        varianceOfLaplacian(LumaImage(width, height, luma))

    /** Pontuação direta de um plano Y (usado durante a decodificação). */
    fun scoreYPlane(
        yBuffer: ByteBuffer,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rowStride: Int,
        pixelStride: Int,
        targetWidth: Int = TARGET_WIDTH,
    ): Float {
        val img = downsampleYPlane(
            yBuffer, cropLeft, cropTop, cropWidth, cropHeight,
            rowStride, pixelStride, targetWidth,
        ) ?: return 0f
        return varianceOfLaplacian(img)
    }

    /** Aplica um desfoque box de raio [radius] (para testes e uso opcional). */
    fun boxBlur(image: LumaImage, radius: Int): LumaImage {
        if (radius <= 0) return image
        val w = image.width
        val h = image.height
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                var count = 0
                for (dy in -radius..radius) {
                    val yy = (y + dy).coerceIn(0, h - 1)
                    for (dx in -radius..radius) {
                        val xx = (x + dx).coerceIn(0, w - 1)
                        sum += image.luma[yy * w + xx]
                        count++
                    }
                }
                out[y * w + x] = sum / count
            }
        }
        return LumaImage(w, h, out)
    }

    /** Imagem sintética: tabuleiro/xadrez de alto contraste (nítida por construção). */
    fun syntheticCheckerboard(width: Int, height: Int, cell: Int = 8, low: Float = 20f, high: Float = 235f): LumaImage {
        val data = FloatArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val on = ((x / cell) + (y / cell)) % 2 == 0
                data[y * width + x] = if (on) high else low
            }
        }
        return LumaImage(width, height, data)
    }

    /** Imagem sintética: gradiente suave (borrada por construção). */
    fun syntheticGradient(width: Int, height: Int): LumaImage {
        val data = FloatArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                data[y * width + x] = 40f + 150f * (x + y).toFloat() / (width + height).toFloat()
            }
        }
        return LumaImage(width, height, data)
    }

    @Suppress("unused")
    private fun approxEquals(a: Float, b: Float, eps: Float = 1e-3f): Boolean = abs(a - b) <= eps
}
