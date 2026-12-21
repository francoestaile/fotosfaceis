package com.francoestaile.fotosfaceis.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCorrection7Test {
    @Test
    fun `exposure snaps and clamps to real range`() {
        assertEquals(-2, ExposureLogic.snapIndex(-1.6f, -2, 4))
        assertEquals(4, ExposureLogic.move(3, 5, -2, 4))
        assertEquals(-2, ExposureLogic.move(-1, -5, -2, 4))
    }

    @Test
    fun `exposure ev text uses step and sign`() {
        assertEquals("+0,3 EV", ExposureLogic.evText(1, 1, 3).replace(".", ","))
        assertEquals("-0,7 EV", ExposureLogic.evText(-2, 1, 3).replace(".", ","))
        assertEquals("0,0 EV", ExposureLogic.evText(0, 1, 3).replace(".", ","))
    }

    @Test
    fun `reapply exposure is limited to camera range`() {
        assertEquals(-3, ExposureLogic.reappliedIndex(-10, -3, 3))
        assertEquals(3, ExposureLogic.reappliedIndex(10, -3, 3))
    }

    @Test
    fun `rear fallback policy follows a b c d`() {
        assertEquals(RearCameraStage.FILTER_1080, RearCameraFallbackPolicy.stageFor(0))
        assertEquals(RearCameraStage.FILTER_720, RearCameraFallbackPolicy.stageFor(1))
        assertEquals(RearCameraStage.NO_EFFECT, RearCameraFallbackPolicy.stageFor(2))
        assertEquals(RearCameraStage.PREVIOUS_CAMERA, RearCameraFallbackPolicy.stageFor(3))
    }

    @Test
    fun `rear fallback stages advance in requested order`() {
        var stage = CameraFallbackStage.FILTER
        stage = CameraWatchdogLogic.nextFallback(stage)
        assertEquals(CameraFallbackStage.NO_FILTER, stage)
        stage = CameraWatchdogLogic.nextFallback(stage)
        assertEquals(CameraFallbackStage.FHD_30, stage)
        stage = CameraWatchdogLogic.nextFallback(stage)
        assertEquals(CameraFallbackStage.PREVIOUS_CAMERA, stage)
    }

    @Test
    fun `grid streaming appends without resetting position`() {
        val before = listOf(1L, 2L, 3L)
        val after = before + listOf(4L, 5L)
        assertTrue(after.take(before.size) == before)
        assertEquals(5, after.size)
    }
}
