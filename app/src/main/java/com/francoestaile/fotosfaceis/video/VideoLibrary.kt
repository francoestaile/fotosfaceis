package com.francoestaile.fotosfaceis.video

import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.data.VideoSource
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Monta a [VideoEntry] de um clipe gravado/importado: lê metadados, gera miniatura
 * em disco (`thumbs/<id>.jpg`) e devolve a entrada pronta para a biblioteca.
 */
object VideoLibrary {

    const val THUMBS_DIR = "thumbs"

    fun thumbFile(thumbsDir: File, videoId: String): File = File(thumbsDir, "$videoId.jpg")

    suspend fun createEntry(
        thumbsDir: File,
        videoFile: File,
        recipe: FilterRecipe,
        source: VideoSource,
        durationFallbackMs: Long = 0L,
        createdAtMs: Long = System.currentTimeMillis(),
        originalName: String? = null,
        codecMime: String? = null,
        isHdr: Boolean = false,
    ): VideoEntry? = withContext(Dispatchers.IO) {
        val meta = VideoInfoReader.read(videoFile) ?: return@withContext null
        val id = UUID.randomUUID().toString()
        runCatching { thumbsDir.mkdirs() }
        runCatching { VideoInfoReader.saveThumbnail(videoFile, thumbFile(thumbsDir, id)) }
        VideoEntry(
            id = id,
            fileName = videoFile.name,
            createdAtMs = createdAtMs,
            durationMs = if (meta.durationMs > 0L) meta.durationMs else durationFallbackMs,
            width = meta.width,
            height = meta.height,
            rotationDegrees = meta.rotationDegrees,
            fps = meta.fps,
            source = source,
            recipe = recipe,
            originalName = originalName,
            codecMime = codecMime,
            isHdr = isHdr,
        )
    }
}
