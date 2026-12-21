package com.francoestaile.fotosfaceis.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.BuildConfig
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.AppSettings
import com.francoestaile.fotosfaceis.data.FpsOption
import com.francoestaile.fotosfaceis.data.MaxDurationOption
import com.francoestaile.fotosfaceis.data.QualityOption
import com.francoestaile.fotosfaceis.data.ResolutionOption
import com.francoestaile.fotosfaceis.data.TimerOption
import com.francoestaile.fotosfaceis.data.TriageModeOption
import com.francoestaile.fotosfaceis.ui.diagnostics.DiagnosticsDialog
import com.francoestaile.fotosfaceis.ui.lut.LutManagerSection
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val container = (context.applicationContext as FotosFaceisApp).container
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val scope = rememberCoroutineScope()
    var showDiagnostics by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium)

        // ---- Gravação ----
        SectionHeader(stringResource(R.string.settings_section_recording))

        OptionChips(
            label = stringResource(R.string.settings_resolution),
            options = listOf(
                stringResource(R.string.settings_resolution_1080p) to (settings.resolution == ResolutionOption.FHD_1080P),
                stringResource(R.string.settings_resolution_4k) to (settings.resolution == ResolutionOption.UHD_4K),
            ),
            onSelect = { index ->
                val value = if (index == 1) ResolutionOption.UHD_4K else ResolutionOption.FHD_1080P
                scope.launch { container.settingsRepository.setResolution(value) }
            },
        )

        OptionChips(
            label = stringResource(R.string.settings_fps),
            options = listOf(
                stringResource(R.string.settings_fps_30) to (settings.fps == FpsOption.FPS_30),
                stringResource(R.string.settings_fps_60) to (settings.fps == FpsOption.FPS_60),
            ),
            onSelect = { index ->
                val value = if (index == 1) FpsOption.FPS_60 else FpsOption.FPS_30
                scope.launch { container.settingsRepository.setFps(value) }
            },
        )

        val qualityOptions = QualityOption.entries
        OptionChips(
            label = stringResource(R.string.settings_quality),
            options = qualityOptions.map { qualityLabel(it) to (settings.quality == it) },
            onSelect = { index -> scope.launch { container.settingsRepository.setQuality(qualityOptions[index]) } },
        )

        SwitchRow(
            title = stringResource(R.string.settings_mirror_selfie),
            description = stringResource(R.string.settings_mirror_selfie_desc),
            checked = settings.mirrorSelfie,
            onCheckedChange = { value -> scope.launch { container.settingsRepository.setMirrorSelfie(value) } },
        )

        HorizontalDivider()

        // ---- Timer e duração ----
        SectionHeader(stringResource(R.string.settings_section_timer))

        val timerOptions = listOf(TimerOption.OFF, TimerOption.S3, TimerOption.S5, TimerOption.S10)
        OptionChips(
            label = stringResource(R.string.settings_timer),
            options = timerOptions.map { timerLabel(it) to (settings.timer == it) },
            onSelect = { index -> scope.launch { container.settingsRepository.setTimer(timerOptions[index]) } },
        )

        val durationOptions = listOf(MaxDurationOption.LIVRE, MaxDurationOption.S15, MaxDurationOption.S30, MaxDurationOption.S60)
        OptionChips(
            label = stringResource(R.string.settings_max_duration),
            options = durationOptions.map { durationLabel(it) to (settings.maxDuration == it) },
            onSelect = { index -> scope.launch { container.settingsRepository.setMaxDuration(durationOptions[index]) } },
        )

        OptionChips(
            label = stringResource(R.string.settings_triage_mode),
            options = listOf(
                stringResource(R.string.settings_triage_grid) to (settings.triageMode == TriageModeOption.GRID),
                stringResource(R.string.settings_triage_card) to (settings.triageMode == TriageModeOption.CARD),
            ),
            onSelect = { index ->
                val mode = if (index == 1) TriageModeOption.CARD else TriageModeOption.GRID
                scope.launch { container.settingsRepository.setTriageMode(mode) }
            },
        )

        SectionHeader(stringResource(R.string.settings_photo_options))
        SwitchRow(
            title = stringResource(R.string.settings_volume_shutter),
            description = stringResource(R.string.settings_volume_shutter_desc),
            checked = settings.volumeShutter,
            onCheckedChange = { value -> scope.launch { container.settingsRepository.setVolumeShutter(value) } },
        )
        SwitchRow(
            title = stringResource(R.string.settings_save_original_photo),
            description = stringResource(R.string.settings_save_original_photo_desc),
            checked = settings.saveOriginalPhoto,
            onCheckedChange = { value -> scope.launch { container.settingsRepository.setSaveOriginalPhoto(value) } },
        )

        SwitchRow(
            title = stringResource(R.string.settings_timer_feedback),
            description = stringResource(R.string.settings_timer_feedback_desc),
            checked = settings.timerFeedback,
            onCheckedChange = { value -> scope.launch { container.settingsRepository.setTimerFeedback(value) } },
        )

        HorizontalDivider()

        // ---- Importação ----
        SectionHeader(stringResource(R.string.settings_section_import))
        SwitchRow(
            title = stringResource(R.string.settings_delete_imported),
            description = stringResource(R.string.settings_delete_imported_desc),
            checked = settings.deleteImportedAfterExport,
            onCheckedChange = { value ->
                scope.launch { container.settingsRepository.setDeleteImportedAfterExport(value) }
            },
        )

        HorizontalDivider()

        // ---- LUTs importadas ----
        LutManagerSection(snackbarHostState)

        HorizontalDivider()

        // ---- Diagnóstico ----
        SectionHeader(stringResource(R.string.settings_section_diag))
        Text(
            stringResource(R.string.settings_diag_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { showDiagnostics = true }) {
            Text(stringResource(R.string.settings_open_diag))
        }

        HorizontalDivider()
        Text(
            stringResource(R.string.settings_footer, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.settings_responsibility),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showDiagnostics) {
        DiagnosticsDialog(onDismiss = { showDiagnostics = false })
    }

    androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize()) {
        SnackbarHost(hostState = snackbarHostState)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionChips(
    label: String,
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { index, (text, selected) ->
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(index) },
                    label = { Text(text) },
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun timerLabel(option: TimerOption): String = stringResource(
    when (option) {
        TimerOption.OFF -> R.string.settings_timer_off
        TimerOption.S3 -> R.string.settings_timer_3s
        TimerOption.S5 -> R.string.settings_timer_5s
        TimerOption.S10 -> R.string.settings_timer_10s
    },
)

@Composable
fun durationLabel(option: MaxDurationOption): String = stringResource(
    when (option) {
        MaxDurationOption.LIVRE -> R.string.settings_max_duration_free
        MaxDurationOption.S15 -> R.string.settings_max_duration_15s
        MaxDurationOption.S30 -> R.string.settings_max_duration_30s
        MaxDurationOption.S60 -> R.string.settings_max_duration_60s
    },
)

@Composable
private fun qualityLabel(option: QualityOption): String = stringResource(
    when (option) {
        QualityOption.NORMAL -> R.string.quality_normal
        QualityOption.HIGH -> R.string.quality_high
        QualityOption.MAX -> R.string.quality_max
    },
)
