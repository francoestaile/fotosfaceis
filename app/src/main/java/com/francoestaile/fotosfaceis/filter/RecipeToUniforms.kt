package com.francoestaile.fotosfaceis.filter

/**
 * Uniforms escalares já saneados/clampados para o fragment shader do [FilterRenderer].
 * A LUT em si (atlas 2D, tamanho, domínio) é ligada/desligada pelo renderer quando há lutId.
 */
data class FilterUniforms(
    val beauty: Float,
    val exposure: Float,
    val contrast: Float,
    val warmth: Float,
    val saturation: Float,
    val fade: Float,
    val grain: Float,
    val vignette: Float,
    val sharpness: Float,
    val denoise: Float,
    val clarity: Float,
    val sharpen: Float,
    val hdrStrength: Float,
    val lutIntensity: Float,
)

/**
 * Conversão pura [FilterRecipe] → [FilterUniforms], com clamp de todos os valores.
 * Valores não finitos (NaN/Infinity) caem no padrão seguro (0, ou 1 para intensidade de LUT).
 */
object RecipeToUniforms {

    fun from(recipe: FilterRecipe): FilterUniforms {
        val a = recipe.adjustments
        return FilterUniforms(
            beauty = clamp(a.beauty, 0f, 1f, 0f),
            exposure = clamp(a.exposure, -1f, 1f, 0f),
            contrast = clamp(a.contrast, -1f, 1f, 0f),
            warmth = clamp(a.warmth, -1f, 1f, 0f),
            saturation = clamp(a.saturation, -1f, 1f, 0f),
            fade = clamp(a.fade, 0f, 1f, 0f),
            grain = clamp(a.grain, 0f, 1f, 0f),
            vignette = clamp(a.vignette, 0f, 1f, 0f),
            sharpness = clamp(a.sharpness, 0f, 1f, 0f),
            denoise = clamp(a.denoise, 0f, 1f, 0f),
            clarity = clamp(a.clarity, 0f, 1f, 0f),
            sharpen = clamp(a.sharpen, 0f, 1f, 0f),
            hdrStrength = clamp(a.hdrStrength, 0f, 1f, 0f),
            lutIntensity = clamp(recipe.lutIntensity, 0f, 1f, 1f),
        )
    }

    /** Devolve uma cópia da receita com todos os ajustes dentro dos limites (e finitos). */
    fun sanitize(recipe: FilterRecipe): FilterRecipe {
        val u = from(recipe)
        return recipe.copy(
            lutIntensity = u.lutIntensity,
            adjustments = Adjustments(
                beauty = u.beauty,
                exposure = u.exposure,
                contrast = u.contrast,
                warmth = u.warmth,
                saturation = u.saturation,
                fade = u.fade,
                grain = u.grain,
                vignette = u.vignette,
                sharpness = u.sharpness,
                denoise = u.denoise,
                clarity = u.clarity,
                sharpen = u.sharpen,
                hdrStrength = u.hdrStrength,
            ),
        )
    }

    fun clamp(value: Float, min: Float, max: Float, default: Float = 0f): Float =
        if (!value.isFinite()) default else value.coerceIn(min, max)
}
