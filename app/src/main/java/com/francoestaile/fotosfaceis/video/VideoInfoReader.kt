package com.francoestaile.fotosfaceis.video

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/** Metadados lidos de um arquivo de vídeo. */
data class VideoMetadata(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val fps: Float,
)

/**
 * Lê metadados e gera miniatura de capa usando [MediaMetadataRetriever]
 * (nunca lança: retorna null/false e registra log em falha).
 */
object VideoInfoReader {

    private const val TAG = "VideoInfoReader"
    private const val THUMB_MAX_SIDE = 640
    private const val THUMB_JPEG_QUALITY = 85

    fun read(file: File): VideoMetadata? {
        if (!file.isFile) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val fps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toFloatOrNull()
                ?.takeIf { it.isFinite() && it > 0f }
                ?: 30f
            if (width <= 0 || height <= 0) return null
            VideoMetadata(
                durationMs = duration.coerceAtLeast(0L),
                width = width,
                height = height,
                rotationDegrees = ((rotation % 360) + 360) % 360,
                fps = fps,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao ler metadados: ${t.message}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Extrai um quadro e salva como JPEG reduzido (lado maior ≤ [maxSide]) em [outFile]. */
    fun saveThumbnail(file: File, outFile: File, maxSide: Int = THUMB_MAX_SIDE): Boolean {
        if (!file.isFile) return false
        val retriever = MediaMetadataRetriever()
        var frame: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            retriever.setDataSource(file.absolutePath)
            // Pega um quadro próximo do início (evita possível primeiro quadro preto).
            frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(-1L)
                ?: return false
            val longest = maxOf(frame.width, frame.height)
            scaled = if (longest > maxSide) {
                val ratio = maxSide.toFloat() / longest.toFloat()
                Bitmap.createScaledBitmap(
                    frame,
                    (frame.width * ratio).toInt().coerceAtLeast(1),
                    (frame.height * ratio).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                frame
            }
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, THUMB_JPEG_QUALITY, out)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao gerar miniatura: ${t.message}")
            runCatching { outFile.delete() }
            false
        } finally {
            runCatching { retriever.release() }
            if (scaled != null && scaled !== frame) runCatching { scaled.recycle() }
            frame?.let { runCatching { it.recycle() } }
        }
    }
}
