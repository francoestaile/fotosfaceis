package com.francoestaile.fotosfaceis.camera

import androidx.camera.core.CameraInfo
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector

/** Resumo seguro das capacidades por câmera, consultado pelo Diagnóstico. */
data class CameraCapabilitySummary(
    val name: String,
    val qualities: List<String>,
    val fpsRanges: List<String>,
    val photoMax: String,
    val supportsUhd: Boolean,
    val supports60: Boolean,
)

object CameraCapability {
    fun summarize(name: String, info: CameraInfo): CameraCapabilitySummary {
        val qualities = runCatching { QualitySelector.getSupportedQualities(info) }.getOrDefault(emptyList())
        val fps = runCatching { info.supportedFrameRateRanges }.getOrDefault(emptySet())
            .map { "${it.lower}–${it.upper} fps" }
            .distinct()
            .sorted()
        val photoMax = runCatching {
            val probe = runCatching { info.getIntrinsicZoomRatio() }.getOrNull()
            if (probe == null) "não reportado" else "máxima reportada pelo CameraX"
        }.getOrDefault("não reportado")
        return CameraCapabilitySummary(
            name = name,
            qualities = qualities.map(::qualityName).ifEmpty { listOf("não reportadas") },
            fpsRanges = fps.ifEmpty { listOf("não reportadas") },
            photoMax = photoMax,
            supportsUhd = qualities.contains(Quality.UHD),
            supports60 = fps.any { it.contains("60") },
        )
    }

    private fun qualityName(q: Quality): String = when (q) {
        Quality.SD -> "SD"
        Quality.HD -> "HD"
        Quality.FHD -> "FHD"
        Quality.QHD -> "QHD"
        Quality.UHD -> "UHD/4K"
        else -> q.toString()
    }
}
