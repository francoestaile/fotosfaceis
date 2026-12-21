package com.francoestaile.fotosfaceis.ui.pick

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.AppSettings
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.ui.recipeDisplayName
import com.francoestaile.fotosfaceis.video.VideoPaths

/**
 * Aba 🖼️ Escolher:
 * - botão "Escolher vídeo da galeria" (importa e abre a triagem automaticamente);
 * - "Continuar última triagem" (vídeo aberto por último na triagem);
 * - lista dos vídeos da biblioteca para abrir a triagem.
 */
@Composable
fun PickScreen(
    onOpenTriage: (String) -> Unit,
    onPickFromGallery: () -> Unit,
    onPickPhotoFromGallery: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as FotosFaceisApp).container
    val videos by container.libraryRepository.videos.collectAsStateWithLifecycle()
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) {
        runCatching { container.libraryRepository.load() }
    }
    val last = settings.lastTriageVideoId?.let { id -> videos.firstOrNull { it.id == id } }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.pick_title), style = MaterialTheme.typography.headlineMedium)

        if (onPickPhotoFromGallery != null) {
            Button(
                onClick = onPickPhotoFromGallery,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.pick_choose_photo)) }
        }
        Button(
            onClick = onPickFromGallery,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.pick_choose_gallery)) }

        if (last != null) {
            Text(
                stringResource(R.string.pick_continue_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Card(
                onClick = { onOpenTriage(last.id) },
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "▶️ " + recipeDisplayName(last.recipe, luts),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(
                            R.string.pick_last_summary,
                            last.fileName,
                            VideoPaths.formatDuration(last.durationMs),
                            last.selectedFrames.size,
                            last.exportedPhotos,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Text(
            stringResource(R.string.pick_list_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (videos.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("🖼️", style = MaterialTheme.typography.displayMedium)
                Text(
                    stringResource(R.string.pick_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    stringResource(R.string.pick_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(videos, key = { it.id }) { entry ->
                    VideoPickRow(entry = entry, luts = luts, onClick = { onOpenTriage(entry.id) })
                }
            }
        }
    }
}

@Composable
private fun VideoPickRow(entry: VideoEntry, luts: List<LutInfo>, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("🎞️", style = MaterialTheme.typography.headlineSmall)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    recipeDisplayName(entry.recipe, luts),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(entry.fileName, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                Text(
                    stringResource(
                        R.string.pick_item_meta,
                        VideoPaths.formatDate(entry.createdAtMs),
                        VideoPaths.formatDuration(entry.durationMs),
                        entry.selectedFrames.size,
                        entry.exportedPhotos,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("➡️", style = MaterialTheme.typography.titleMedium)
        }
    }
}
