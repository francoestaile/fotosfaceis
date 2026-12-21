package com.francoestaile.fotosfaceis.ui.triage

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.AppSettings
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.SelectedFrame
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.data.VideoSource
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.OffscreenFilter
import com.francoestaile.fotosfaceis.frames.ExtractEvent
import com.francoestaile.fotosfaceis.frames.FrameCache
import com.francoestaile.fotosfaceis.frames.FrameExtractor
import com.francoestaile.fotosfaceis.frames.FrameSelector
import com.francoestaile.fotosfaceis.frames.TriageDensity
import com.francoestaile.fotosfaceis.frames.TriageMetrics
import com.francoestaile.fotosfaceis.frames.FrameTimeNavigator
import com.francoestaile.fotosfaceis.frames.TriageConfig
import com.francoestaile.fotosfaceis.lut.CubeParseResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.media.PhotoExporter
import com.francoestaile.fotosfaceis.media.PhotoExportSummary
import com.francoestaile.fotosfaceis.ui.recipeDisplayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private sealed interface ExportUi {
    data class Running(val done: Int, val total: Int) : ExportUi
    data class Finished(val summary: PhotoExportSummary, val deletedImported: Boolean) : ExportUi
}

private sealed interface SelectionChange {
    data class Added(val ts: Long) : SelectionChange
    data object None : SelectionChange
}

/** Decisão da triagem (para desfazer): timestamps decididos + mudança na seleção. */
private data class Decision(val decided: List<Long>, val change: SelectionChange)

/**
 * Triagem de fotos de um vídeo:
 * 1. análise em streaming ([FrameExtractor]): melhor quadro de cada janela ~0,75 s;
 * 2. cartas com miniaturas FILTRADAS pela receita do vídeo: arrastar ➡️ manter / ⬅️ descartar,
 *    segurar para ver SEM filtro enquanto segura, desfazer;
 * 3. ajuste fino ±0,5 s quadro a quadro (timestamps reais) para trocar o quadro escolhido;
 * 4. exportação das selecionadas como JPEG ~95 em `Pictures/Fotos Fáceis` ([PhotoExporter]).
 */
@Composable
fun TriageScreen(videoId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as FotosFaceisApp).container
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val videos by container.libraryRepository.videos.collectAsStateWithLifecycle()
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }
    val config = remember { TriageConfig() }

    // Entrada: carrega do repositório e mantém um snapshot (sobrevive à exclusão da cópia importada).
    var entry by remember(videoId) { mutableStateOf<VideoEntry?>(null) }
    var loadedOnce by remember(videoId) { mutableStateOf(false) }
    LaunchedEffect(videoId) {
        runCatching { container.libraryRepository.load() }
        entry = runCatching { container.libraryRepository.find(videoId) }.getOrNull()
        loadedOnce = true
    }
    LaunchedEffect(videos) {
        if (entry != null) videos.firstOrNull { it.id == videoId }?.let { entry = it }
    }

    // Filtro GL para miniaturas (filtradas) — liberado ao sair.
    val thumbFilter = remember(videoId) { OffscreenFilter("TriageThumbs") }
    DisposableEffect(thumbFilter) {
        onDispose { runCatching { thumbFilter.release() } }
    }
    val atlas by produceState<LutAtlas?>(initialValue = null, entry?.recipe?.lutId, entry?.id) {
        val lutId = entry?.recipe?.lutId
        value = if (lutId.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.Default) {
                when (val parsed = runCatching { container.lutRepository.loadLut(lutId) }.getOrNull()) {
                    is CubeParseResult.Success -> runCatching { LutAtlas.build(parsed.lut) }.getOrNull()
                    else -> null
                }
            }
        }
    }
    val lutId = if (atlas != null) entry?.recipe?.lutId else null

    // ---- Análise em streaming ----
    val missingVideoMsg = stringResource(R.string.triage_video_missing)
    var progress by remember(videoId) { mutableStateOf(0f) }
    var analyzing by remember(videoId) { mutableStateOf(true) }
    var candidates by remember(videoId) { mutableStateOf<List<com.francoestaile.fotosfaceis.frames.FrameScore>>(emptyList()) }
    var originalCandidates by remember(videoId) { mutableStateOf<List<com.francoestaile.fotosfaceis.frames.FrameScore>>(emptyList()) }
    val triageGridState = rememberLazyGridState()
    var analysisError by remember(videoId) { mutableStateOf<String?>(null) }
    var analysisRunNonce by remember(videoId) { mutableIntStateOf(0) }
    var densityOption by remember(videoId) { mutableStateOf(TriageDensity.NORMAL) }

    val entryId = entry?.id
    LaunchedEffect(entryId, videoId, analysisRunNonce) {
        val e = entry ?: return@LaunchedEffect
        runCatching { container.settingsRepository.setLastTriageVideoId(videoId) }
        val file = container.videoFileFor(e)
        if (!file.isFile) {
            analyzing = false
            analysisError = missingVideoMsg
            return@LaunchedEffect
        }
        analyzing = true
        val analysisStartMs = android.os.SystemClock.elapsedRealtime()
        progress = 0f
        analysisError = null
        container.frameExtractor.scan(file, videoId, e.rotationDegrees)
            .catch { t ->
                if (t is CancellationException) throw t
                analyzing = false
                analysisError = t.message ?: FrameExtractor.MSG_NO_FRAMES
            }
            .collect { ev ->
                when (ev) {
                    is ExtractEvent.Update -> {
                        progress = ev.progress.coerceIn(0f, 1f)
                        candidates = FrameSelector.filterCandidates(ev.bestPerWindow, config)
                        originalCandidates = candidates
                    }
                    is ExtractEvent.Done -> {
                        candidates = FrameSelector.filterCandidates(ev.bestPerWindow, config)
                        originalCandidates = candidates
                        TriageMetrics.record(
                            durationMs = (android.os.SystemClock.elapsedRealtime() - analysisStartMs).coerceAtLeast(1L),
                            framesDecoded = candidates.size * 2,
                            candidates = candidates.size,
                        )
                        progress = 1f
                        analyzing = false
                        analysisError = ev.error
                    }
                }
            }
    }

    // ---- Revisão (cartas) ----
    var decidedTs by remember(videoId) { mutableStateOf<Set<Long>>(emptySet()) }
    var fullScreenTs by remember(videoId) { mutableStateOf<Long?>(null) }
    var gridFilter by remember(videoId) { mutableStateOf(0) }
    val selected = remember(videoId) { mutableStateListOf<Long>() }
    val undoStack = remember(videoId) { mutableStateListOf<Decision>() }
    val current = candidates.firstOrNull { it.timestampUs !in decidedTs }

    fun persistSelected() {
        val id = entry?.id ?: return
        val list = selected.toList().sorted()
        scope.launch {
            runCatching {
                container.libraryRepository.update(id) { cur ->
                    cur.copy(selectedFrames = list.map { SelectedFrame(it) })
                }
            }
        }
    }

    fun keepCard(ts: Long, chosen: Long = ts, extraDecided: List<Long> = emptyList()) {
        val newly = (listOf(ts) + extraDecided).distinct().filter { it !in decidedTs }
        if (ts in decidedTs) return
        decidedTs = decidedTs + newly
        selected.add(chosen)
        undoStack.add(Decision(newly, SelectionChange.Added(chosen)))
        persistSelected()
    }

    fun discardCard(ts: Long) {
        if (ts in decidedTs) return
        decidedTs = decidedTs + ts
        candidates = candidates.filterNot { it.timestampUs == ts }
        undoStack.add(Decision(listOf(ts), SelectionChange.None))
    }

    // ---- Ajuste fino (±0,5 s, quadro a quadro por timestamp real) ----
    var fineOpen by remember(videoId) { mutableStateOf(false) }
    var fineForTs by remember(videoId) { mutableStateOf<Long?>(null) }
    var fineTimestamps by remember(videoId) { mutableStateOf<List<Long>>(emptyList()) }
    var fineIndex by remember(videoId) { mutableStateOf(0) }
    var fineLoading by remember(videoId) { mutableStateOf(false) }

    fun undoLast() {
        val d = undoStack.removeLastOrNull() ?: return
        decidedTs = decidedTs - d.decided.toSet()
        when (val c = d.change) {
            is SelectionChange.Added -> selected.remove(c.ts)
            SelectionChange.None -> {
                d.decided.forEach { ts ->
                    val original = originalCandidates.firstOrNull { it.timestampUs == ts } ?: return@forEach
                    val mutable = candidates.toMutableList()
                    val originalIndex = originalCandidates.indexOf(original)
                    var insertIndex = mutable.size
                    for (i in originalIndex - 1 downTo 0) {
                        val prev = originalCandidates[i]
                        val found = mutable.indexOfFirst { it.timestampUs == prev.timestampUs }
                        if (found >= 0) { insertIndex = found + 1; break }
                    }
                    mutable.add(insertIndex.coerceAtMost(mutable.size), original)
                    candidates = mutable
                }
            }
        }
        fineOpen = false
        persistSelected()
    }

    LaunchedEffect(fineOpen, fineForTs, entryId) {
        val center = fineForTs
        val e = entry
        if (!fineOpen || center == null || e == null) return@LaunchedEffect
        val file = container.videoFileFor(e)
        fineLoading = true
        fineTimestamps = emptyList()
        fineIndex = 0
        try {
            val ctx = currentCoroutineContext()
            val stamps = withContext(Dispatchers.Default) {
                runCatching {
                    container.frameExtractor.decodeWindow(
                        file = file,
                        videoId = videoId,
                        centerUs = center,
                        rotationDegrees = e.rotationDegrees,
                        checkActive = { if (!ctx.isActive) throw CancellationException("cancelado") },
                    )
                }.getOrDefault(emptyList())
            }
            fineTimestamps = stamps
            fineIndex = FrameTimeNavigator.nearestIndex(stamps, center).coerceAtLeast(0)
        } finally {
            fineLoading = false
        }
    }

    // ---- Exportação ----
    var exportUi by remember(videoId) { mutableStateOf<ExportUi?>(null) }
    var exportJob by remember(videoId) { mutableStateOf<Job?>(null) }

    fun startExport() {
        val e = entry ?: return
        val list = selected.toList().distinct().sorted()
        if (list.isEmpty() || exportJob != null) return
        exportUi = ExportUi.Running(0, list.size)
        exportJob = scope.launch {
            val summary = try {
                PhotoExporter.exportSelected(
                    context = context,
                    library = container.libraryRepository,
                    entry = e,
                    videoFile = container.videoFileFor(e),
                    timestampsUs = list,
                    lutRepository = container.lutRepository,
                    saveOriginal = settings.saveOriginalPhoto,
                    onProgress = { done, total ->
                        scope.launch {
                            if (exportUi is ExportUi.Running) exportUi = ExportUi.Running(done, total)
                        }
                    },
                )
            } catch (_: CancellationException) {
                // Cancelado antes de a exportação começar (ex.: durante a preparação).
                PhotoExportSummary(cancelled = true)
            } catch (t: Throwable) {
                PhotoExportSummary(error = t.message ?: PhotoExporter.MSG_SAVE_FAILED)
            }
            var deleted = false
            if (!summary.cancelled && summary.error == null && summary.saved > 0 && summary.failed == 0 &&
                settings.deleteImportedAfterExport && e.source == VideoSource.IMPORTED
            ) {
                deleted = runCatching { container.deleteVideoAndFiles(e) }.getOrDefault(false)
                if (deleted) runCatching { container.frameCache.clearVideo(videoId) }
            }
            exportUi = ExportUi.Finished(summary, deleted)
            exportJob = null
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.video_detail_back)) }
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.triage_title), style = MaterialTheme.typography.titleLarge)
                entry?.let { e ->
                    Text(
                        "${e.fileName} · ${recipeDisplayName(e.recipe, luts)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }

        TriageDensitySelector(
            selected = densityOption,
            onSelected = { densityOption = it },
        )

        when {
            !loadedOnce -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            entry == null -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("🎞️", style = MaterialTheme.typography.displayMedium)
                Text(
                    stringResource(R.string.video_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                    textAlign = TextAlign.Center,
                )
            }
            else -> {
                val e = entry!!
                // Contador de selecionadas
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (selected.isEmpty()) {
                            stringResource(R.string.triage_selected_none)
                        } else {
                            stringResource(R.string.triage_selected_count, selected.size)
                        } + " · ${selected.size} mantidas · ${(decidedTs - selected.toSet()).size} descartadas",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (analyzing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.triage_analyzing_progress, (progress * 100f).roundToInt()),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                softWrap = false,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            )
                        }
                        TextButton(onClick = {
                            analyzing = false
                            analysisRunNonce++
                        }) { Text(stringResource(R.string.import_cancel)) }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = gridFilter == 0, onClick = { gridFilter = 0 }, label = { Text(stringResource(R.string.triage_filter_all)) })
                    FilterChip(selected = gridFilter == 1, onClick = { gridFilter = 1 }, label = { Text(stringResource(R.string.triage_filter_kept)) })
                    FilterChip(selected = gridFilter == 2, onClick = { gridFilter = 2 }, label = { Text(stringResource(R.string.triage_filter_discarded)) })
                }
                Text(
                    text = stringResource(R.string.triage_showing_count, triageGridState.layoutInfo.visibleItemsInfo.size, candidates.size),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        candidates.isNotEmpty() && settings.triageMode == com.francoestaile.fotosfaceis.data.TriageModeOption.GRID -> {
                            val filteredCandidates = when (gridFilter) {
                                1 -> candidates.filter { c -> c.timestampUs in selected.toSet() }
                                2 -> originalCandidates.filter { c -> c.timestampUs in decidedTs }
                                else -> candidates
                            }
                            TriageGrid(
                                candidates = filteredCandidates,
                                selected = selected.toSet(),
                                discarded = decidedTs - selected.toSet(),
                                videoId = videoId,
                                cache = container.frameCache,
                                videoWidth = e.width,
                                videoHeight = e.height,
                                filter = thumbFilter,
                                recipe = e.recipe,
                                lutId = lutId,
                                atlas = atlas,
                                onKeep = { keepCard(it) },
                                onDiscard = { discardCard(it) },
                                onOpen = { ts -> fullScreenTs = ts },
                                gridState = triageGridState,
                            )
                        }
                        current != null && settings.triageMode == com.francoestaile.fotosfaceis.data.TriageModeOption.CARD -> {
                            SwipeCard(
                                ts = current.timestampUs,
                                thumbFile = container.frameCache.candidateFile(videoId, current.timestampUs),
                                cache = container.frameCache,
                                filter = thumbFilter,
                                recipe = e.recipe,
                                lutId = lutId,
                                atlas = atlas,
                                onKeep = { keepCard(current.timestampUs) },
                                onDiscard = { discardCard(current.timestampUs) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        analysisError != null && candidates.isEmpty() -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp),
                            ) {
                                Text("⚠️", style = MaterialTheme.typography.displaySmall)
                                Text(
                                    analysisError ?: FrameExtractor.MSG_NO_FRAMES,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                        analyzing -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                                CircularProgressIndicator()
                                Text(
                                    stringResource(R.string.triage_analyzing_wait),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                        else -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp),
                            ) {
                                Text("🎉", style = MaterialTheme.typography.displayMedium)
                                Text(
                                    stringResource(R.string.triage_done_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                Text(
                                    if (candidates.isEmpty()) {
                                        stringResource(R.string.triage_no_candidates)
                                    } else {
                                        stringResource(R.string.triage_done_body, candidates.size)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                if (analysisError != null) {
                                    Text(
                                        analysisError ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (current != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { discardCard(current.timestampUs) },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.triage_discard)) }
                        OutlinedButton(
                            onClick = {
                                fineForTs = current.timestampUs
                                fineOpen = true
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.triage_fine_tune)) }
                        Button(
                            onClick = { keepCard(current.timestampUs) },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.triage_keep)) }
                    }
                }

                if (fineOpen && fineForTs != null) {
                    FineTunePanel(
                        cache = container.frameCache,
                        videoId = videoId,
                        filter = thumbFilter,
                        recipe = e.recipe,
                        lutId = lutId,
                        atlas = atlas,
                        loading = fineLoading,
                        timestamps = fineTimestamps,
                        index = fineIndex,
                        onIndexChange = { if (it in fineTimestamps.indices) fineIndex = it },
                        onClose = { fineOpen = false },
                        onUse = { chosen ->
                            val center = fineForTs
                            if (center != null) {
                                fineOpen = false
                                keepCard(center, chosen = chosen, extraDecided = listOf(chosen))
                            }
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.triage_export_original), style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = settings.saveOriginalPhoto,
                        onCheckedChange = { value -> scope.launch { container.settingsRepository.setSaveOriginalPhoto(value) } },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { undoLast() },
                        enabled = undoStack.isNotEmpty() && exportJob == null,
                    ) { Text(stringResource(R.string.triage_undo)) }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = { startExport() },
                        enabled = selected.isNotEmpty() && exportJob == null,
                    ) { Text(stringResource(R.string.triage_export_button, selected.size)) }
                }
            }
        }
    }

    fullScreenTs?.let { ts ->
        val e = entry
        if (e != null) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { fullScreenTs = null }) {
                TriageFullScreen(
                    timestampUs = ts,
                    videoId = videoId,
                    candidates = candidates.map { it.timestampUs },
                    cache = container.frameCache,
                    filter = thumbFilter,
                    recipe = e.recipe,
                    lutId = lutId,
                    atlas = atlas,
                    onClose = { fullScreenTs = null },
                    onKeep = { keepCard(it); fullScreenTs = null },
                    onDiscard = { discardCard(it); fullScreenTs = null },
                )
            }
        }
    }

    when (val ui = exportUi) {
        is ExportUi.Running -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.triage_exporting_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val frac = if (ui.total > 0) ui.done.toFloat() / ui.total.toFloat() else 0f
                        LinearProgressIndicator(
                            progress = { frac.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(stringResource(R.string.triage_exporting_progress, ui.done, ui.total))
                    }
                },
                confirmButton = {
                    TextButton(onClick = { exportJob?.cancel() }) {
                        Text(stringResource(R.string.dialog_cancel))
                    }
                },
            )
        }
        is ExportUi.Finished -> {
            val s = ui.summary
            val title = when {
                s.cancelled -> stringResource(R.string.triage_export_cancelled_title)
                s.error != null -> stringResource(R.string.triage_export_failed_title)
                s.saved == 0 -> stringResource(R.string.triage_export_none_title)
                else -> stringResource(R.string.triage_export_done_title)
            }
            AlertDialog(
                onDismissRequest = {
                    exportUi = null
                    if (ui.deletedImported) onBack()
                },
                title = { Text(title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (s.saved > 0) {
                            Text(stringResource(R.string.triage_export_summary, s.saved))
                            entry?.let { e ->
                                Text("${e.width}×${e.height}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (s.failed > 0) {
                            Text(
                                stringResource(R.string.triage_export_failed_count, s.failed),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (s.cancelled && s.saved == 0) {
                            Text(stringResource(R.string.triage_export_cancelled_body))
                        }
                        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        s.warning?.let {
                            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (ui.deletedImported) {
                            Text(stringResource(R.string.triage_imported_deleted))
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        exportUi = null
                        if (ui.deletedImported) onBack()
                    }) {
                        Text(stringResource(R.string.dialog_ok))
                    }
                },
            )
        }
        null -> Unit
    }
}

/** Carta arrastável: ➡️ manter, ⬅️ descartar, segurar = ver sem filtro enquanto segura. */
@Composable
private fun SwipeCard(
    ts: Long,
    thumbFile: File,
    cache: FrameCache,
    filter: OffscreenFilter,
    recipe: FilterRecipe,
    lutId: String?,
    atlas: LutAtlas?,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val thresholdPx = with(density) { 104.dp.toPx() }
    val offsetX = remember(ts) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var cardWidth by remember(ts) { mutableStateOf(1080) }
    var showOriginal by remember(ts) { mutableStateOf(false) }
    val maxDrag = thresholdPx * 2.1f

    val bitmap = rememberThumbBitmap(
        file = thumbFile,
        cache = cache,
        filter = filter,
        recipe = recipe,
        lutId = lutId,
        atlas = atlas,
        showOriginal = showOriginal,
        key = ts,
    )

    Card(
        modifier = modifier
            .onSizeChanged { cardWidth = it.width.coerceAtLeast(1) }
            .graphicsLayer { rotationZ = (offsetX.value / cardWidth) * 10f }
            .graphicsLayer { translationX = offsetX.value }
            .pointerInput(ts) {
                detectDragGestures(
                    onDragEnd = {
                        val x = offsetX.value
                        when {
                            x > thresholdPx -> {
                                scope.launch { offsetX.snapTo(0f) }
                                onKeep()
                            }
                            x < -thresholdPx -> {
                                scope.launch { offsetX.snapTo(0f) }
                                onDiscard()
                            }
                            else -> scope.launch { offsetX.animateTo(0f) }
                        }
                    },
                    onDragCancel = {
                        scope.launch { offsetX.animateTo(0f) }
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        val next = (offsetX.value + drag.x).coerceIn(-maxDrag, maxDrag)
                        scope.launch { offsetX.snapTo(next) }
                    },
                )
            }
            .pointerInput(ts) {
                detectTapGestures(
                    onPress = {
                        showOriginal = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            showOriginal = false
                        }
                    },
                )
            },
        colors = CardDefaults.cardColors(containerColor = Color.Black),
        shape = RoundedCornerShape(16.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = stringResource(R.string.triage_card_cd),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🖼️", style = MaterialTheme.typography.displayMedium)
                    Text(
                        stringResource(R.string.triage_thumb_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            // Selo de ação conforme o arrasto
            val x = offsetX.value
            when {
                x > 24f -> Badge(
                    text = stringResource(R.string.triage_keep_badge),
                    color = Color(0xFF2E7D32),
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                )
                x < -24f -> Badge(
                    text = stringResource(R.string.triage_discard_badge),
                    color = Color(0xFFC62828),
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                )
            }

            Column(
                modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.triage_card_time, formatTriageTime(ts)),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x99000000))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                if (showOriginal) {
                    Text(
                        stringResource(R.string.triage_showing_original),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC1565C0))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                } else {
                    Text(
                        stringResource(R.string.triage_hold_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = Color.White,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/** Painel de ajuste fino: navega quadro a quadro (±0,5 s) pelos timestamps reais. */
@Composable
private fun FineTunePanel(
    cache: FrameCache,
    videoId: String,
    filter: OffscreenFilter,
    recipe: FilterRecipe,
    lutId: String?,
    atlas: LutAtlas?,
    loading: Boolean,
    timestamps: List<Long>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    onClose: () -> Unit,
    onUse: (Long) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.triage_fine_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClose) { Text(stringResource(R.string.triage_fine_close)) }
            }
            when {
                loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.triage_fine_loading), style = MaterialTheme.typography.bodySmall)
                    }
                }
                timestamps.isEmpty() -> {
                    Text(
                        stringResource(R.string.triage_fine_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    val safeIndex = index.coerceIn(0, timestamps.lastIndex)
                    val ts = timestamps[safeIndex]
                    var showOriginal by remember(ts) { mutableStateOf(false) }
                    val bitmap = rememberThumbBitmap(
                        file = cache.fineFile(videoId, ts),
                        cache = cache,
                        filter = filter,
                        recipe = recipe,
                        lutId = lutId,
                        atlas = atlas,
                        showOriginal = showOriginal,
                        key = "fine:$ts",
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black)
                            .pointerInput(ts) {
                                detectTapGestures(
                                    onPress = {
                                        showOriginal = true
                                        try {
                                            tryAwaitRelease()
                                        } finally {
                                            showOriginal = false
                                        }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = stringResource(R.string.triage_card_cd),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        } else {
                            Text("🖼️", style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                    Text(
                        stringResource(R.string.triage_fine_position, safeIndex + 1, timestamps.size, formatTriageTime(ts)),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Slider(
                        value = safeIndex.toFloat(),
                        onValueChange = { onIndexChange(it.roundToInt()) },
                        valueRange = 0f..timestamps.lastIndex.coerceAtLeast(1).toFloat(),
                        steps = (timestamps.size - 2).coerceAtLeast(0),
                        enabled = timestamps.size > 1,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { onIndexChange(FrameTimeNavigator.step(timestamps, safeIndex, -1)) },
                            enabled = safeIndex > 0,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.triage_fine_prev)) }
                        OutlinedButton(
                            onClick = { onIndexChange(FrameTimeNavigator.step(timestamps, safeIndex, +1)) },
                            enabled = safeIndex < timestamps.lastIndex,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.triage_fine_next)) }
                    }
                    Button(
                        onClick = { onUse(ts) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.triage_fine_use)) }
                }
            }
        }
    }
}

@Composable
private fun rememberThumbBitmap(
    file: File,
    cache: FrameCache,
    filter: OffscreenFilter,
    recipe: FilterRecipe,
    lutId: String?,
    atlas: LutAtlas?,
    showOriginal: Boolean,
    key: Any?,
): ImageBitmap? {
    var bitmap by remember(file.absolutePath, key, showOriginal) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file.absolutePath, key, showOriginal, recipe, lutId) {
        bitmap = withContext(Dispatchers.Default) {
            val raw = cache.load(file) ?: return@withContext null
            if (showOriginal) return@withContext raw.asImageBitmap()
            val filtered = runCatching {
                filter.render(raw, recipe, FilterQuality.LIGHT, lutId, atlas)
            }.getOrNull()
            (filtered ?: raw).asImageBitmap()
        }
    }
    return bitmap
}

/** "m:ss.cc" a partir de microssegundos. */
internal fun formatTriageTime(us: Long): String {
    val totalMs = (us.coerceAtLeast(0L) / 1000L)
    val minutes = totalMs / 60_000L
    val seconds = (totalMs / 1000L) % 60L
    val centis = (totalMs % 1000L) / 10L
    return "%d:%02d.%02d".format(java.util.Locale.US, minutes, seconds, centis)
}
