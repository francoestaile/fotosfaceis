package com.francoestaile.fotosfaceis.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.Presets
import com.francoestaile.fotosfaceis.lut.LutNames

/** Nome amigável da LUT associada à receita (ou null se não houver). */
fun lutDisplayName(lutId: String?, luts: List<LutInfo>): String? {
    if (lutId.isNullOrBlank()) return null
    luts.firstOrNull { it.id == lutId }?.let { return it.displayName }
    val fileName = lutId.substringAfter(':', missingDelimiterValue = "")
    return if (fileName.isNotBlank()) LutNames.deriveDisplayName(fileName) else lutId
}

/** Texto da receita: "🌿 Natural", "Personalizado", "🌿 Natural + Ouro Latino", ... */
@Composable
fun recipeDisplayName(recipe: FilterRecipe, luts: List<LutInfo>): String {
    val preset = Presets.find(recipe.presetId)
    val presetLabel = if (preset != null) {
        "${stringResource(preset.emojiRes)} ${stringResource(preset.nameRes)}"
    } else {
        stringResource(R.string.recipe_custom_name)
    }
    val lut = lutDisplayName(recipe.lutId, luts)
    return if (lut != null) {
        stringResource(R.string.video_recipe_with_lut, presetLabel, lut)
    } else {
        presetLabel
    }
}
