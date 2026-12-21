package com.francoestaile.fotosfaceis.media

import android.content.Context
import android.content.Intent
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Estado observável da exportação de vídeo (única por vez). */
sealed interface VideoExportState {
    data object Idle : VideoExportState
    data class Running(val videoId: String, val progress: Float) : VideoExportState
    data class Completed(val videoId: String, val summary: VideoExportSummary) : VideoExportState
}

/**
 * Coordena a exportação de vídeo em segundo plano (com [ExportService] em primeiro plano
 * quando o sistema permite). Guarda o último resultado até a UI confirmar ([clearCompleted]).
 */
object VideoExportManager {

    private val _state = MutableStateFlow<VideoExportState>(VideoExportState.Idle)
    val state: StateFlow<VideoExportState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    fun isRunning(): Boolean = _state.value is VideoExportState.Running

    /** Inicia a exportação; devolve false se já houver uma em andamento ou faltar contexto. */
    fun start(context: Context, entry: VideoEntry, videoFile: File, recipe: FilterRecipe): Boolean {
        val app = context.applicationContext
        if (isRunning()) return false
        val container = (app as? FotosFaceisApp)?.container ?: return false
        _state.value = VideoExportState.Running(entry.id, 0f)
        job = scope.launch {
            val summary: VideoExportSummary = try {
                VideoExporter.export(
                    context = app,
                    entry = entry,
                    videoFile = videoFile,
                    recipe = recipe,
                    lutRepository = container.lutRepository,
                    library = container.libraryRepository,
                    onProgress = { p ->
                        val cur = _state.value
                        if (cur is VideoExportState.Running && cur.videoId == entry.id) {
                            _state.value = cur.copy(progress = p.coerceIn(0f, 1f))
                        }
                    },
                )
            } catch (_: CancellationException) {
                VideoExportSummary(cancelled = true)
            } catch (t: Throwable) {
                VideoExportSummary(error = t.message ?: VideoExporter.MSG_EXPORT_FAILED)
            }
            _state.value = VideoExportState.Completed(entry.id, summary)
            job = null
            runCatching { app.stopService(Intent(app, ExportService::class.java)) }
        }
        ExportService.start(app)
        return true
    }

    /** Cancela a exportação em andamento (o temporário é apagado e nada vai para a galeria). */
    fun cancel() {
        job?.cancel()
    }

    /** Volta ao estado ocioso depois que a UI consumiu o resultado. */
    fun clearCompleted() {
        if (_state.value is VideoExportState.Completed) _state.value = VideoExportState.Idle
    }
}
