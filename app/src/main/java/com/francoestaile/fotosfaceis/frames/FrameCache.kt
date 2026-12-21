package com.francoestaile.fotosfaceis.frames

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream

/**
 * Cache de miniaturas da triagem em disco + LRU:
 * - disco: `cacheDir/frames/<videoId>/c_<timestampUs>.jpg` (candidatas, lado maior ≤ 720 px,
 *   JPEG ~85) e `f_<timestampUs>.jpg` (janela de ajuste fino, lado maior ≤ 540 px);
 * - memória: [LruCache] limitado a ~1/8 da memória máxima do app, medido em bytes de bitmap.
 *
 * Os bitmaps guardados no LRU NÃO devem ser reciclados por quem os usa (o cache é dono).
 */
class FrameCache(
    cacheDir: File,
    maxMemoryBytes: Long = (Runtime.getRuntime().maxMemory() / 8L).coerceAtLeast(8L * 1024 * 1024),
) {
    private val root = File(cacheDir, "frames")

    private val lru = object : LruCache<String, Bitmap>(maxMemoryBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    val memoryLimitBytes: Int get() = lru.maxSize()

    fun dirFor(videoId: String): File = File(root, sanitize(videoId))

    fun candidateFile(videoId: String, timestampUs: Long): File = File(dirFor(videoId), "c_$timestampUs.jpg")

    fun fineFile(videoId: String, timestampUs: Long): File = File(dirFor(videoId), "f_$timestampUs.jpg")

    fun filteredCandidateFile(videoId: String, timestampUs: Long, lutId: String?): File =
        File(dirFor(videoId), "g_${lutId?.replace(':', '_') ?: "none"}_$timestampUs.jpg")

    fun loadFiltered(file: File): Bitmap? {
        val key = "filtered:" + file.absolutePath
        lru.get(key)?.let { return it }
        val decoded = decode(file) ?: return null
        lru.put(key, decoded)
        return lru.get(key) ?: decoded
    }

    /** Grava [bitmap] como JPEG em [file] (via arquivo temporário). Não recicla o bitmap. */
    fun saveJpeg(file: File, bitmap: Bitmap, quality: Int = 85): Boolean {
        val dir = file.parentFile ?: return false
        return try {
            if (!dir.exists() && !dir.mkdirs()) return false
            val tmp = File(dir, file.name + ".tmp")
            val ok = FileOutputStream(tmp).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) }
            if (!ok) {
                runCatching { tmp.delete() }
                return false
            }
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                runCatching { tmp.delete() }
                return false
            }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao salvar miniatura: ${t.message}")
            false
        }
    }

    /** Lê e decodifica um JPEG do cache de disco (sem passar pelo LRU). */
    fun decode(file: File): Bitmap? {
        if (!file.isFile) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    /** Bitmap em memória (LRU) para a chave — ex.: retorno filtrado ou bruto já decodificado. */
    fun memory(key: String): Bitmap? = lru.get(key)

    fun putMemory(key: String, bitmap: Bitmap) {
        if (key.isNotBlank()) lru.put(key, bitmap)
    }

    /** Carrega [file] pelo LRU (decodifica do disco na primeira vez). */
    fun load(file: File): Bitmap? {
        val key = "raw:" + file.absolutePath
        lru.get(key)?.let { return it }
        val decoded = decode(file) ?: return null
        lru.put(key, decoded)
        return lru.get(key) ?: decoded
    }

    /** Remove as miniaturas da janela fina antiga de um vídeo. */
    fun clearFine(videoId: String) {
        val dir = dirFor(videoId)
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith("f_")) {
                    val key = "raw:" + f.absolutePath
                    lru.remove(key)
                    f.delete()
                }
            }
        }
    }

    /** Apaga todas as miniaturas em disco de um vídeo e limpa o LRU. */
    fun clearVideo(videoId: String) {
        lru.evictAll()
        runCatching { dirFor(videoId).deleteRecursively() }
    }

    /** Apaga todo o cache de miniaturas. */
    fun clearAll() {
        lru.evictAll()
        runCatching { root.deleteRecursively() }
    }

    /** Tamanho total em disco (bytes). */
    fun diskBytes(): Long = runCatching {
        root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    companion object {
        private const val TAG = "FrameCache"

        /** Lado máximo das miniaturas de candidatas (±0,75 s). */
        const val CANDIDATE_MAX_SIDE = 720

        /** Lado máximo das miniaturas da janela de ajuste fino. */
        const val FINE_MAX_SIDE = 540

        fun sanitize(videoId: String): String =
            videoId.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_' }.joinToString("")
    }
}
