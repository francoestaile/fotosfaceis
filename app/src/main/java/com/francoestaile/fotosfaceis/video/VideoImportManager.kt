package com.francoestaile.fotosfaceis.video

import android.content.Context
import android.net.Uri
import com.francoestaile.fotosfaceis.FotosFaceisApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Resumo de uma importação (um ou vários vídeos, na ordem em que foram escolhidos). */
data class VideoImportSummary(
    val importedIds: List<String> = emptyList(),
    val total: Int = 0,
    val cancelled: Boolean = false,
    val errors: List<String> = emptyList(),
    val warning: String? = null,
)

/** Estado observável da importação de vídeos (uma ou várias URIs em sequência). */
sealed interface VideoImportState {
    data object Idle : VideoImportState
    data class Running(val index: Int, val total: Int, val progress: Float?) : VideoImportState
    data class Completed(val summary: VideoImportSummary) : VideoImportState
}

/**
 * Coordena a importação sequencial de vídeos da galeria no escopo do app (fora da tela):
 * - [start] aceita uma ou várias URIs (Photo Picker, seletor de documentos ou ACTION_SEND);
 * - progresso (`index/total` e bytes copiados) e [cancel] (apaga o parcial e para);
 * - ao terminar publica [VideoImportState.Completed]; a UI abre a triagem do primeiro.
 */
object VideoImportManager {

    private val _state = MutableStateFlow<VideoImportState>(VideoImportState.Idle)
    val state: StateFlow<VideoImportState> = _state.asStateFlow()

    private var job: Job? = null

    fun start(context: Context, uris: List<Uri>): Boolean {
        if (uris.isEmpty()) return false
        if (_state.value is VideoImportState.Running) return false
        val app = context.applicationContext as? FotosFaceisApp ?: return false
        val container = app.container
        _state.value = VideoImportState.Running(index = 0, total = uris.size, progress = null)
        job = container.appScope.launch {
            val imported = ArrayList<String>()
            val errors = ArrayList<String>()
            var cancelled = false
            var warning: String? = null
            try {
                for ((i, uri) in uris.withIndex()) {
                    coroutineContext.ensureActive()
                    _state.value = VideoImportState.Running(index = i, total = uris.size, progress = null)
                    val outcome = VideoImporter.import(
                        context = app,
                        uri = uri,
                        moviesDir = container.moviesDir,
                        thumbsDir = container.thumbsDir,
                        library = container.libraryRepository,
                        onProgress = { p ->
                            val cur = _state.value
                            if (cur is VideoImportState.Running) {
                                _state.value = cur.copy(progress = p.coerceIn(0f, 1f))
                            }
                        },
                    )
                    outcome.entry?.let { imported.add(it.id) }
                    if (outcome.warning != null && warning == null) warning = outcome.warning
                    outcome.error?.let { if (errors.size < 4 && it !in errors) errors.add(it) }
                }
            } catch (_: CancellationException) {
                cancelled = true
            } catch (t: Throwable) {
                errors.add(VideoImporter.MSG_COPY_FAILED)
            } finally {
                withContext(NonCancellable) {
                    _state.value = VideoImportState.Completed(
                        VideoImportSummary(
                            importedIds = imported,
                            total = uris.size,
                            cancelled = cancelled,
                            errors = errors,
                            warning = warning,
                        ),
                    )
                    job = null
                }
            }
        }
        return true
    }

    /** Cancela a importação em andamento (o arquivo parcial é apagado). */
    fun cancel() {
        job?.cancel()
    }

    /** Volta ao estado ocioso depois que a UI consumiu o resultado. */
    fun clearCompleted() {
        if (_state.value is VideoImportState.Completed) _state.value = VideoImportState.Idle
    }
}
