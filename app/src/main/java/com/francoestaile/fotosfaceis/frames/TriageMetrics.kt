package com.francoestaile.fotosfaceis.frames

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Métricas recentes da análise para o Diagnóstico. */
object TriageMetrics {
    data class Sample(
        val durationMs: Long,
        val framesDecoded: Int,
        val candidates: Int,
        val timestampMs: Long,
    ) {
        val fps: Float get() = if (durationMs <= 0) 0f else framesDecoded * 1000f / durationMs
        val text: String get() = "${durationMs} ms · ${"%.1f".format(fps)} fps · $framesDecoded quadros · $candidates candidatas"
    }

    private val _latest = MutableStateFlow<Sample?>(null)
    val latest: StateFlow<Sample?> = _latest.asStateFlow()

    fun record(durationMs: Long, framesDecoded: Int, candidates: Int) {
        _latest.value = Sample(durationMs, framesDecoded, candidates, System.currentTimeMillis())
    }
}
