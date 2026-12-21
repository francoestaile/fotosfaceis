package com.francoestaile.fotosfaceis.lut

import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Atlas 2D da LUT 3D (sem `sampler3D`): grade de fatias de azul, cada fatia N×N.
 * `cols = rows = ceil(sqrt(N))`, largura/altura = cols*N / rows*N pixels RGBA8.
 *
 * Layout dos pixels (linha 0 = y 0, usado como v=0 na textura GL):
 * fatia b na célula (col = b % cols, row = b / cols); dentro da fatia,
 * x = col*N + r, y = row*N + g.
 */
class LutAtlas(
    val size: Int,
    val cols: Int,
    val rows: Int,
    val width: Int,
    val height: Int,
    /** Pixels ARGB_8888 (alfa sempre 0xFF), row-major. */
    val pixels: IntArray,
    val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
    val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f),
) {
    @Volatile
    private var rgbaCache: ByteArray? = null

    /** Lê o pixel do atlas correspondente a (r, g, b) inteiros da LUT. */
    fun pixelAt(r: Int, g: Int, b: Int): Int {
        val col = b % cols
        val row = b / cols
        return pixels[(row * size + g) * width + (col * size + r)]
    }

    /** Bytes RGBA (ordem aceita por glTexImage2D com GL_RGBA/GL_UNSIGNED_BYTE). */
    fun rgbaBytes(): ByteArray {
        rgbaCache?.let { return it }
        val out = ByteArray(pixels.size * 4)
        for (i in pixels.indices) {
            val p = pixels[i]
            val o = i * 4
            out[o] = ((p ushr 16) and 0xFF).toByte()
            out[o + 1] = ((p ushr 8) and 0xFF).toByte()
            out[o + 2] = (p and 0xFF).toByte()
            out[o + 3] = ((p ushr 24) and 0xFF).toByte()
        }
        rgbaCache = out
        return out
    }

    companion object {
        fun gridSize(size: Int): Int = ceil(sqrt(size.toDouble())).toInt().coerceAtLeast(1)

        fun build(lut: CubeLut): LutAtlas {
            val n = lut.size
            val cols = gridSize(n)
            val rows = cols
            val width = cols * n
            val height = rows * n
            val pixels = IntArray(width * height)
            val data = lut.data
            for (b in 0 until n) {
                val col = b % cols
                val row = b / cols
                for (g in 0 until n) {
                    val y = row * n + g
                    for (r in 0 until n) {
                        val idx = ((b * n + g) * n + r) * 3
                        val rv = toByte(data[idx])
                        val gv = toByte(data[idx + 1])
                        val bv = toByte(data[idx + 2])
                        pixels[y * width + (col * n + r)] =
                            (0xFF shl 24) or (rv shl 16) or (gv shl 8) or bv
                    }
                }
            }
            return LutAtlas(
                size = n,
                cols = cols,
                rows = rows,
                width = width,
                height = height,
                pixels = pixels,
                domainMin = lut.domainMin.copyOf(),
                domainMax = lut.domainMax.copyOf(),
            )
        }

        private fun toByte(v: Float): Int {
            if (!v.isFinite()) return 0
            return (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
    }
}
