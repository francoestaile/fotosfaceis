package com.francoestaile.fotosfaceis.filter

import kotlinx.serialization.Serializable

/**
 * Receita não-destrutiva do filtro, guardada junto ao vídeo na biblioteca local.
 *
 * @property presetId id de preset de código ("natural", "quente", ...) ou null (personalizado).
 * @property lutId "builtin:<arquivo.cube>" | "user:<uuid>" | null.
 * @property lutIntensity 0..1 (0–100% na UI).
 */
@Serializable
data class FilterRecipe(
    val schemaVersion: Int = 1,
    val presetId: String? = "natural",
    val lutId: String? = null,
    val lutIntensity: Float = 0.70f,
    val adjustments: Adjustments = Adjustments(),
)
