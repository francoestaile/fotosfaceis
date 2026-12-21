package com.francoestaile.fotosfaceis.data

import kotlinx.serialization.Serializable

@Serializable
enum class VideoSource { RECORDED, IMPORTED }

@Serializable
data class SelectedFrame(val timestampUs: Long)

@Serializable
data class VideoEntry(
    val id: String,
    val fileName: String,
    val createdAtMs: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val fps: Float,
    val source: VideoSource,
    val recipe: com.francoestaile.fotosfaceis.filter.FilterRecipe,
    val selectedFrames: List<SelectedFrame> = emptyList(),
    val exportedPhotos: Int = 0,
    val exportedVideoAtMs: Long? = null,
    /** Nome original do arquivo (para vídeos importados). */
    val originalName: String? = null,
    /** MIME do codec de vídeo detectado (ex.: video/avc, video/hevc). */
    val codecMime: String? = null,
    /** Vídeo importado em HDR/10 bits (as cores exportadas podem ficar diferentes). */
    val isHdr: Boolean = false,
)

enum class LutOrigin { BUILTIN, USER }

data class LutInfo(
    val id: String,
    val displayName: String,
    val size: Int,
    val origin: LutOrigin,
    val fileName: String,
)
