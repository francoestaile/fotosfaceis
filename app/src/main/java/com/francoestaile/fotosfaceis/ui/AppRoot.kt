package com.francoestaile.fotosfaceis.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.MainActivity
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.camera.CameraScreen
import com.francoestaile.fotosfaceis.ui.export.ExportVideoScreen
import com.francoestaile.fotosfaceis.ui.photo.PhotoEditorScreen
import com.francoestaile.fotosfaceis.ui.pick.PickScreen
import com.francoestaile.fotosfaceis.ui.settings.SettingsScreen
import com.francoestaile.fotosfaceis.ui.triage.TriageScreen
import com.francoestaile.fotosfaceis.ui.videos.VideoDetailScreen
import com.francoestaile.fotosfaceis.ui.videos.VideosScreen
import com.francoestaile.fotosfaceis.video.VideoImportManager
import com.francoestaile.fotosfaceis.video.VideoImportState
import com.francoestaile.fotosfaceis.video.VideoImportSummary
import com.francoestaile.fotosfaceis.lut.LutImportManager

private data class Tab(
    val route: String,
    val emoji: String,
    @param:StringRes val labelRes: Int,
)

private val tabs = listOf(
    Tab("camera", "📷", R.string.tab_camera_label),
    Tab("videos", "🎞️", R.string.tab_videos_label),
    Tab("pick", "🖼️", R.string.tab_pick_label),
    Tab("settings", "⚙️", R.string.tab_settings_label),
)

/** Máximo de vídeos escolhidos de uma vez no seletor múltiplo. */
private const val MAX_IMPORT_ITEMS = 20

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    var cameraFocused by remember { mutableStateOf(false) }
    var editingPhotoPath by remember { mutableStateOf<String?>(null) }
    val showBottomBar = tabs.any { it.route == currentRoute } && !(currentRoute == "camera" && cameraFocused)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = context.applicationContext as FotosFaceisApp
    val importState by VideoImportManager.state.collectAsStateWithLifecycle()
    val lutAddedTemplate = stringResource(R.string.lut_added, "%1s")
    val unknownCubeText = stringResource(R.string.cube_error_unknown)

    // Vídeos recebidos por "Compartilhar" (ACTION_SEND / ACTION_SEND_MULTIPLE).
    val activity = context as? MainActivity
    LaunchedEffect(activity) {
        activity?.sharedUris?.collect { uris ->
            if (uris.isNotEmpty()) {
                activity.consumeSharedUris()
                VideoImportManager.start(app, uris)
            }
        }
    }

    LaunchedEffect(activity) {
        activity?.sharedCubeUris?.collect { uris ->
            if (uris.isNotEmpty()) {
                activity.consumeSharedCubeUris()
                val summary = LutImportManager.importUris(context, uris)
                val message = when {
                    summary.imported.isNotEmpty() -> lutAddedTemplate.replace("%1s", summary.imported.first())
                    summary.skipped.isNotEmpty() -> summary.skipped.first()
                    else -> unknownCubeText
                }
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) VideoImportManager.start(app, listOf(uri))
    }
    val multiplePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_IMPORT_ITEMS),
    ) { uris ->
        if (uris.isNotEmpty()) VideoImportManager.start(app, uris)
    }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) VideoImportManager.start(app, listOf(uri))
    }
    val openMultiple = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) VideoImportManager.start(app, uris)
    }
    val pickerAvailable = remember {
        runCatching { ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context) }.getOrDefault(false)
    }
    val videoOnlyRequest = remember {
        PickVisualMediaRequest.Builder()
            .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly)
            .build()
    }
    val onPickSingle: () -> Unit = {
        val launched = pickerAvailable && runCatching { singlePicker.launch(videoOnlyRequest) }.isSuccess
        if (!launched) runCatching { openDocument.launch(arrayOf("video/*")) }
    }
    val onPickMultiple: () -> Unit = {
        val launched = pickerAvailable && runCatching { multiplePicker.launch(videoOnlyRequest) }.isSuccess
        if (!launched) runCatching { openMultiple.launch(arrayOf("video/*")) }
    }

    val openPhotoInEditor: (android.net.Uri) -> Unit = { uri ->
        scope.launch {
            val copiedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "edit_photo").apply { mkdirs() }
                    val dst = File(dir, "current.jpg")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dst.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching null
                    if (dst.isFile && dst.length() > 0L) dst.absolutePath else null
                }.getOrNull()
            }
            if (copiedPath != null) {
                editingPhotoPath = copiedPath
                runCatching { nav.navigate("photo_editor") { launchSingleTop = true } }
            } else {
                android.widget.Toast.makeText(
                    context,
                    context.getString(R.string.photo_editor_load_failed),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) openPhotoInEditor(uri)
    }
    val openPhotoDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openPhotoInEditor(uri)
    }
    val imageOnlyRequest = remember {
        PickVisualMediaRequest.Builder()
            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
            .build()
    }
    val onPickPhoto: () -> Unit = {
        val launched = pickerAvailable && runCatching { photoPicker.launch(imageOnlyRequest) }.isSuccess
        if (!launched) runCatching { openPhotoDocument.launch(arrayOf("image/*")) }
    }

    // Ao concluir com sucesso, abre a triagem do primeiro vídeo importado.
    LaunchedEffect(importState) {
        val completed = importState as? VideoImportState.Completed ?: return@LaunchedEffect
        val firstId = completed.summary.importedIds.firstOrNull() ?: return@LaunchedEffect
        runCatching { nav.navigate("triage/$firstId") { launchSingleTop = true } }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Text(tab.emoji, fontSize = 20.sp) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "camera",
            modifier = Modifier.padding(padding),
        ) {
            composable("camera") {
                CameraScreen(
                    onFocusedModeChanged = { cameraFocused = it },
                    onPickPhotoToEdit = onPickPhoto,
                )
            }
            composable("photo_editor") {
                PhotoEditorScreen(
                    sourcePath = editingPhotoPath,
                    onBack = { nav.popBackStack() },
                )
            }
            composable("videos") {
                VideosScreen(
                    onOpenVideo = { id -> nav.navigate("video/$id") },
                    onImportFromGallery = onPickMultiple,
                )
            }
            composable(
                route = "video/{videoId}",
                arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
            ) { entry ->
                val videoId = entry.arguments?.getString("videoId").orEmpty()
                VideoDetailScreen(
                    videoId = videoId,
                    onBack = { nav.popBackStack() },
                    onExtractPhotos = { nav.navigate("triage/$videoId") },
                    onExportVideo = { nav.navigate("export/$videoId") },
                )
            }
            composable(
                route = "export/{videoId}",
                arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
            ) { entry ->
                val videoId = entry.arguments?.getString("videoId").orEmpty()
                ExportVideoScreen(videoId = videoId, onBack = { nav.popBackStack() })
            }
            composable(
                route = "triage/{videoId}",
                arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
            ) { entry ->
                val videoId = entry.arguments?.getString("videoId").orEmpty()
                TriageScreen(videoId = videoId, onBack = { nav.popBackStack() })
            }
            composable("pick") {
                PickScreen(
                    onOpenTriage = { id -> nav.navigate("triage/$id") },
                    onPickFromGallery = onPickSingle,
                    onPickPhotoFromGallery = onPickPhoto,
                )
            }
            composable("settings") { SettingsScreen() }
        }
    }

    when (val s = importState) {
        is VideoImportState.Running -> ImportProgressDialog(
            state = s,
            onCancel = { VideoImportManager.cancel() },
        )
        is VideoImportState.Completed -> ImportResultDialog(
            summary = s.summary,
            onDismiss = { VideoImportManager.clearCompleted() },
        )
        else -> Unit
    }
}

@Composable
private fun ImportProgressDialog(state: VideoImportState.Running, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.import_running_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.import_running_progress, state.index + 1, state.total))
                val p = state.progress
                if (p != null) {
                    LinearProgressIndicator(
                        progress = { p.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    stringResource(R.string.import_running_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.import_cancel)) }
        },
    )
}

@Composable
private fun ImportResultDialog(summary: VideoImportSummary, onDismiss: () -> Unit) {
    val count = summary.importedIds.size
    val title = when {
        count > 0 -> stringResource(R.string.import_done_title)
        summary.cancelled -> stringResource(R.string.import_cancelled_title)
        else -> stringResource(R.string.import_failed_title)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    count == 1 -> Text(stringResource(R.string.import_done_one))
                    count > 1 -> Text(stringResource(R.string.import_done_many, count))
                    summary.cancelled -> Text(stringResource(R.string.import_cancelled_body))
                    else -> Unit
                }
                if (summary.cancelled && count > 0) {
                    Text(stringResource(R.string.import_cancelled_partial, count))
                }
                if (summary.errors.isNotEmpty()) {
                    val msg = if (summary.errors.size == 1) {
                        summary.errors.first()
                    } else {
                        stringResource(R.string.import_partial_errors, summary.errors.size, summary.total)
                    }
                    Text(
                        msg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                summary.warning?.let {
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
