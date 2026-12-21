package com.francoestaile.fotosfaceis.video

import java.io.File

/**
 * Cálculos puros de espaço livre (testáveis em JVM) usados antes de importar e exportar.
 */
object StorageSpace {

    /** Margem de segurança deixada livre no armazenamento. */
    const val SAFETY_BYTES: Long = 32L * 1024 * 1024

    /** Menor estimativa de tamanho de uma foto exportada (512 KiB). */
    const val MIN_PHOTO_BYTES: Long = 512L * 1024

    /** Menor estimativa para o vídeo temporário exportado (32 MiB). */
    const val MIN_VIDEO_EXPORT_BYTES: Long = 32L * 1024 * 1024

    /** True se, após reservar [safetyBytes], ainda sobram [neededBytes] livres. */
    fun hasEnoughSpace(
        availableBytes: Long,
        neededBytes: Long,
        safetyBytes: Long = SAFETY_BYTES,
    ): Boolean {
        if (availableBytes < 0L || neededBytes < 0L) return false
        if (availableBytes <= safetyBytes) return false
        val safeAvailable = availableBytes - safetyBytes
        return safeAvailable >= neededBytes
    }

    /** Estimativa conservadora do tamanho de um JPEG ~95 em resolução cheia. */
    fun estimatedPhotoBytes(width: Int, height: Int): Long {
        val pixels = width.coerceAtLeast(0).toLong() * height.coerceAtLeast(0).toLong()
        return (pixels / 2L).coerceAtLeast(MIN_PHOTO_BYTES)
    }

    /** Estimativa total para exportar [count] fotos (resolução w×h). */
    fun estimatedPhotosBytes(width: Int, height: Int, count: Int): Long {
        if (count <= 0) return 0L
        val per = estimatedPhotoBytes(width, height)
        return per * count.toLong()
    }

    /** Estimativa para o arquivo temporário da exportação de vídeo (1,5× o bruto). */
    fun estimatedVideoExportBytes(sourceBytes: Long): Long {
        val scaled = if (sourceBytes > Long.MAX_VALUE / 3) Long.MAX_VALUE else sourceBytes * 3 / 2
        return scaled.coerceAtLeast(MIN_VIDEO_EXPORT_BYTES)
    }

    /** Espaço livre real em [dir] (0 se indisponível). Nunca lança. */
    fun availableBytes(dir: File): Long {
        val usable = runCatching { dir.usableSpace }.getOrDefault(0L)
        return if (usable > 0L) usable else 0L
    }
}
