package com.francoestaile.fotosfaceis.ui.triage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.camera.CameraSwipeLogic
import com.francoestaile.fotosfaceis.frames.FrameCache
import com.francoestaile.fotosfaceis.frames.FrameScore
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.OffscreenFilter
import com.francoestaile.fotosfaceis.lut.LutAtlas
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TriageGrid(
    candidates: List<FrameScore>,
    selected: Set<Long>,
    discarded: Set<Long>,
    videoId: String,
    cache: FrameCache,
    videoWidth: Int,
    videoHeight: Int,
    filter: OffscreenFilter,
    recipe: FilterRecipe,
    lutId: String?,
    atlas: LutAtlas?,
    onKeep: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
    onOpen: (Long) -> Unit,
    gridState: LazyGridState,
) {
    val scope = rememberCoroutineScope()
    val aspect = if (videoWidth > 0 && videoHeight > 0) videoWidth.toFloat() / videoHeight.toFloat() else 9f / 16f
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
    ) {
        items(candidates, key = { it.timestampUs }) { candidate ->
            val ts = candidate.timestampUs
            var visible by remember(ts) { mutableStateOf(true) }
            var offsetX by remember(ts) { mutableStateOf(0f) }
            AnimatedVisibility(visible = visible, exit = fadeOut()) {
                Card(modifier = Modifier.animateItem().padding(3.dp).aspectRatio(aspect)) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val filteredFile = remember(ts, lutId) { cache.filteredCandidateFile(videoId, ts, lutId) }
                        val bitmap by produceState<android.graphics.Bitmap?>(initialValue = cache.loadFiltered(filteredFile), ts, recipe, lutId, atlas) {
                            val existing = cache.loadFiltered(filteredFile)
                            if (existing != null) {
                                value = existing
                            } else {
                                val raw = cache.load(cache.candidateFile(videoId, ts))
                                    ?: runCatching { android.graphics.BitmapFactory.decodeFile(cache.candidateFile(videoId, ts).absolutePath) }.getOrNull()
                                val rendered = raw?.let { source ->
                                    filter.render(source, recipe, FilterQuality.LIGHT, lutId, atlas)
                                }
                                if (rendered != null) {
                                    cache.saveJpeg(filteredFile, rendered, 85)
                                    value = cache.loadFiltered(filteredFile) ?: rendered
                                } else {
                                    value = raw
                                }
                                if (rendered != null && rendered !== raw) runCatching { rendered.recycle() }
                            }
                        }
                        val currentBitmap = bitmap
                        if (currentBitmap != null) {
                            Image(
                                bitmap = currentBitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                                    .offset { IntOffset(offsetX.roundToInt(), 0) }
                                    .graphicsLayer {
                                        alpha = (1f - kotlin.math.abs(offsetX) / 600f).coerceIn(0.35f, 1f)
                                    }
                                    .pointerInput(ts) {
                                        detectTapGestures(onTap = { onOpen(ts) })
                                    }
                                    .pointerInput(ts) {
                                        var dx = 0f
                                        var dy = 0f
                                        detectDragGestures(
                                            onDrag = { _, drag -> dx += drag.x; dy += drag.y },
                                            onDragEnd = {
                                                if (CameraSwipeLogic.isHorizontal(dx, dy)) {
                                                    if (dx > 0) onKeep(ts) else {
                                                        visible = false
                                                        offsetX = -300f
                                                        scope.launch {
                                                            delay(120)
                                                            onDiscard(ts)
                                                        }
                                                    }
                                                }
                                                dx = 0f
                                                dy = 0f
                                            },
                                        )
                                    },
                            )
                        } else {
                            Box(Modifier.fillMaxSize().background(Color(0x22000000)), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color(0xAAFFFFFF))
                            }
                        }
                        if (ts in selected) {
                            Box(Modifier.fillMaxSize().background(Color(0x5500A000)), contentAlignment = Alignment.TopEnd) {
                                Text("✅", modifier = Modifier.padding(4.dp), color = Color.White)
                            }
                        } else if (ts in discarded) {
                            Text("❌", modifier = Modifier.align(Alignment.TopEnd).padding(4.dp), color = Color.White)
                        }
                        androidx.compose.material3.TextButton(
                            onClick = { onKeep(ts) },
                            modifier = Modifier.align(Alignment.BottomStart),
                        ) { Text("✅") }
                        androidx.compose.material3.TextButton(
                            onClick = {
                                visible = false
                                offsetX = -300f
                                scope.launch { delay(120); onDiscard(ts) }
                            },
                            modifier = Modifier.align(Alignment.BottomEnd),
                        ) { Text("❌") }
                    }
                }
            }
        }
    }
}
