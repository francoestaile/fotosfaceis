package com.francoestaile.fotosfaceis.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class PresetSliderTest {

    @Test
    fun `unipolar stepping advances by exact one percent and clamps`() {
        assertEquals(0.61f, stepSliderPercent(0.60f, +1, 0f..1f), 0.0001f)
        assertEquals(0.59f, stepSliderPercent(0.60f, -1, 0f..1f), 0.0001f)
        assertEquals(0.0f, stepSliderPercent(0.0f, -1, 0f..1f), 0.0001f)
        assertEquals(1.0f, stepSliderPercent(1.0f, +1, 0f..1f), 0.0001f)
        assertEquals(0.61f, stepSliderPercent(0.598f, +1, 0f..1f), 0.0001f)
    }

    @Test
    fun `bipolar stepping respects negative and positive bounds`() {
        assertEquals(-0.99f, stepSliderPercent(-1.0f, +1, -1f..1f), 0.0001f)
        assertEquals(-1.0f, stepSliderPercent(-1.0f, -1, -1f..1f), 0.0001f)
        assertEquals(0.0f, stepSliderPercent(-0.01f, +1, -1f..1f), 0.0001f)
        assertEquals(1.0f, stepSliderPercent(1.0f, +1, -1f..1f), 0.0001f)
    }
}
