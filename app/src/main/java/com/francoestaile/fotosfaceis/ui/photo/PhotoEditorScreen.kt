package com.francoestaile.fotosfaceis.ui.photo

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.camera.PhotoCaptureLogic
import com.francoestaile.fotosfaceis.camera.PresetSheet
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.OffscreenFilter
import com.francoestaile.fotosfaceis.filter.Presets
import com.francoestaile.fotosfaceis.filter.RecipeToUniforms
import com.francoestaile.fotosfaceis.lut.CubeParseResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.media.MediaStoreSaver
import com.francoestaile.fotosfaceis.ui.recipeDisplayName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val PREVIEW_MAX_PX = 1280
private const val EXPORT_MAX_PX = 4096

/**
 * Editor de foto importada da galeria:
 * - Reaproveita [OffscreenFilter], [PresetSheet] (todos os presets incl. Super HD, LUTs `.cube` e ajustes)
 *   e [MediaStoreSaver] (sempre salva uma **nova cópia** em `Pictures/Fotos Fáceis`).
 * - Segurar a foto mostra a versão original sem filtro.
 */
@Composable
fun PhotoEditorScreen(
    sourcePath: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as FotosFaceisApp).container
    val scope = rememberCoroutineScope()

    val sourceFile = remember(sourcePath) { sourcePath?.let(::File) }
    val sourceUri = remember(sourceFile) { sourceFile?.takeIf { it.isFile }?.let(Uri::fromFile) }

    var recipe by remember { mutableStateOf(Presets.recipeFor("natural")) }
    var showSheet by remember { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }

    val offscreen = remember { OffscreenFilter("PhotoEditor") }
    DisposableEffect(Unit) {
        onDispose {
            offscreen.release()
        }
    }

    var previewSource by remember { mutableStateOf<Bitmap?>(null) }
    var previewFiltered by remember { mutableStateOf<Bitmap?>(null) }
    var loadingSource by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }

    // Decodifica a imagem de preview em background (com inSampleSize e EXIF).
    LaunchedEffect(sourceUri) {
        loadingSource = true
        loadError = false
        val bmp = withContext(Dispatchers.IO) {
            sourceUri?.let { MediaStoreSaver.decodeSampledBitmap(context, it, PREVIEW_MAX_PX) }
        }
        val old = previewSource
        previewSource = bmp
        if (old != null && old !== bmp) runCatching { old.recycle() }
        loadingSource = false
        loadError = bmp == null
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { previewFiltered?.recycle() }
            runCatching { previewSource?.recycle() }
        }
    }

    // Carrega atlas da LUT selecionada.
    var activeAtlas by remember { mutableStateOf<Pair<String, LutAtlas>?>(null) }
    LaunchedEffect(recipe.lutId) {
        val lutId = recipe.lutId
        if (lutId == null) {
            activeAtlas = null
        } else {
            val atlas = withContext(Dispatchers.Default) {
                val parsed = runCatching { container.lutRepository.loadLut(lutId) }.getOrNull() as? CubeParseResult.Success
                parsed?.let { runCatching { LutAtlas.build(it.lut) }.getOrNull() }
            }
            activeAtlas = atlas?.let { lutId to it }
        }
    }

    // Re-renderiza o preview quando muda a foto, receita ou LUT.
    LaunchedEffect(previewSource, recipe, activeAtlas) {
        val src = previewSource ?: return@LaunchedEffect
        val lutPair = if (recipe.lutId != null && activeAtlas?.first == recipe.lutId) activeAtlas else null
        val rendered = withContext(Dispatchers.Default) {
            offscreen.render(src, recipe, FilterQuality.LIGHT, lutPair?.first, lutPair?.second)
        }
        if (rendered != null) {
            val old = previewFiltered
            previewFiltered = rendered
            if (old != null && old !== rendered) runCatching { old.recycle() }
        }
    }

    val saveCopy: () -> Unit = saveCopy@{
        if (saving || sourceUri == null) return@saveCopy
        saving = true
        statusMessage = null
        val snapshot = recipe
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                var fullSrc: Bitmap? = null
                var fullFiltered: Bitmap? = null
                try {
                    fullSrc = MediaStoreSaver.decodeSampledBitmap(context, sourceUri, EXPORT_MAX_PX)
                        ?: return@withContext SaveOutcome.Failed(context.getString(R.string.photo_editor_load_failed))
                    val lutId = snapshot.lutId
                    val atlas = if (!lutId.isNullOrBlank()) {
                        val parsed = runCatching { container.lutRepository.loadLut(lutId) }.getOrNull() as? CubeParseResult.Success
                        parsed?.let { runCatching { LutAtlas.build(it.lut) }.getOrNull() }
                    } else null
                    val exporterGl = OffscreenFilter("PhotoEditorSave")
                    fullFiltered = try {
                        exporterGl.render(fullSrc, snapshot, FilterQuality.PHOTO, lutId, atlas)
                    } finally {
                        exporterGl.release()
                    }
                    val toSave = fullFiltered ?: fullSrc
                    val name = PhotoCaptureLogic.photoFileName(System.currentTimeMillis())
                    when (val saved = MediaStoreSaver.saveImage(context, toSave, name, 95)) {
                        is MediaStoreSaver.SaveResult.Saved -> {
                            saved.uri?.let { container.settingsRepository.setLastPhotoUri(it.toString()) }
                            SaveOutcome.Saved(withoutFilter = fullFiltered == null)
                        }
                        is MediaStoreSaver.SaveResult.Failed -> SaveOutcome.Failed(saved.message)
                    }
                } catch (_: OutOfMemoryError) {
                    SaveOutcome.Failed(context.getString(R.string.photo_editor_save_failed))
                } catch (t: Throwable) {
                    SaveOutcome.Failed(t.message ?: context.getString(R.string.photo_editor_save_failed))
                } finally {
                    runCatching { fullFiltered?.recycle() }
                    runCatching { fullSrc?.recycle() }
                }
            }
            saving = false
            when (result) {
                is SaveOutcome.Saved -> {
                    statusIsError = false
                    statusMessage = context.getString(
                        if (result.withoutFilter) R.string.photo_editor_saved_no_filter else R.string.photo_editor_saved,
                    )
                }
                is SaveOutcome.Failed -> {
                    statusIsError = true
                    statusMessage = result.message
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Cabeçalho
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onBack, enabled = !saving) {
                Text(stringResource(R.string.video_detail_back))
            }
            Text(
                text = stringResource(R.string.photo_editor_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(onClick = { showSheet = true }, enabled = !loadingSource && !loadError && !saving) {
                Text(stringResource(R.string.photo_editor_change_filter))
            }
        }

        // Área da foto (segure para comparar antes/depois)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black)
                .pointerInput(previewSource) {
                    detectTapGestures(
                        onPress = {
                            if (previewSource != null) {
                                showOriginal = true
                                tryAwaitRelease()
                                showOriginal = false
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val shown = if (showOriginal) previewSource else (previewFiltered ?: previewSource)
            when {
                loadingSource -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = Color.White)
                        Text(stringResource(R.string.photo_editor_loading), color = Color.White)
                    }
                }
                loadError || shown == null -> {
                    Text(
                        text = stringResource(R.string.photo_editor_load_failed),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                else -> {
                    Image(
                        bitmap = shown.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    if (showOriginal) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xBB000000),
                            contentColor = Color.White,
                        ) {
                            Text(
                                text = stringResource(R.string.photo_editor_showing_original),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        // Barra de status e ações
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = recipeDisplayName(recipe, luts),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.photo_editor_compare_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val msg = statusMessage
            if (msg != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (statusIsError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        color = if (statusIsError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { showSheet = true },
                    enabled = !loadingSource && !loadError && !saving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.photo_editor_change_filter))
                }
                Button(
                    onClick = saveCopy,
                    enabled = !loadingSource && !loadError && !saving,
                    modifier = Modifier.weight(1f),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(stringResource(R.string.photo_editor_save))
                    }
                }
            }
        }
    }

    if (showSheet) {
        PresetSheet(
            recipe = recipe,
            luts = luts,
            onUpdate = { transform -> recipe = RecipeToUniforms.sanitize(transform(recipe)) },
            onDismiss = { showSheet = false },
        )
    }
}

private sealed interface SaveOutcome {
    data class Saved(val withoutFilter: Boolean) : SaveOutcome
    data class Failed(val message: String) : SaveOutcome
}
