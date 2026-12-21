package com.francoestaile.fotosfaceis.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

object CameraCapabilityLogic {
    fun front4kDisabled(frontSupportsUhd: Boolean, backSupportsUhd: Boolean): Boolean =
        !frontSupportsUhd && backSupportsUhd
}

class CameraCapabilityTest {
    @Test
    fun `front 4k disabled only when back supports uhd`() {
        assertTrue(CameraCapabilityLogic.front4kDisabled(frontSupportsUhd = false, backSupportsUhd = true))
        assertFalse(CameraCapabilityLogic.front4kDisabled(frontSupportsUhd = true, backSupportsUhd = true))
        assertFalse(CameraCapabilityLogic.front4kDisabled(frontSupportsUhd = false, backSupportsUhd = false))
    }
}
