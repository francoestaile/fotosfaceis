package com.francoestaile.fotosfaceis.filter

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterRecipeTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `recipe serialization round trip preserves all fields`() {
        val recipe = FilterRecipe(
            schemaVersion = 1,
            presetId = null,
            lutId = "builtin:GrafiteRose.cube",
            lutIntensity = 0.65f,
            adjustments = Adjustments(
                beauty = 0.3f, exposure = -0.2f, contrast = 0.15f, warmth = 0.4f,
                saturation = -0.5f, fade = 0.2f, grain = 0.35f, vignette = 0.25f,
            ),
        )
        val text = json.encodeToString(FilterRecipe.serializer(), recipe)
        val back = json.decodeFromString(FilterRecipe.serializer(), text)
        assertEquals(recipe, back)
        assertEquals(0.65f, back.lutIntensity, 0f)
        assertNull(back.presetId)
    }

    @Test
    fun `default recipe uses natural preset and no lut`() {
        val recipe = FilterRecipe()
        assertEquals("natural", recipe.presetId)
        assertNull(recipe.lutId)
        assertEquals(0.70f, recipe.lutIntensity, 0f)
        assertEquals(Adjustments(), recipe.adjustments)
    }

    @Test
    fun `there are exactly eight presets with expected ids and names`() {
        assertEquals(8, Presets.all.size)
        assertEquals(
            listOf("super_hd", "natural", "quente", "filme", "suave", "noite", "vibrante", "pb"),
            Presets.all.map { it.id },
        )
        assertEquals(8, Presets.byId.size)
    }

    @Test
    fun `presets table matches spec values`() {
        val expected = mapOf(
            "super_hd" to Adjustments(
                beauty = 0.10f, exposure = 0.0f, contrast = 0.22f, warmth = 0.08f,
                saturation = 0.08f, fade = 0.0f, grain = 0.0f, vignette = 0.22f,
                clarity = 0.65f, sharpen = 0.55f, hdrStrength = 0.55f,
            ),
            "natural" to Adjustments(0.20f, 0.05f, 0.05f, 0.05f, 0.05f, 0f, 0f, 0f),
            "quente" to Adjustments(0.22f, 0.08f, 0.08f, 0.40f, 0.10f, 0.05f, 0f, 0.10f),
            "filme" to Adjustments(0.12f, 0f, 0.15f, 0.15f, -0.10f, 0.25f, 0.35f, 0.25f),
            "suave" to Adjustments(0.35f, 0.12f, -0.10f, 0.10f, -0.05f, 0.15f, 0f, 0.05f),
            "noite" to Adjustments(0.15f, 0.20f, 0.15f, -0.15f, 0.10f, 0.05f, 0.10f, 0.30f),
            "vibrante" to Adjustments(0.15f, 0.05f, 0.20f, 0.05f, 0.40f, 0f, 0f, 0.10f),
            "pb" to Adjustments(0.15f, 0f, 0.25f, 0f, -1.00f, 0.10f, 0.25f, 0.20f),
        )
        for (preset in Presets.all) {
            assertEquals("preset ${preset.id}", expected[preset.id], preset.adjustments)
        }
    }

    @Test
    fun `legacy recipe json without super hd fields loads with zero defaults`() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "presetId": "filme",
              "lutId": "builtin:ourolatino.cube",
              "lutIntensity": 0.8,
              "adjustments": {
                "beauty": 0.12,
                "exposure": 0.0,
                "contrast": 0.15,
                "warmth": 0.15,
                "saturation": -0.1,
                "fade": 0.25,
                "grain": 0.35,
                "vignette": 0.25
              }
            }
        """.trimIndent()
        val decoded = json.decodeFromString(FilterRecipe.serializer(), legacyJson)
        assertEquals("filme", decoded.presetId)
        assertEquals("builtin:ourolatino.cube", decoded.lutId)
        assertEquals(0.8f, decoded.lutIntensity, 0f)
        assertEquals(0f, decoded.adjustments.clarity, 0f)
        assertEquals(0f, decoded.adjustments.sharpen, 0f)
        assertEquals(0f, decoded.adjustments.hdrStrength, 0f)
    }

    @Test
    fun `applying super hd preset preserves current lut`() {
        val current = FilterRecipe(
            presetId = "natural",
            lutId = "builtin:NoirDourado.cube",
            lutIntensity = 0.6f,
            adjustments = Presets.natural.adjustments,
        )
        val applied = Presets.applyTo(current, Presets.superHd.id)
        assertEquals("super_hd", applied.presetId)
        assertEquals(Presets.superHd.adjustments, applied.adjustments)
        assertEquals(0.65f, applied.adjustments.clarity, 0f)
        assertEquals(0.55f, applied.adjustments.sharpen, 0f)
        assertEquals(0.55f, applied.adjustments.hdrStrength, 0f)
        assertEquals("builtin:NoirDourado.cube", applied.lutId)
        assertEquals(0.6f, applied.lutIntensity, 0f)
    }

    @Test
    fun `preset adjustments are within allowed bounds`() {
        for (p in Presets.all) {
            val a = p.adjustments
            assertTrue(p.id, a.beauty in 0f..1f)
            assertTrue(p.id, a.exposure in -1f..1f)
            assertTrue(p.id, a.contrast in -1f..1f)
            assertTrue(p.id, a.warmth in -1f..1f)
            assertTrue(p.id, a.saturation in -1f..1f)
            assertTrue(p.id, a.fade in 0f..1f)
            assertTrue(p.id, a.grain in 0f..1f)
            assertTrue(p.id, a.vignette in 0f..1f)
            assertTrue(p.id, a.clarity in 0f..1f)
            assertTrue(p.id, a.sharpen in 0f..1f)
            assertTrue(p.id, a.hdrStrength in 0f..1f)
            // Uniforms derivados também ficam dentro dos limites.
            val u = RecipeToUniforms.from(Presets.recipeFor(p.id))
            assertTrue(u.beauty in 0f..1f)
            assertTrue(u.saturation in -1f..1f)
            assertTrue(u.clarity in 0f..1f)
            assertTrue(u.sharpen in 0f..1f)
            assertTrue(u.hdrStrength in 0f..1f)
        }
    }

    @Test
    fun `applying code preset preserves current lut`() {
        val current = FilterRecipe(
            presetId = "suave",
            lutId = "user:abc",
            lutIntensity = 0.4f,
            adjustments = Adjustments(beauty = 0.9f),
        )
        val applied = Presets.applyTo(current, "pb")
        assertEquals("pb", applied.presetId)
        assertEquals(Presets.pb.adjustments, applied.adjustments)
        assertEquals("user:abc", applied.lutId)
        assertEquals(0.4f, applied.lutIntensity, 0f)
    }

    @Test
    fun `unknown preset id returns recipe unchanged`() {
        val recipe = FilterRecipe(presetId = "filme", adjustments = Presets.filme.adjustments)
        assertEquals(recipe, Presets.applyTo(recipe, "nao-existe"))
        assertNull(Presets.find("nao-existe"))
        assertNotNull(Presets.find("filme"))
    }

    @Test
    fun `recipe to uniforms clamps out of range values`() {
        val recipe = FilterRecipe(
            lutIntensity = 3.5f,
            adjustments = Adjustments(
                beauty = 9f, exposure = -4f, contrast = 2f, warmth = -8f,
                saturation = 5f, fade = -1f, grain = 7f, vignette = 2f,
                clarity = 1.8f, sharpen = -0.3f, hdrStrength = 2.5f,
            ),
        )
        val u = RecipeToUniforms.from(recipe)
        assertEquals(1f, u.beauty, 0f)
        assertEquals(-1f, u.exposure, 0f)
        assertEquals(1f, u.contrast, 0f)
        assertEquals(-1f, u.warmth, 0f)
        assertEquals(1f, u.saturation, 0f)
        assertEquals(0f, u.fade, 0f)
        assertEquals(1f, u.grain, 0f)
        assertEquals(1f, u.vignette, 0f)
        assertEquals(1f, u.clarity, 0f)
        assertEquals(0f, u.sharpen, 0f)
        assertEquals(1f, u.hdrStrength, 0f)
        assertEquals(1f, u.lutIntensity, 0f)
    }

    @Test
    fun `recipe to uniforms clamps negative values on lower bounds`() {
        val recipe = FilterRecipe(
            lutIntensity = -2f,
            adjustments = Adjustments(
                beauty = -1f, exposure = -9f, contrast = -9f, warmth = 9f,
                saturation = -9f, fade = 9f, grain = -3f, vignette = -0.5f,
            ),
        )
        val u = RecipeToUniforms.from(recipe)
        assertEquals(0f, u.beauty, 0f)
        assertEquals(-1f, u.exposure, 0f)
        assertEquals(-1f, u.contrast, 0f)
        assertEquals(1f, u.warmth, 0f)
        assertEquals(-1f, u.saturation, 0f)
        assertEquals(1f, u.fade, 0f)
        assertEquals(0f, u.grain, 0f)
        assertEquals(0f, u.vignette, 0f)
        assertEquals(0f, u.lutIntensity, 0f)
    }

    @Test
    fun `non finite values fall back to safe defaults`() {
        val recipe = FilterRecipe(
            lutIntensity = Float.NaN,
            adjustments = Adjustments(
                beauty = Float.NaN, exposure = Float.POSITIVE_INFINITY,
                contrast = Float.NEGATIVE_INFINITY, warmth = Float.NaN,
                saturation = Float.NaN, fade = Float.NaN, grain = Float.NaN, vignette = Float.NaN,
                clarity = Float.NaN, sharpen = Float.POSITIVE_INFINITY, hdrStrength = Float.NEGATIVE_INFINITY,
            ),
        )
        val u = RecipeToUniforms.from(recipe)
        assertEquals(0f, u.beauty, 0f)
        assertEquals(0f, u.exposure, 0f)
        assertEquals(0f, u.contrast, 0f)
        assertEquals(0f, u.warmth, 0f)
        assertEquals(0f, u.saturation, 0f)
        assertEquals(0f, u.fade, 0f)
        assertEquals(0f, u.grain, 0f)
        assertEquals(0f, u.vignette, 0f)
        assertEquals(0f, u.clarity, 0f)
        assertEquals(0f, u.sharpen, 0f)
        assertEquals(0f, u.hdrStrength, 0f)
        assertEquals(1f, u.lutIntensity, 0f)
    }

    @Test
    fun `sanitize produces recipe within bounds`() {
        val dirty = FilterRecipe(
            lutIntensity = 1.7f,
            adjustments = Adjustments(beauty = -2f, exposure = 2f, grain = Float.NaN),
        )
        val clean = RecipeToUniforms.sanitize(dirty)
        assertEquals(1f, clean.lutIntensity, 0f)
        assertEquals(0f, clean.adjustments.beauty, 0f)
        assertEquals(1f, clean.adjustments.exposure, 0f)
        assertEquals(0f, clean.adjustments.grain, 0f)
        assertEquals(dirty.presetId, clean.presetId)
        assertEquals(dirty.lutId, clean.lutId)
    }
}
