package com.francoestaile.fotosfaceis.frames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class SharpnessScorerTest {

    @Test
    fun `checkerboard scores much higher than smooth gradient`() {
        val sharp = SharpnessScorer.syntheticCheckerboard(64, 64, cell = 4)
        val blurry = SharpnessScorer.syntheticGradient(64, 64)
        val vSharp = SharpnessScorer.varianceOfLaplacian(sharp)
        val vBlurry = SharpnessScorer.varianceOfLaplacian(blurry)
        assertTrue("sharp=$vSharp deve ser > 0", vSharp > 0f)
        assertTrue("sharp=$vSharp deve ser >> blurry=$vBlurry", vSharp > vBlurry * 10f)
    }

    @Test
    fun `blurring a sharp image lowers its sharpness score`() {
        val sharp = SharpnessScorer.syntheticCheckerboard(96, 96, cell = 8)
        val blurred = SharpnessScorer.boxBlur(sharp, radius = 3)
        val before = SharpnessScorer.varianceOfLaplacian(sharp)
        val after = SharpnessScorer.varianceOfLaplacian(blurred)
        assertTrue("before=$before after=$after", after < before)
    }

    @Test
    fun `flat image and tiny images score zero`() {
        val flat = SharpnessScorer.LumaImage(32, 32, FloatArray(32 * 32) { 128f })
        assertEquals(0f, SharpnessScorer.varianceOfLaplacian(flat), 0f)
        val tiny = SharpnessScorer.LumaImage(2, 2, FloatArray(4) { 10f })
        assertEquals(0f, SharpnessScorer.varianceOfLaplacian(tiny), 0f)
    }

    @Test
    fun `downsample respects rowStride pixelStride and crop rectangle`() {
        // Buffer "NV12-like": pixelStride=2 (Y entrelaçado com UV), rowStride maior que a largura,
        // crop deslocado. Monta um padrão xadrez dentro do crop e 0 fora dele.
        val rowStride = 40
        val pixelStride = 2
        val cropLeft = 2
        val cropTop = 1
        val cropW = 16
        val cropH = 12
        val buf = ByteBuffer.allocate(rowStride * 20)
        for (y in 0 until 20) {
            for (x in 0 until 20) {
                val inCrop = x >= cropLeft && x < cropLeft + cropW && y >= cropTop && y < cropTop + cropH
                val v = if (inCrop) {
                    val cx = x - cropLeft
                    val cy = y - cropTop
                    if (((cx / 2) + (cy / 2)) % 2 == 0) 240 else 10
                } else {
                    0
                }
                buf.put(y * rowStride + x * pixelStride, v.toByte())
            }
        }
        val img = SharpnessScorer.downsampleYPlane(
            buf, cropLeft, cropTop, cropW, cropH, rowStride, pixelStride, targetWidth = 8,
        )
        assertNotNull(img)
        img!!
        assertEquals(8, img.width)
        assertEquals(6, img.height)
        assertTrue(SharpnessScorer.varianceOfLaplacian(img) > 100f)

        // A pontuação direta do plano é a mesma coisa.
        val score = SharpnessScorer.scoreYPlane(
            buf, cropLeft, cropTop, cropW, cropH, rowStride, pixelStride, targetWidth = 8,
        )
        assertEquals(SharpnessScorer.varianceOfLaplacian(img), score, 1e-3f)
    }

    @Test
    fun `downsample downsizes large frames to target width and rejects invalid args`() {
        val w = 1000
        val h = 400
        val buf = ByteBuffer.allocate(w * h)
        for (i in 0 until w * h) buf.put(i, if ((i % 2) == 0) 200.toByte() else 20.toByte())
        val img = SharpnessScorer.downsampleYPlane(buf, 0, 0, w, h, w, 1)
        assertNotNull(img)
        // passo = ceil(1000/480) = 3 → largura reduzida 333 (perto de 480), altura 400/3 = 133
        assertEquals(333, img!!.width)
        assertEquals(133, img.height)
        assertTrue(img.width <= SharpnessScorer.TARGET_WIDTH)

        assertNull(SharpnessScorer.downsampleYPlane(buf, 0, 0, 0, h, w, 1))
        assertNull(SharpnessScorer.downsampleYPlane(buf, -1, 0, 10, 10, w, 1))
        assertNull(SharpnessScorer.downsampleYPlane(buf, 0, 0, 10, 10, 0, 1))
        assertNull(SharpnessScorer.downsampleYPlane(buf, 0, 0, 10, 10, w, 0))
    }
}
