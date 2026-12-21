package com.francoestaile.fotosfaceis.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoCaptureLogicTest {
    @Test
    fun `crop respects three four nine sixteen and square`() {
        val p34 = PhotoCaptureLogic.cropForAspect(4000, 3000, 3, 4)
        assertEquals(2250, p34.width)
        val p916 = PhotoCaptureLogic.cropForAspect(4000, 3000, 9, 16)
        assertEquals(1687, p916.width)
        val square = PhotoCaptureLogic.cropForAspect(4000, 3000, 1, 1)
        assertEquals(3000, square.width)
        assertEquals(3000, square.height)
    }

    @Test
    fun `rotation and mirror matrix`() {
        assertEquals(90, PhotoCaptureLogic.normalizedRotation(450))
        assertEquals(270, PhotoCaptureLogic.normalizedRotation(-90))
        assertTrue(PhotoCaptureLogic.mirrorMatrixFor(true, true))
        assertFalse(PhotoCaptureLogic.mirrorMatrixFor(false, true))
        assertFalse(PhotoCaptureLogic.mirrorMatrixFor(true, false))
    }

    @Test
    fun `photo name and queue limit`() {
        assertTrue(PhotoCaptureLogic.photoFileName(1_700_000_000_000).startsWith("FOTO_"))
        assertTrue(PhotoCaptureLogic.queueCanAccept(2))
        assertFalse(PhotoCaptureLogic.queueCanAccept(3))
    }
}
