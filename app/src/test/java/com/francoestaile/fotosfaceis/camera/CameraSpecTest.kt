package com.francoestaile.fotosfaceis.camera

import com.francoestaile.fotosfaceis.data.QualityOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraSpecTest {

    @Test
    fun `4k requested and supported resolves to uhd without warnings`() {
        val r = CameraSpec.resolveQuality(want4k = true, supportsUhd = true, supportsFhd = true, supportsLower = true)!!
        assertEquals(QualityTier.UHD, r.tier)
        assertFalse(r.warn4kUnsupported)
        assertFalse(r.warnQualityFallback)
    }

    @Test
    fun `4k requested without support falls back to fhd with warning`() {
        val r = CameraSpec.resolveQuality(want4k = true, supportsUhd = false, supportsFhd = true, supportsLower = true)!!
        assertEquals(QualityTier.FHD, r.tier)
        assertTrue(r.warn4kUnsupported)
    }

    @Test
    fun `4k requested without uhd or fhd falls back to lower with warning`() {
        val r = CameraSpec.resolveQuality(want4k = true, supportsUhd = false, supportsFhd = false, supportsLower = true)!!
        assertEquals(QualityTier.LOWER, r.tier)
        assertTrue(r.warn4kUnsupported)
    }

    @Test
    fun `no supported quality yields null`() {
        assertNull(CameraSpec.resolveQuality(want4k = true, supportsUhd = false, supportsFhd = false, supportsLower = false))
        assertNull(CameraSpec.resolveQuality(want4k = false, supportsUhd = false, supportsFhd = false, supportsLower = false))
    }

    @Test
    fun `1080p requested resolves to fhd when supported and lower with warning otherwise`() {
        val fhd = CameraSpec.resolveQuality(want4k = false, supportsUhd = true, supportsFhd = true, supportsLower = true)!!
        assertEquals(QualityTier.FHD, fhd.tier)
        assertFalse(fhd.warn4kUnsupported)
        assertFalse(fhd.warnQualityFallback)

        val noFhd = CameraSpec.resolveQuality(want4k = false, supportsUhd = false, supportsFhd = false, supportsLower = true)!!
        assertEquals(QualityTier.LOWER, noFhd.tier)
        assertTrue(noFhd.warnQualityFallback)
    }

    @Test
    fun `60 fps only when requested and supported`() {
        val ok = CameraSpec.resolveFps(want60 = true, supports60 = true)
        assertEquals(60, ok.fps)
        assertFalse(ok.warn60Unsupported)

        val unsupported = CameraSpec.resolveFps(want60 = true, supports60 = false)
        assertEquals(30, unsupported.fps)
        assertTrue(unsupported.warn60Unsupported)

        val notRequested = CameraSpec.resolveFps(want60 = false, supports60 = true)
        assertEquals(30, notRequested.fps)
        assertFalse(notRequested.warn60Unsupported)
    }

    @Test
    fun `bitrate grows with fps, tier and quality preset`() {
        val normal = CameraSpec.bitrateFor(QualityTier.FHD, 30, QualityOption.NORMAL)
        val high = CameraSpec.bitrateFor(QualityTier.FHD, 30, QualityOption.HIGH)
        val max = CameraSpec.bitrateFor(QualityTier.FHD, 30, QualityOption.MAX)
        assertEquals(20_000_000, normal)
        assertTrue(high > normal)
        assertTrue(max > high)
        // 1080p30 Alta ≈ 25 Mbps (faixa 20–25 Mbps do spec).
        assertTrue(high in 20_000_000..26_000_000)

        val fps60 = CameraSpec.bitrateFor(QualityTier.FHD, 60, QualityOption.NORMAL)
        assertTrue(fps60 > normal)
        assertEquals((normal * 1.5).toInt(), fps60)

        val uhd = CameraSpec.bitrateFor(QualityTier.UHD, 30, QualityOption.NORMAL)
        assertTrue(uhd > fps60)
        val lower = CameraSpec.bitrateFor(QualityTier.LOWER, 30, QualityOption.NORMAL)
        assertTrue(lower < normal)
    }

    @Test
    fun `bitrate is clamped to sane bounds`() {
        for (tier in QualityTier.entries) {
            for (fps in listOf(30, 60)) {
                for (q in QualityOption.entries) {
                    val b = CameraSpec.bitrateFor(tier, fps, q)
                    assertTrue("bitrate $b", b in 2_000_000..150_000_000)
                }
            }
        }
        assertEquals(20_000_000, CameraSpec.bitrateFor(QualityTier.FHD, 30, QualityOption.NORMAL))
    }
}
