package com.francoestaile.fotosfaceis.ui.diagnostics

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.camera.CameraCapability
import com.francoestaile.fotosfaceis.camera.CameraCapabilitySummary
import com.francoestaile.fotosfaceis.filter.TestPatternRenderer
import com.francoestaile.fotosfaceis.frames.TriageMetrics
import com.francoestaile.fotosfaceis.lut.CubeParseResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.ui.recipeDisplayName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.ClipData
import android.content.ClipboardManager

/**
 * Diagnóstico (Etapa 1.4): mostra dados do OpenGL ES do contexto offscreen e renderiza
 * um bitmap de teste com a receita atual em LIGHT e PHOTO usando [TestPatternRenderer].
 */
@Composable
fun DiagnosticsDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as FotosFaceisApp
    val container = app.container
    val recipe by container.cameraUiState.recipe.collectAsStateWithLifecycle()
    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }
    var loading by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<TestPatternRenderer.DiagnosticsResult?>(null) }
    val cameraLog by container.cameraBindController.log.collectAsStateWithLifecycle()
    val activeCameraStage by container.cameraBindController.activeStage.collectAsStateWithLifecycle()
    val triageMetric by TriageMetrics.latest.collectAsStateWithLifecycle()
    val cameraCapabilities by produceState<List<CameraCapabilitySummary>>(initialValue = emptyList()) {
        value = runCatching {
            val future = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(context)
            val provider = future.get()
            listOf(
                "Frontal" to androidx.camera.core.CameraSelector.Builder().requireLensFacing(androidx.camera.core.CameraSelector.LENS_FACING_FRONT).build(),
                "Traseira" to androidx.camera.core.CameraSelector.Builder().requireLensFacing(androidx.camera.core.CameraSelector.LENS_FACING_BACK).build(),
            ).mapNotNull { (named, selector) ->
                if (!provider.hasCamera(selector)) null
                else runCatching { CameraCapability.summarize(named, provider.getCameraInfo(selector)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    LaunchedEffect(recipe) {
        loading = true
        val res = withContext(Dispatchers.Default) {
            val atlas = recipe.lutId?.let { lutId ->
                val parsed = container.lutRepository.loadLut(lutId) as? CubeParseResult.Success
                parsed?.let { runCatching { LutAtlas.build(it.lut) }.getOrNull() }
            }
            runCatching { TestPatternRenderer.render(recipe, recipe.lutId, atlas) }.getOrElse { t ->
                TestPatternRenderer.DiagnosticsResult(null, null, null, null, t.message ?: "erro desconhecido")
            }
        }
        result?.light?.let { runCatching { it.recycle() } }
        result?.photo?.let { runCatching { it.recycle() } }
        result = res
        loading = false
    }

    DisposableEffect(Unit) {
        onDispose {
            result?.light?.let { runCatching { it.recycle() } }
            result?.photo?.let { runCatching { it.recycle() } }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.diag_recipe, recipeDisplayName(recipe, luts)),
                    style = MaterialTheme.typography.bodyMedium,
                )

                Text(stringResource(R.string.diag_triage_metrics), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = triageMetric?.text ?: stringResource(R.string.diag_triage_metrics_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text(stringResource(R.string.diag_camera_log_title), style = MaterialTheme.typography.titleSmall)
                if (activeCameraStage.isNotBlank()) Text(activeCameraStage, style = MaterialTheme.typography.bodySmall)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = cameraLog.ifBlank { stringResource(R.string.diag_camera_log_empty) },
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (cameraCapabilities.isNotEmpty()) {
                    Text(stringResource(R.string.diag_camera_capabilities), style = MaterialTheme.typography.titleSmall)
                    cameraCapabilities.forEach { cap ->
                        Text(
                            text = "${cap.name}: ${cap.qualities.joinToString(" · ")}\nFPS: ${cap.fpsRanges.joinToString(" · ")}\nFoto máxima: ${cap.photoMax}\n4K: ${if (cap.supportsUhd) "sim" else "não"} · 60 fps: ${if (cap.supports60) "sim" else "não"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                androidx.compose.material3.OutlinedButton(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Fotos Fáceis - Registro da câmera", cameraLog))
                }) { Text(stringResource(R.string.diag_camera_copy)) }

                val info = result?.info
                if (info != null) {
                    Text(
                        text = stringResource(
                            R.string.diag_gl_info,
                            info.glVersion.ifBlank { "?" },
                            info.renderer.ifBlank { "?" },
                            info.maxTextureSize,
                            stringResource(if (info.hasOesExternal) R.string.diag_supported else R.string.diag_unsupported),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val error = result?.error
                if (error != null) {
                    Text(
                        text = stringResource(R.string.diag_error, error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                result?.lutWarning?.let { warn ->
                    Text(
                        text = stringResource(R.string.diag_lut_warning, warn),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (loading) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.diag_testing), style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    val light = result?.light
                    val photo = result?.photo
                    if (light != null) {
                        Text(stringResource(R.string.diag_light), style = MaterialTheme.typography.labelLarge)
                        Image(
                            bitmap = light.asImageBitmap(),
                            contentDescription = stringResource(R.string.diag_light),
                            modifier = Modifier.fillMaxWidth(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    if (photo != null) {
                        Text(stringResource(R.string.diag_photo), style = MaterialTheme.typography.labelLarge)
                        Image(
                            bitmap = photo.asImageBitmap(),
                            contentDescription = stringResource(R.string.diag_photo),
                            modifier = Modifier.fillMaxWidth(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }

                Button(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.diag_close))
                }
            }
        }
    }
}
