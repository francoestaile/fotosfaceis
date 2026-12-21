package com.francoestaile.fotosfaceis.ui.triage

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.statusBarsPadding
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.OffscreenFilter
import com.francoestaile.fotosfaceis.frames.FrameCache
import com.francoestaile.fotosfaceis.lut.LutAtlas

@Composable
fun TriageFullScreen(
    timestampUs: Long,
    videoId: String,
    candidates: List<Long>,
    cache: FrameCache,
    filter: OffscreenFilter,
    recipe: FilterRecipe,
    lutId: String?,
    atlas: LutAtlas?,
    onClose: () -> Unit,
    onKeep: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
) {
    var current by remember(timestampUs) { mutableStateOf(timestampUs) }
    var showOriginal by remember { mutableStateOf(false) }
    var dragDx by remember { mutableStateOf(0f) }

    val rawFile = remember(current) { cache.candidateFile(videoId, current) }
    val filteredFile = remember(current, lutId) { cache.filteredCandidateFile(videoId, current, lutId) }
    val image by produceState(initialValue = cache.loadFiltered(filteredFile), current, showOriginal, recipe, lutId, atlas) {
        if (showOriginal) {
            value = cache.load(rawFile)
        } else {
            val cached = cache.loadFiltered(filteredFile)
            if (cached != null) value = cached else {
                val raw = cache.load(rawFile)
                val rendered = raw?.let { filter.render(it, recipe, FilterQuality.PHOTO, lutId, atlas) }
                if (rendered != null) {
                    cache.saveJpeg(filteredFile, rendered, 95)
                    value = cache.loadFiltered(filteredFile) ?: rendered
                } else value = raw
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .pointerInput(current) {
                detectTapGestures(
                    onLongPress = { showOriginal = true },
                    onPress = {
                        tryAwaitRelease()
                        showOriginal = false
                    },
                )
            }
            .pointerInput(current) {
                detectDragGestures(
                    onDrag = { _, drag -> dragDx += drag.x },
                    onDragEnd = {
                        if (kotlin.math.abs(dragDx) >= 60f) {
                            val index = candidates.indexOf(current).coerceAtLeast(0)
                            val next = if (dragDx < 0) (index + 1).coerceAtMost(candidates.lastIndex)
                            else (index - 1).coerceAtLeast(0)
                            if (next in candidates.indices) current = candidates[next]
                        }
                        dragDx = 0f
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)) {
            TextButton(onClick = { showOriginal = true }) { Text("Original", color = Color.White) }
            TextButton(onClick = { showOriginal = false }) { Text("Com filtro", color = Color.White) }
        }

        image?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.triage_fullscreen_hint),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Text(stringResource(R.string.triage_fullscreen_fine_hint))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("←") }
                OutlinedButton(onClick = { onDiscard(current) }, modifier = Modifier.weight(1f)) { Text("❌") }
                Button(onClick = { onKeep(current) }, modifier = Modifier.weight(1f)) { Text("✅") }
            }
        }
    }
}
