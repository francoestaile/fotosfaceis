package com.francoestaile.fotosfaceis.camera

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registra o histórico curto dos binds da câmera e serializa rebind/unbind. */
class CameraBindController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private val events = ArrayDeque<String>(40)
    private val _log = MutableStateFlow("")
    val log: StateFlow<String> = _log.asStateFlow()
    private val _activeStage = MutableStateFlow("")
    val activeStage: StateFlow<String> = _activeStage.asStateFlow()

    fun setStage(stage: RearCameraStage?) {
        _activeStage.value = stage?.let { "Degrau ${it.letter}: ${stageLabel(it)}" } ?: ""
    }

    private fun stageLabel(stage: RearCameraStage): String = when (stage) {
        RearCameraStage.FILTER_1080 -> "traseira com filtro 1080p/30"
        RearCameraStage.FILTER_720 -> "traseira com filtro 720p"
        RearCameraStage.NO_EFFECT -> "traseira sem efeito no preview"
        RearCameraStage.PREVIOUS_CAMERA -> "retorno à câmera anterior"
    }

    fun add(level: String, message: String) {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$time [$level] $message"
        if (events.size >= 40) events.removeFirst()
        events.addLast(line)
        _log.value = events.joinToString("\n")
    }

    fun addException(stage: String, startMs: Long, throwable: Throwable) {
        val elapsed = System.currentTimeMillis() - startMs
        val stack = throwable.stackTrace.take(4).joinToString(" | ") { it.toString() }
        add("EXCEPTION", "$stage (${elapsed} ms): ${throwable.javaClass.simpleName}: ${throwable.message ?: "sem mensagem"}; $stack")
    }

    fun clear() {
        events.clear()
        _log.value = ""
    }

    fun serialBind(block: suspend () -> Boolean): Job = scope.launch {
        mutex.withLock {
            val ok = runCatching { block() }.getOrElse { t ->
                add("ERRO", "bind lançou: ${t.message ?: t.javaClass.simpleName}")
                false
            }
            if (!ok) add("FALHA", "bind não concluído")
        }
    }

    /** Fila serial para liberar GL/EGL antes de iniciar o próximo bind. */
    suspend fun waitForRelease(timeoutMs: Long = 500L, release: suspend () -> Unit) {
        mutex.withLock {
            runCatching { release() }
            delay(timeoutMs.coerceAtMost(1500L))
        }
    }
}

object CameraSwipeLogic {
    /** Considera swipe horizontal quando dx domina dy por pelo menos 1.25x. */
    fun isHorizontal(dx: Float, dy: Float, slop: Float = 18f): Boolean =
        kotlin.math.abs(dx) >= slop && kotlin.math.abs(dx) >= kotlin.math.abs(dy) * 1.25f
}

object CameraWatchdogLogic {
    fun nextFallback(current: CameraFallbackStage): CameraFallbackStage = when (current) {
        CameraFallbackStage.FILTER -> CameraFallbackStage.NO_FILTER
        CameraFallbackStage.NO_FILTER -> CameraFallbackStage.FHD_30
        CameraFallbackStage.FHD_30 -> CameraFallbackStage.PREVIOUS_CAMERA
        CameraFallbackStage.PREVIOUS_CAMERA -> CameraFallbackStage.STOP
        CameraFallbackStage.STOP -> CameraFallbackStage.STOP
    }
}

enum class CameraFallbackStage { FILTER, NO_FILTER, FHD_30, PREVIOUS_CAMERA, STOP }
