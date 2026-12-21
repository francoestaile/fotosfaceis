package com.francoestaile.fotosfaceis.ui.videos

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.data.VideoSource
import com.francoestaile.fotosfaceis.ui.recipeDisplayName
import com.francoestaile.fotosfaceis.video.VideoPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Carrega a miniatura JPEG do disco fora da main thread. */
@Composable
private fun rememberThumb(file: File?, key: Any?): ImageBitmap? {
    var bitmap by remember(file?.absolutePath, key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file?.absolutePath, key) {
        val f = file
        bitmap = if (f != null && f.isFile) {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
            }
        } else {
            null
        }
    }
    return bitmap
}

@Composable
fun VideosScreen(
    onOpenVideo: (String) -> Unit,
    onImportFromGallery: () -> Unit = {},
) {
    val context = LocalContext.current
    val container = (context.applicationContext as FotosFaceisApp).container
    val videos by container.libraryRepository.videos.collectAsStateWithLifecycle()
    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) {
        runCatching { container.libraryRepository.load() }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.videos_title), style = MaterialTheme.typography.headlineMedium)
        Button(
            onClick = onImportFromGallery,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.videos_import_gallery)) }
        if (videos.isNotEmpty()) {
            Text(
                stringResource(R.string.videos_subtitle, videos.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (videos.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("🎞️", style = MaterialTheme.typography.displayLarge)
                Text(
                    stringResource(R.string.videos_empty_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    stringResource(R.string.videos_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(videos, key = { it.id }) { entry ->
                    VideoCard(
                        entry = entry,
                        thumbFile = container.thumbFor(entry),
                        luts = luts,
                        onClick = { onOpenVideo(entry.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoCard(
    entry: VideoEntry,
    thumbFile: File,
    luts: List<LutInfo>,
    onClick: () -> Unit,
) {
    val thumb = rememberThumb(thumbFile, entry.id)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(124.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = entry.fileName,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Text("🎞️", style = MaterialTheme.typography.headlineMedium)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xAA000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        VideoPaths.formatDuration(entry.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    recipeDisplayName(entry.recipe, luts),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    VideoPaths.formatDate(entry.createdAtMs),
                    style = MaterialTheme.typography.bodySmall,
                )
                val shortSide = minOf(entry.width, entry.height)
                Text(
                    stringResource(
                        R.string.video_meta_format,
                        VideoPaths.formatDuration(entry.durationMs),
                        entry.width,
                        entry.height,
                        entry.fps.roundToInt().coerceAtLeast(1),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (shortSide > 0) {
                    Text(
                        entry.fileName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun VideoDetailScreen(
    videoId: String,
    onBack: () -> Unit,
    onExtractPhotos: () -> Unit = {},
    onExportVideo: () -> Unit = {},
) {
    val context = LocalContext.current
    val container = (context.applicationContext as FotosFaceisApp).container
    val videos by container.libraryRepository.videos.collectAsStateWithLifecycle()
    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val entry = videos.firstOrNull { it.id == videoId }
    val thumb = rememberThumb(entry?.let { container.thumbFor(it) }, entry?.id)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = onBack) {
            Text(stringResource(R.string.video_detail_back))
        }
        Text(stringResource(R.string.video_detail_title), style = MaterialTheme.typography.headlineSmall)

        if (entry == null) {
            Text(
                stringResource(R.string.video_not_found),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb,
                    contentDescription = entry.fileName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text("🎞️", style = MaterialTheme.typography.displayMedium)
            }
        }

        Text(entry.fileName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.video_detail_date, VideoPaths.formatDate(entry.createdAtMs)))
        Text(stringResource(R.string.video_detail_duration, VideoPaths.formatDuration(entry.durationMs)))
        Text(stringResource(R.string.video_detail_resolution, entry.width, entry.height, entry.rotationDegrees))
        Text(stringResource(R.string.video_detail_fps, entry.fps.roundToInt().coerceAtLeast(1)))
        Text(
            stringResource(
                R.string.video_detail_source,
                stringResource(
                    if (entry.source == VideoSource.RECORDED) R.string.video_source_recorded else R.string.video_source_imported,
                ),
            ),
        )

        HorizontalDivider()
        Text(stringResource(R.string.video_detail_recipe), style = MaterialTheme.typography.titleMedium)
        Text(
            recipeDisplayName(entry.recipe, luts),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )

        HorizontalDivider()
        Text(stringResource(R.string.video_detail_actions), style = MaterialTheme.typography.titleMedium)

        Button(onClick = onExtractPhotos, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.video_detail_extract))
        }
        OutlinedButton(onClick = onExportVideo, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.video_detail_export_video))
        }

        OutlinedButton(
            onClick = { confirmDelete = true },
            enabled = !deleting,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Text(
                stringResource(R.string.video_detail_delete),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    if (confirmDelete && entry != null) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text(stringResource(R.string.video_detail_delete_confirm_title)) },
            text = { Text(stringResource(R.string.video_detail_delete_confirm_msg, entry.fileName)) },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        if (deleting) return@TextButton
                        deleting = true
                        scope.launch {
                            runCatching { container.deleteVideoAndFiles(entry) }
                            deleting = false
                            confirmDelete = false
                            onBack()
                        }
                    },
                ) {
                    Text(stringResource(R.string.dialog_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }, enabled = !deleting) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}
