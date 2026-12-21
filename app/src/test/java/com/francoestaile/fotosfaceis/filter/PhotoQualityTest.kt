package com.francoestaile.fotosfaceis.filter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoQualityTest {
    @Test
    fun `lut selected default is seventy percent`() {
        assertEquals(0.70f, FilterRecipe().lutIntensity)
    }

    @Test
    fun `new quality adjustments sanitize`() {
        val recipe = FilterRecipe(adjustments = Adjustments(sharpness = 1.5f, denoise = -0.5f))
        val sanitized = RecipeToUniforms.sanitize(recipe)
        assertEquals(1f, sanitized.adjustments.sharpness)
        assertEquals(0f, sanitized.adjustments.denoise)
    }

    @Test
    fun `presets have natural beauty values`() {
        val natural = Presets.natural.adjustments.beauty
        val suave = Presets.suave.adjustments.beauty
        assertTrue(natural in 0f..1f)
        assertTrue(suave in natural..1f)
    }
}
