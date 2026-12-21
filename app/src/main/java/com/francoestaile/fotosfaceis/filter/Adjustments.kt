package com.francoestaile.fotosfaceis.filter

import kotlinx.serialization.Serializable

/**
 * Ajustes finos do filtro. Limites (em [FilterRecipes] / [RecipeToUniforms]):
 * beauty 0..1, exposure/contrast/warmth/saturation -1..1,
 * fade/grain/vignette/sharpness/denoise/clarity/sharpen/hdrStrength 0..1.
 */
@Serializable
data class Adjustments(
    val beauty: Float = 0f,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val warmth: Float = 0f,
    val saturation: Float = 0f,
    val fade: Float = 0f,
    val grain: Float = 0f,
    val vignette: Float = 0f,
    val sharpness: Float = 0.15f,
    val denoise: Float = 0.10f,
    val clarity: Float = 0f,
    val sharpen: Float = 0f,
    val hdrStrength: Float = 0f,
)
