package com.francoestaile.fotosfaceis.video

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Convenções de nomes, datas e duração dos vídeos (puro Kotlin, testável em JVM).
 */
object VideoPaths {

    const val CLIP_PREFIX = "CLIP_"
    const val IMPORT_PREFIX = "IMPORT_"

    /**
     * Extensão a usar na cópia importada: mantém a original quando é alfanumérica curta
     * (mkv, mov, 3gp, webm, m4v, ...); caso contrário usa `mp4`.
     */
    fun importExtension(originalName: String?): String {
        val name = originalName
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.trim()
            .orEmpty()
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return "mp4"
        val raw = name.substring(dot + 1).lowercase(Locale.US)
        if (raw == "mp4") return "mp4"
        val valid = raw.length in 1..5 && raw.all { it in 'a'..'z' || it in '0'..'9' }
        return if (valid) raw else "mp4"
    }

    /**
     * Próximo arquivo de cópia importada em [moviesDir]: `IMPORT_yyyyMMdd_HHmmss.<ext>`.
     * Em colisão no mesmo segundo acrescenta `_1`, `_2`, ...
     */
    fun newImportFile(moviesDir: File, originalName: String?, nowMs: Long = System.currentTimeMillis()): File {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
        val ext = importExtension(originalName)
        var candidate = File(moviesDir, "$IMPORT_PREFIX$ts.$ext")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(moviesDir, "${IMPORT_PREFIX}${ts}_$suffix.$ext")
            suffix++
        }
        return candidate
    }

    /**
     * Próximo arquivo de clipe em [moviesDir]: `CLIP_yyyyMMdd_HHmmss.mp4`.
     * Se já existir um arquivo no mesmo segundo, acrescenta `_1`, `_2`, ...
     */
    fun newClipFile(moviesDir: File, nowMs: Long = System.currentTimeMillis()): File {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
        var candidate = File(moviesDir, "${CLIP_PREFIX}$ts.mp4")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(moviesDir, "${CLIP_PREFIX}${ts}_$suffix.mp4")
            suffix++
        }
        return candidate
    }

    /** Formata duração em ms como `mm:ss` (ou `h:mm:ss` a partir de 1 hora). */
    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L)) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** Data/hora local no formato `dd/MM/yyyy HH:mm`. */
    fun formatDate(epochMs: Long): String {
        return SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(epochMs))
    }
}
