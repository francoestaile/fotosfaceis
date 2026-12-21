package com.francoestaile.fotosfaceis.ui.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.camera.PresetSheet
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.OffscreenFilter
import com.francoestaile.fotosfaceis.frames.FrameDecoder
import com.francoestaile.fotosfaceis.lut.CubeParseResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.media.VideoExportManager
import com.francoestaile.fotosfaceis.media.VideoExportState
import com.francoestaile.fotosfaceis.media.VideoExportSummary
import com.francoestaile.fotosfaceis.ui.recipeDisplayName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Tela de exportação de vídeo com filtro:
 * - prévia do quadro de capa com o filtro escolhido (offscreen, QUALITY_VIDEO);
 * - 🎨 PresetSheet para trocar preset/LUT/sliders só nesta exportação;
 * - confirmação → [VideoExportManager] (Transformer H.264 + áudio original, em primeiro plano);
 * - progresso com cancelar; resultado (salvo em Movies/Fotos Fáceis, cancelado ou erro).
 */
@Composable
fun ExportVideoScreen(videoId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as FotosFaceisApp).container
    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }
    val videos by container.libraryRepository.videos.collectAsStateWithLifecycle()
    val exportState by VideoExportManager.state.collectAsStateWithLifecycle()

    var loadedOnce by remember(videoId) { mutableStateOf(false) }
    LaunchedEffect(videoId) {
        runCatching { container.libraryRepository.load() }
        loadedOnce = true
    }
    val entry = videos.firstOrNull { it.id == videoId }

    // Receita editável só para esta exportação; começa com a receita do vídeo.
    var recipe by remember(videoId) { mutableStateOf<FilterRecipe?>(null) }
    LaunchedEffect(entry?.id) {
        if (entry != null && recipe == null) recipe = entry.recipe
    }
    val currentRecipe = recipe

    // Limpa o resultado ao sair da tela (se ainda estava visível).
    DisposableEffect(videoId) {
        onDispose {
            val s = VideoExportManager.state.value
            if (s is VideoExportState.Completed && s.videoId == videoId) VideoExportManager.clearCompleted()
        }
    }

    // LUT da receita atual → atlas 2D para a prévia.
    val atlas by produceState<LutAtlas?>(initialValue = null, currentRecipe?.lutId, entry?.id) {
        val lutId = currentRecipe?.lutId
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
    val previewLutId = if (atlas != null) currentRecipe?.lutId else null

    // Prévia filtrada (thread GL própria, liberada ao sair).
    val previewFilter = remember(videoId) { OffscreenFilter("ExportPreview") }
    DisposableEffect(previewFilter) {
        onDispose { runCatching { previewFilter.release() } }
    }
    var preview by remember(videoId) { mutableStateOf<ImageBitmap?>(null) }
    var previewLoading by remember(videoId) { mutableStateOf(true) }
    var previewFailed by remember(videoId) { mutableStateOf(false) }
    LaunchedEffect(entry?.id, currentRecipe, previewLutId, atlas != null) {
        val e = entry ?: return@LaunchedEffect
        val r = currentRecipe ?: return@LaunchedEffect
        if (preview == null) previewLoading = true
        val result: ImageBitmap? = withContext(Dispatchers.Default) {
            runCatching {
                val raw = loadPreviewSource(container, e) ?: return@runCatching null
                val filtered = previewFilter.render(raw, r, FilterQuality.VIDEO, previewLutId, atlas)
                if (filtered != null && filtered !== raw) {
                    val img = filtered.asImageBitmap()
                    runCatching { raw.recycle() }
                    img
                } else {
                    raw.asImageBitmap()
                }
            }.getOrNull()
        }
        preview = result
        previewFailed = result == null
        previewLoading = false
    }

    var showSheet by remember { mutableStateOf(false) }
    var localError by remember(videoId) { mutableStateOf<String?>(null) }
    val missingMsg = stringResource(R.string.export_missing_file)
    val running = exportState as? VideoExportState.Running
    val completed = (exportState as? VideoExportState.Completed)?.takeIf { it.videoId == videoId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.video_detail_back)) }
        Text(stringResource(R.string.export_title), style = MaterialTheme.typography.headlineSmall)

        when {
            !loadedOnce -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            entry == null -> Text(
                stringResource(R.string.video_not_found),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                val e = entry
                val r = currentRecipe ?: e.recipe

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        preview != null -> Image(
                            bitmap = preview!!,
                            contentDescription = stringResource(R.string.export_preview_cd),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                        previewLoading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color.White)
                            Text(
                                stringResource(R.string.export_preview_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        else -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                            Text("🎞️", style = MaterialTheme.typography.displayMedium)
                            if (previewFailed) {
                                Text(
                                    stringResource(R.string.export_preview_none),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                    }
                }

                Text(
                    stringResource(R.string.export_recipe_label),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    recipeDisplayName(r, luts),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedButton(
                    onClick = { showSheet = true },
                    enabled = running == null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.export_change_filter)) }

                if (e.isHdr) {
                    Text(
                        stringResource(R.string.export_hdr_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Text(
                    stringResource(R.string.export_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (running != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.export_running_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    stringResource(R.string.export_running_progress, (running.progress * 100f).roundToInt()),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { running.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                stringResource(R.string.export_running_hint),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(
                                onClick = { VideoExportManager.cancel() },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.dialog_cancel)) }
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            localError = null
                            val file = container.videoFileFor(e)
                            if (!file.isFile) {
                                localError = missingMsg
                            } else {
                                val started = VideoExportManager.start(context, e, file, r)
                                if (!started) localError = missingMsg
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.export_start_button)) }
                }

                localError?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (showSheet && currentRecipe != null) {
        val base = currentRecipe!!
        PresetSheet(
            recipe = base,
            luts = luts,
            onUpdate = { transform ->
                val prev = recipe ?: base
                recipe = transform(prev)
            },
            onDismiss = { showSheet = false },
        )
    }

    if (completed != null) {
        ExportResultDialog(
            summary = completed.summary,
            onDismiss = { VideoExportManager.clearCompleted() },
        )
    }
}

@Composable
private fun ExportResultDialog(summary: VideoExportSummary, onDismiss: () -> Unit) {
    val title = when {
        summary.saved -> stringResource(R.string.export_done_title)
        summary.cancelled -> stringResource(R.string.export_cancelled_title)
        else -> stringResource(R.string.export_failed_title)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (summary.saved) {
                    val name = summary.displayName.orEmpty()
                    val loc = summary.location ?: "Movies/Fotos Fáceis"
                    Text(stringResource(R.string.export_done_body, name, loc))
                } else if (summary.cancelled) {
                    Text(stringResource(R.string.export_cancelled_body))
                } else {
                    Text(
                        summary.error ?: stringResource(R.string.export_failed_title),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                summary.warning?.takeIf { it.isNotBlank() && summary.saved }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_ok)) }
        },
    )
}

/** Carrega a miniatura de capa (≤720 px) ou, se faltar, decodifica um quadro do meio do vídeo. */
private fun loadPreviewSource(container: com.francoestaile.fotosfaceis.AppContainer, entry: VideoEntry): Bitmap? {
    val thumb = runCatching { container.thumbFor(entry) }.getOrNull()
    if (thumb != null && thumb.isFile) {
        val decoded = runCatching { decodeScaled(thumb, 720) }.getOrNull()
        if (decoded != null) return decoded
    }
    val file = runCatching { container.videoFileFor(entry) }.getOrNull() ?: return null
    if (!file.isFile) return null
    val midUs = (entry.durationMs.coerceAtLeast(0L) * 1000L) / 2L
    return try {
        FrameDecoder.decodeFrame(file, midUs, entry.rotationDegrees, maxSide = 720)
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Throwable) {
        null
    }
}

private fun decodeScaled(file: File, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    var sample = 1
    while (maxOf(w, h) / sample > maxSide * 2) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
}
