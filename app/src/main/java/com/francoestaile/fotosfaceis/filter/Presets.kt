package com.francoestaile.fotosfaceis.filter

import androidx.annotation.StringRes
import com.francoestaile.fotosfaceis.R

/**
 * Preset de código: id estável + textos em strings.xml + ajustes iniciais.
 */
data class Preset(
    val id: String,
    @StringRes val nameRes: Int,
    @StringRes val emojiRes: Int,
    val adjustments: Adjustments,
)

/**
 * Os 8 presets de código (7 originais + Super HD). Nenhum usa LUT (lutId = null).
 */
object Presets {
    val superHd = Preset(
        id = "super_hd",
        nameRes = R.string.preset_super_hd_name,
        emojiRes = R.string.preset_super_hd_emoji,
        adjustments = Adjustments(
            beauty = 0.10f,
            exposure = 0.0f,
            contrast = 0.22f,
            warmth = 0.08f,
            saturation = 0.08f,
            fade = 0.0f,
            grain = 0.0f,
            vignette = 0.22f,
            clarity = 0.65f,
            sharpen = 0.55f,
            hdrStrength = 0.55f,
        ),
    )
    val natural = Preset(
        id = "natural",
        nameRes = R.string.preset_natural_name,
        emojiRes = R.string.preset_natural_emoji,
        adjustments = Adjustments(beauty = 0.20f, exposure = 0.05f, contrast = 0.05f, warmth = 0.05f, saturation = 0.05f, fade = 0f, grain = 0f, vignette = 0f),
    )
    val quente = Preset(
        id = "quente",
        nameRes = R.string.preset_quente_name,
        emojiRes = R.string.preset_quente_emoji,
        adjustments = Adjustments(beauty = 0.22f, exposure = 0.08f, contrast = 0.08f, warmth = 0.40f, saturation = 0.10f, fade = 0.05f, grain = 0f, vignette = 0.10f),
    )
    val filme = Preset(
        id = "filme",
        nameRes = R.string.preset_filme_name,
        emojiRes = R.string.preset_filme_emoji,
        adjustments = Adjustments(beauty = 0.12f, exposure = 0f, contrast = 0.15f, warmth = 0.15f, saturation = -0.10f, fade = 0.25f, grain = 0.35f, vignette = 0.25f),
    )
    val suave = Preset(
        id = "suave",
        nameRes = R.string.preset_suave_name,
        emojiRes = R.string.preset_suave_emoji,
        adjustments = Adjustments(beauty = 0.35f, exposure = 0.12f, contrast = -0.10f, warmth = 0.10f, saturation = -0.05f, fade = 0.15f, grain = 0f, vignette = 0.05f),
    )
    val noite = Preset(
        id = "noite",
        nameRes = R.string.preset_noite_name,
        emojiRes = R.string.preset_noite_emoji,
        adjustments = Adjustments(beauty = 0.15f, exposure = 0.20f, contrast = 0.15f, warmth = -0.15f, saturation = 0.10f, fade = 0.05f, grain = 0.10f, vignette = 0.30f),
    )
    val vibrante = Preset(
        id = "vibrante",
        nameRes = R.string.preset_vibrante_name,
        emojiRes = R.string.preset_vibrante_emoji,
        adjustments = Adjustments(beauty = 0.15f, exposure = 0.05f, contrast = 0.20f, warmth = 0.05f, saturation = 0.40f, fade = 0f, grain = 0f, vignette = 0.10f),
    )
    val pb = Preset(
        id = "pb",
        nameRes = R.string.preset_pb_name,
        emojiRes = R.string.preset_pb_emoji,
        adjustments = Adjustments(beauty = 0.15f, exposure = 0f, contrast = 0.25f, warmth = 0f, saturation = -1.00f, fade = 0.10f, grain = 0.25f, vignette = 0.20f),
    )

    val all: List<Preset> = listOf(superHd, natural, quente, filme, suave, noite, vibrante, pb)
    val byId: Map<String, Preset> = all.associateBy { it.id }

    fun find(id: String?): Preset? = id?.let { byId[it] }

    /** Cria uma receita nova a partir de um preset de código (sem LUT). */
    fun recipeFor(id: String): FilterRecipe {
        val preset = byId[id] ?: natural
        return FilterRecipe(presetId = preset.id, adjustments = preset.adjustments)
    }

    /**
     * Aplica um preset de código a uma receita existente preservando a LUT atual
     * (id e intensidade) e marcando o preset como ativo.
     */
    fun applyTo(recipe: FilterRecipe, presetId: String): FilterRecipe {
        val preset = byId[presetId] ?: return recipe
        return recipe.copy(presetId = preset.id, adjustments = preset.adjustments)
    }
}
