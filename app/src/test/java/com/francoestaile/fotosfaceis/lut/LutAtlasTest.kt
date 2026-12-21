package com.francoestaile.fotosfaceis.lut

import org.junit.Assert.assertEquals
import org.junit.Test

class LutAtlasTest {

    private fun gradientLut(n: Int): CubeLut {
        val data = FloatArray(n * n * n * 3)
        val d = (n - 1).toFloat()
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val idx = ((b * n + g) * n + r) * 3
            data[idx] = r / d
            data[idx + 1] = g / d
            data[idx + 2] = b / d
        }
        return CubeLut(n, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), data)
    }

    @Test
    fun `grid size is ceil of square root`() {
        assertEquals(5, LutAtlas.gridSize(17))
        assertEquals(6, LutAtlas.gridSize(32))
        assertEquals(8, LutAtlas.gridSize(64))
        assertEquals(9, LutAtlas.gridSize(65))
    }

    @Test
    fun `atlas dimensions and pixel placement match the grid layout`() {
        val n = 4
        val atlas = LutAtlas.build(gradientLut(n))
        assertEquals(n, atlas.size)
        assertEquals(2, atlas.cols)
        assertEquals(2, atlas.rows)
        assertEquals(8, atlas.width)
        assertEquals(8, atlas.height)
        assertEquals(64, atlas.pixels.size)

        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val argb = atlas.pixelAt(r, g, b)
            val alpha = (argb ushr 24) and 0xFF
            val red = (argb ushr 16) and 0xFF
            val green = (argb ushr 8) and 0xFF
            val blue = argb and 0xFF
            assertEquals(0xFF, alpha)
            assertEquals(Math.round(r * 255f / (n - 1)), red)
            assertEquals(Math.round(g * 255f / (n - 1)), green)
            assertEquals(Math.round(b * 255f / (n - 1)), blue)
        }
    }

    @Test
    fun `slice coordinates map into the right grid cell`() {
        val n = 3 // grid 2x2: fatias 0,1 / 2,3(não usada)
        val atlas = LutAtlas.build(gradientLut(n))
        assertEquals(2, atlas.cols)
        assertEquals(6, atlas.width)
        assertEquals(6, atlas.height)
        // Slice b=2 fica na linha 1, coluna 0 → pixel (r, n+g)
        val argb = atlas.pixelAt(1, 2, 2)
        val idx = ((2 * n + 2) * n + 1) * 3
        val lut = gradientLut(n)
        assertEquals(Math.round(lut.data[idx] * 255), (argb ushr 16) and 0xFF)
        assertEquals(Math.round(lut.data[idx + 1] * 255), (argb ushr 8) and 0xFF)
        assertEquals(Math.round(lut.data[idx + 2] * 255), argb and 0xFF)
        // Direto no array: x = col*n+r = 1, y = row*n+g = 5
        assertEquals(atlas.pixels[5 * atlas.width + 1], argb)
    }

    @Test
    fun `rgba bytes are ordered r g b a per pixel`() {
        val n = 2
        val atlas = LutAtlas.build(gradientLut(n))
        val bytes = atlas.rgbaBytes()
        assertEquals(atlas.width * atlas.height * 4, bytes.size)
        val pixel = atlas.pixels[0]
        assertEquals((pixel shr 16) and 0xFF, bytes[0].toInt() and 0xFF)
        assertEquals((pixel shr 8) and 0xFF, bytes[1].toInt() and 0xFF)
        assertEquals(pixel and 0xFF, bytes[2].toInt() and 0xFF)
        assertEquals(0xFF, bytes[3].toInt() and 0xFF)
    }

    @Test
    fun `values outside zero one are clamped and non finite are zero`() {
        val n = 2
        val data = floatArrayOf(
            -1f, 2f, Float.NaN,
            0.5f, 0.5f, 0.5f,
            0.5f, 0.5f, 0.5f,
            0.5f, 0.5f, 0.5f,
            0.5f, 0.5f, 0.5f,
            0.5f, 0.5f, 0.5f,
            0.5f, 0.5f, 0.5f,
            1f, 1f, Float.POSITIVE_INFINITY,
        )
        val atlas = LutAtlas.build(CubeLut(2, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), data))
        val first = atlas.pixelAt(0, 0, 0)
        assertEquals(0xFF, (first ushr 24) and 0xFF)
        assertEquals(0, (first ushr 16) and 0xFF)
        assertEquals(255, (first ushr 8) and 0xFF)
        assertEquals(0, first and 0xFF)
        val last = atlas.pixelAt(1, 1, 1)
        assertEquals(255, (last ushr 16) and 0xFF)
        assertEquals(255, (last ushr 8) and 0xFF)
        assertEquals(0, last and 0xFF)
    }
}
