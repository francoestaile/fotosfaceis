package com.francoestaile.fotosfaceis.camera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.filter.Adjustments
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.Presets
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Painel 🎨 Presets (bottom sheet): presets de código (incluindo destaque ⚡ Super HD),
 * LUTs (.cube embutidas/importadas) com intensidade 0–100% e todos os sliders de ajuste.
 * Mexer em qualquer slider marca `presetId = null` (personalizado); escolher um preset
 * preserva a LUT atual.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PresetSheet(
    recipe: FilterRecipe,
    luts: List<LutInfo>,
    onUpdate: ((FilterRecipe) -> FilterRecipe) -> Unit,
    onDismiss: () -> Unit,
    onImportLut: (() -> Unit)? = null,
    onImportPhoto: (() -> Unit)? = null,
) {
    var showAdvanced by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.sheet_title), style = MaterialTheme.typography.titleLarge)
                    if (recipe.presetId == null) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                stringResource(R.string.sheet_custom_badge),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (onImportPhoto != null) {
                    TextButton(onClick = onImportPhoto) {
                        Text(stringResource(R.string.photo_editor_title))
                    }
                }
            }

            // ---- Presets de código ----
            Text(
                stringResource(R.string.sheet_presets),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Presets.all.forEach { preset ->
                    val label = "${stringResource(preset.emojiRes)} ${stringResource(preset.nameRes)}"
                    val isSuperHd = preset.id == Presets.superHd.id
                    FilterChip(
                        selected = recipe.presetId == preset.id,
                        onClick = { onUpdate { current -> Presets.applyTo(current, preset.id) } },
                        colors = if (isSuperHd) {
                            FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        } else {
                            FilterChipDefaults.filterChipColors()
                        },
                        label = {
                            if (isSuperHd) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(label, fontWeight = FontWeight.SemiBold)
                                    Surface(
                                        shape = MaterialTheme.shapes.extraSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    ) {
                                        Text(
                                            stringResource(R.string.preset_super_hd_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            } else {
                                Text(label)
                            }
                        },
                    )
                }
            }

            // ---- LUTs .cube ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.sheet_luts),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (onImportLut != null) {
                    TextButton(onClick = onImportLut) {
                        Text(stringResource(R.string.lut_import_button))
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = recipe.lutId == null,
                    onClick = { onUpdate { current -> current.copy(lutId = null) } },
                    label = { Text(stringResource(R.string.sheet_lut_none)) },
                )
                luts.forEach { lut ->
                    FilterChip(
                        selected = recipe.lutId == lut.id,
                        onClick = {
                            onUpdate { current ->
                                current.copy(
                                    lutId = lut.id,
                                    lutIntensity = if (current.lutIntensity <= 0.01f) 0.70f else current.lutIntensity,
                                )
                            }
                        },
                        label = { Text(lut.displayName) },
                    )
                }
            }
            if (recipe.lutId != null) {
                AdjustmentSlider(
                    label = stringResource(R.string.sheet_lut_intensity_label),
                    value = recipe.lutIntensity.coerceIn(0f, 1f),
                    range = 0f..1f,
                    bipolar = false,
                    onChange = { value -> onUpdate { current -> current.copy(presetId = null, lutIntensity = value) } },
                )
            }

            // ---- Ajustes finos ----
            Text(
                stringResource(R.string.sheet_adjustments),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_beauty),
                value = recipe.adjustments.beauty,
                range = 0f..1f,
                bipolar = false,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(beauty = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_exposure),
                value = recipe.adjustments.exposure,
                range = -1f..1f,
                bipolar = true,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(exposure = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_contrast),
                value = recipe.adjustments.contrast,
                range = -1f..1f,
                bipolar = true,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(contrast = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_warmth),
                value = recipe.adjustments.warmth,
                range = -1f..1f,
                bipolar = true,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(warmth = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_saturation),
                value = recipe.adjustments.saturation,
                range = -1f..1f,
                bipolar = true,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(saturation = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_fade),
                value = recipe.adjustments.fade,
                range = 0f..1f,
                bipolar = false,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(fade = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_grain),
                value = recipe.adjustments.grain,
                range = 0f..1f,
                bipolar = false,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(grain = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_sharpness),
                value = recipe.adjustments.sharpness,
                range = 0f..1f,
                bipolar = false,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(sharpness = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_denoise),
                value = recipe.adjustments.denoise,
                range = 0f..1f,
                bipolar = false,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(denoise = v) } } },
            )
            AdjustmentSlider(
                label = stringResource(R.string.adjust_vignette),
                value = recipe.adjustments.vignette,
                range = 0f..1f,
                bipolar = false,
                onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(vignette = v) } } },
            )

            // ---- Ajustes avançados (recolhível) ----
            TextButton(
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Text(
                    text = stringResource(
                        if (showAdvanced) R.string.sheet_advanced_hide else R.string.sheet_advanced_show,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (showAdvanced) {
                AdjustmentSlider(
                    label = stringResource(R.string.adjust_clarity),
                    value = recipe.adjustments.clarity,
                    range = 0f..1f,
                    bipolar = false,
                    onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(clarity = v) } } },
                )
                AdjustmentSlider(
                    label = stringResource(R.string.adjust_sharpen),
                    value = recipe.adjustments.sharpen,
                    range = 0f..1f,
                    bipolar = false,
                    onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(sharpen = v) } } },
                )
                AdjustmentSlider(
                    label = stringResource(R.string.adjust_hdr),
                    value = recipe.adjustments.hdrStrength,
                    range = 0f..1f,
                    bipolar = false,
                    onChange = { v -> onUpdate { it.customAdjust { a -> a.copy(hdrStrength = v) } } },
                )
            }
        }
    }
}

private fun FilterRecipe.customAdjust(transform: (Adjustments) -> Adjustments): FilterRecipe =
    copy(presetId = null, adjustments = transform(adjustments))

internal fun stepSliderPercent(
    value: Float,
    deltaPercent: Int,
    range: ClosedFloatingPointRange<Float>,
): Float {
    val minPct = (range.start * 100f).roundToInt()
    val maxPct = (range.endInclusive * 100f).roundToInt()
    val currentPct = (value.coerceIn(range.start, range.endInclusive) * 100f).roundToInt()
    val nextPct = (currentPct + deltaPercent).coerceIn(minPct, maxPct)
    return nextPct / 100f
}

@Composable
private fun AdjustmentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    bipolar: Boolean,
    stepPercent: Int = 1,
    onChange: (Float) -> Unit,
) {
    val externalClamped = value.coerceIn(range.start, range.endInclusive)
    var isDragging by remember { mutableStateOf(false) }
    var localValue by remember { mutableFloatStateOf(externalClamped) }

    // Sincroniza com a receita externa somente quando o usuário NÃO está arrastando,
    // evitando briga/tremor com atualizações assíncronas da receita/DataStore.
    LaunchedEffect(externalClamped, isDragging) {
        if (!isDragging) {
            localValue = externalClamped
        }
    }

    val minPct = (range.start * 100f).roundToInt()
    val maxPct = (range.endInclusive * 100f).roundToInt()
    val displayedPct = (localValue.coerceIn(range.start, range.endInclusive) * 100f).roundToInt()
    val valueText = if (bipolar) {
        String.format(Locale.US, "%+d%%", displayedPct)
    } else {
        stringResource(R.string.value_percent, displayedPct)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.widthIn(min = 48.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FineStepButton(
                symbol = "−",
                enabled = displayedPct > minPct,
                onClick = {
                    val next = stepSliderPercent(localValue, -stepPercent, range)
                    isDragging = false
                    localValue = next
                    onChange(next)
                },
            )
            Slider(
                value = localValue.coerceIn(range.start, range.endInclusive),
                onValueChange = { raw ->
                    isDragging = true
                    val prevPct = (localValue * 100f).roundToInt()
                    val snappedPct = (raw.coerceIn(range.start, range.endInclusive) * 100f).roundToInt()
                    val snapped = snappedPct / 100f
                    localValue = snapped
                    if (snappedPct != prevPct) {
                        onChange(snapped)
                    }
                },
                onValueChangeFinished = {
                    val finalValue = (localValue.coerceIn(range.start, range.endInclusive) * 100f).roundToInt() / 100f
                    localValue = finalValue
                    isDragging = false
                    onChange(finalValue)
                },
                valueRange = range,
                modifier = Modifier.weight(1f),
            )
            FineStepButton(
                symbol = "+",
                enabled = displayedPct < maxPct,
                onClick = {
                    val next = stepSliderPercent(localValue, +stepPercent, range)
                    isDragging = false
                    localValue = next
                    onChange(next)
                },
            )
        }
    }
}

@Composable
private fun FineStepButton(
    symbol: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(38.dp),
    ) {
        Text(
            text = symbol,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}
