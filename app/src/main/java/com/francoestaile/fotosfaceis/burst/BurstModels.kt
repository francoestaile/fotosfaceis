package com.francoestaile.fotosfaceis.burst

import com.francoestaile.fotosfaceis.filter.FilterRecipe
import kotlinx.serialization.Serializable

@Serializable
data class BurstPhoto(
    val fileName: String,
    val capturedAtMs: Long,
)

@Serializable
data class BurstSession(
    val id: String,
    val createdAtMs: Long,
    val camera: String,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val mirrored: Boolean,
    val intervalMs: Long,
    val photos: List<BurstPhoto> = emptyList(),
    val recipe: FilterRecipe = FilterRecipe(),
    val selectedPhotos: List<String> = emptyList(),
    val exportedPhotos: Int = 0,
)

object BurstScheduling {
    fun scheduleNext(lastStartMs: Long, nowMs: Long, targetIntervalMs: Long, effectiveAverageMs: Long): Long {
        val elapsed = (nowMs - lastStartMs).coerceAtLeast(0L)
        val slow = maxOf(effectiveAverageMs, elapsed)
        return if (slow >= targetIntervalMs) targetIntervalMs.coerceAtLeast(250L) else targetIntervalMs
    }

    fun limitByCount(requested: Int, availableSpaceBytes: Long, safetyBytes: Long = 128L * 1024 * 1024): Int {
        if (availableSpaceBytes <= safetyBytes) return 0
        return requested.coerceIn(0, 150)
    }

    fun adjustedInterval(targetMs: Long, measuredCaptureMs: Long): Long {
        return if (measuredCaptureMs > targetMs) measuredCaptureMs else targetMs
    }
}
