package com.francoestaile.fotosfaceis.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraBindTest {
    @Test
    fun `bind queue stages are serial`() {
        val stages = mutableListOf<CameraFallbackStage>()
        var stage = CameraFallbackStage.FILTER
        repeat(5) {
            stages += stage
            stage = CameraWatchdogLogic.nextFallback(stage)
        }
        assertEquals(listOf(
            CameraFallbackStage.FILTER,
            CameraFallbackStage.NO_FILTER,
            CameraFallbackStage.FHD_30,
            CameraFallbackStage.PREVIOUS_CAMERA,
            CameraFallbackStage.STOP,
        ), stages)
    }

    @Test
    fun `horizontal swipe ignores vertical gesture`() {
        assertTrue(CameraSwipeLogic.isHorizontal(50f, 10f))
        assertFalse(CameraSwipeLogic.isHorizontal(20f, 40f))
        assertFalse(CameraSwipeLogic.isHorizontal(10f, 5f))
        assertTrue(CameraSwipeLogic.isHorizontal(-60f, 15f))
    }

    @Test
    fun `watchdog advances exactly through fallback stages`() {
        assertEquals(CameraFallbackStage.NO_FILTER, CameraWatchdogLogic.nextFallback(CameraFallbackStage.FILTER))
        assertEquals(CameraFallbackStage.FHD_30, CameraWatchdogLogic.nextFallback(CameraFallbackStage.NO_FILTER))
        assertEquals(CameraFallbackStage.PREVIOUS_CAMERA, CameraWatchdogLogic.nextFallback(CameraFallbackStage.FHD_30))
        assertEquals(CameraFallbackStage.STOP, CameraWatchdogLogic.nextFallback(CameraFallbackStage.PREVIOUS_CAMERA))
    }
}
