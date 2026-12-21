package com.francoestaile.fotosfaceis.burst

import android.content.Context
import android.os.Environment
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

sealed interface BurstCaptureState {
    data object Idle : BurstCaptureState
    data class Running(val count: Int, val elapsedMs: Long, val effectiveIntervalMs: Long, val errors: Int) : BurstCaptureState
    data class Finished(val count: Int, val errors: Int, val sessionId: String) : BurstCaptureState
}

class BurstCaptureManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<BurstCaptureState>(BurstCaptureState.Idle)
    val state: StateFlow<BurstCaptureState> = _state.asStateFlow()
    @Volatile private var running = false
    private var job: Job? = null

    fun start(imageCapture: ImageCapture, session: BurstSession, limit: Int?) {
        if (running) return
        running = true
        val root = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: File(context.filesDir, "Pictures")
        val dir = File(root, "rajadas/${session.id}").apply { mkdirs() }
        val startMs = System.currentTimeMillis()
        val photos = mutableListOf<BurstPhoto>()
        var errors = 0
        var effective = session.intervalMs
        job = scope.launch {
            var count = 0
            while (running && (limit == null || count < limit) && currentCoroutineActive()) {
                ensureActive()
                val before = System.currentTimeMillis()
                val file = File(dir, "IMG_%04d.jpg".format(count + 1))
                val saved = captureOne(imageCapture, file)
                val elapsed = (System.currentTimeMillis() - before).coerceAtLeast(1L)
                effective = BurstScheduling.adjustedInterval(session.intervalMs, elapsed)
                if (saved) {
                    count++
                    photos += BurstPhoto(file.name, before)
                } else errors++
                val totalElapsed = System.currentTimeMillis() - startMs
                _state.value = BurstCaptureState.Running(count, totalElapsed, effective, errors)
                if (limit != null && count >= limit) break
                val remaining = (effective - elapsed).coerceAtLeast(0L)
                delay(remaining)
            }
            running = false
            _state.value = BurstCaptureState.Finished(count = photos.size, errors = errors, sessionId = session.id)
        }
    }

    fun stop() {
        running = false
        job?.cancel()
        job = null
    }

    private suspend fun captureOne(imageCapture: ImageCapture, file: File): Boolean =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val options = ImageCapture.OutputFileOptions.Builder(file).build()
                imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (cont.isActive) cont.resume(true)
                    }
                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(false)
                    }
                })
            }
        }

    private fun currentCoroutineActive(): Boolean = running
}
