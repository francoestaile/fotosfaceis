package com.francoestaile.fotosfaceis.frames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameTimeNavigatorTest {

    // Timestamps reais irregulares (VFR): um trecho a ~30 fps, um salto e outro a ~60 fps.
    private val vfr = longArrayOf(
        0, 33_333, 66_666, 100_000, 133_333, 166_666, 200_000,
        500_000, 508_333, 516_666, 525_000, 533_333, 541_666, 550_000,
        900_000, 1_200_000,
    )

    @Test
    fun `window keeps real frames within half a second around the center`() {
        val w = FrameTimeNavigator.window(vfr, 500_000L)
        // [0, 1_000_000] → todos até 900_000, exceto 1_200_000
        assertEquals(vfr.toList().dropLast(1), w)

        val narrow = FrameTimeNavigator.window(vfr, 100_000L, radiusUs = 50_000L)
        assertEquals(listOf(66_666L, 100_000L, 133_333L), narrow)

        val none = FrameTimeNavigator.window(vfr, 300_000L, radiusUs = 50_000L)
        assertEquals(emptyList<Long>(), none)
    }

    @Test
    fun `window includes the exact boundaries`() {
        val w = FrameTimeNavigator.window(longArrayOf(500_000, 600_000, 1_000_000), 1_000_000L)
        assertEquals(listOf(500_000L, 600_000L, 1_000_000L), w)
    }

    @Test
    fun `nearest uses real timestamps and prefers the earlier on ties`() {
        assertEquals(508_333L, FrameTimeNavigator.nearest(vfr, 510_000L))
        assertEquals(525_000L, FrameTimeNavigator.nearest(vfr, 525_000L))
        assertEquals(33_333L, FrameTimeNavigator.nearest(longArrayOf(0, 33_333, 66_666), 33_333L))
        // empate entre 0 e 100 → 50 fica igualmente distante → o mais cedo
        assertEquals(0L, FrameTimeNavigator.nearest(longArrayOf(0, 100), 50))
        assertNull(FrameTimeNavigator.nearest(longArrayOf(), 10))
    }

    @Test
    fun `nearest index in fine window`() {
        val w = listOf(200_000L, 500_000L, 508_333L, 516_666L, 525_000L)
        assertEquals(2, FrameTimeNavigator.nearestIndex(w, 507_000L))
        assertEquals(0, FrameTimeNavigator.nearestIndex(w, 0L))
        assertEquals(4, FrameTimeNavigator.nearestIndex(w, 999_999L))
        assertEquals(-1, FrameTimeNavigator.nearestIndex(emptyList(), 10L))
    }

    @Test
    fun `step moves exactly one real frame and clamps at ends`() {
        val w = listOf(500_000L, 508_333L, 516_666L)
        assertEquals(1, FrameTimeNavigator.step(w, 0, 1))
        assertEquals(2, FrameTimeNavigator.step(w, 1, 1))
        assertEquals(2, FrameTimeNavigator.step(w, 2, 1))
        assertEquals(1, FrameTimeNavigator.step(w, 2, -1))
        assertEquals(0, FrameTimeNavigator.step(w, 0, -1))
        assertEquals(1, FrameTimeNavigator.step(w, 1, 0))
        assertEquals(-1, FrameTimeNavigator.step(emptyList(), 0, 1))
    }

    @Test
    fun `index of timestamp finds the exact real frame`() {
        assertEquals(7, FrameTimeNavigator.indexOfTimestamp(vfr, 500_000L))
        assertEquals(8, FrameTimeNavigator.indexOfTimestamp(vfr, 509_000L))
        assertEquals(0, FrameTimeNavigator.indexOfTimestamp(vfr, -10L))
        assertEquals(15, FrameTimeNavigator.indexOfTimestamp(vfr, 5_000_000L))
        assertEquals(-1, FrameTimeNavigator.indexOfTimestamp(longArrayOf(), 10L))
    }
}
