package com.francoestaile.fotosfaceis.video

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.francoestaile.fotosfaceis.data.LibraryRepository
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.data.VideoSource
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.Presets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.coroutines.coroutineContext

/** Resultado da importação de um vídeo da galeria. */
data class ImportOutcome(
    val entry: VideoEntry? = null,
    val cancelled: Boolean = false,
    val error: String? = null,
    val warning: String? = null,
)

/**
 * Importa um vídeo escolhido na galeria (Photo Picker / seletor de documentos / compartilhar):
 * 1. lê nome e tamanho declarados (ContentResolver);
 * 2. confere espaço livre antes de começar;
 * 3. copia em streaming (buffer de 64 KiB) para `moviesDir/IMPORT_yyyyMMdd_HHmmss.<ext>`,
 *    com progresso e cancelamento cooperativo; em cancelamento/erro o arquivo parcial é apagado;
 * 4. valida com [VideoProbe] (faixa de vídeo, decodificador disponível no aparelho, duração);
 * 5. cria a [VideoEntry] (`source = IMPORTED`, receita "natural", nome original, codec, HDR)
 *    e adiciona à biblioteca.
 *
 * O arquivo original da galeria nunca é alterado. Nunca lança (exceto cancelamento, que é
 * relançado depois de limpar o parcial).
 */
object VideoImporter {

    private const val TAG = "VideoImporter"
    private const val BUFFER_SIZE = 64 * 1024
    private const val SPACE_CHECK_EVERY = 2L * 1024 * 1024

    private class NoSpaceException : Exception()

    suspend fun import(
        context: Context,
        uri: Uri,
        moviesDir: File,
        thumbsDir: File,
        library: LibraryRepository,
        recipe: FilterRecipe = Presets.recipeFor("natural"),
        onProgress: (Float) -> Unit = {},
        nowMs: Long = System.currentTimeMillis(),
    ): ImportOutcome = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        var target: File? = null
        var created: VideoEntry? = null
        var committed = false
        try {
            val resolver = app.contentResolver
            val displayName = queryDisplayName(app, uri) ?: DEFAULT_NAME
            val declaredSize = querySize(app, uri)
            runCatching { moviesDir.mkdirs() }

            val available = StorageSpace.availableBytes(moviesDir)
            if (declaredSize != null && declaredSize > 0L) {
                if (available > 0L && !StorageSpace.hasEnoughSpace(available, declaredSize)) {
                    return@withContext ImportOutcome(error = MSG_NO_SPACE)
                }
            } else if (available > 0L && available <= StorageSpace.SAFETY_BYTES) {
                return@withContext ImportOutcome(error = MSG_NO_SPACE)
            }

            val outFile = VideoPaths.newImportFile(moviesDir, displayName, nowMs)
            target = outFile
            val input: InputStream = resolver.openInputStream(uri)
                ?: return@withContext ImportOutcome(error = MSG_UNREADABLE)
            copyStream(
                input = input,
                output = outFile,
                moviesDir = moviesDir,
                declaredSize = declaredSize,
                onProgress = onProgress,
            )

            if (!outFile.isFile || outFile.length() <= 0L) {
                return@withContext ImportOutcome(error = MSG_UNREADABLE)
            }
            when (val probe = VideoProbe.probe(outFile)) {
                null -> return@withContext ImportOutcome(error = MSG_UNREADABLE)
                else -> {
                    if (!probe.hasVideoTrack) return@withContext ImportOutcome(error = MSG_NO_VIDEO_TRACK)
                    if (!probe.decodable) return@withContext ImportOutcome(error = MSG_UNSUPPORTED_CODEC)
                    val meta = VideoInfoReader.read(outFile)
                        ?: return@withContext ImportOutcome(error = MSG_UNREADABLE)
                    val durationMs = if (meta.durationMs > 0L) meta.durationMs else probe.durationMs
                    if (durationMs <= 0L) return@withContext ImportOutcome(error = MSG_NO_DURATION)
                    val entry = VideoLibrary.createEntry(
                        thumbsDir = thumbsDir,
                        videoFile = outFile,
                        recipe = recipe,
                        source = VideoSource.IMPORTED,
                        durationFallbackMs = probe.durationMs,
                        createdAtMs = nowMs,
                        originalName = displayName,
                        codecMime = probe.mime,
                        isHdr = probe.isHdr,
                    ) ?: return@withContext ImportOutcome(error = MSG_UNREADABLE)
                    created = entry
                    library.add(entry)
                    committed = true
                    val warning = if (probe.isHdr) MSG_HDR_WARNING else null
                    ImportOutcome(entry = entry, warning = warning)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoSpaceException) {
            ImportOutcome(error = MSG_NO_SPACE)
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao importar vídeo: ${t.message}")
            ImportOutcome(error = MSG_COPY_FAILED)
        } finally {
            if (!committed) {
                target?.let { f -> runCatching { if (f.isFile) f.delete() } }
                created?.let { e -> runCatching { VideoLibrary.thumbFile(thumbsDir, e.id).delete() } }
            }
        }
    }

    private suspend fun copyStream(
        input: InputStream,
        output: File,
        moviesDir: File,
        declaredSize: Long?,
        onProgress: (Float) -> Unit,
    ) {
        var lastSpaceCheck = 0L
        var copied = 0L
        input.use { ins ->
            FileOutputStream(output).use { out ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = ins.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    out.write(buffer, 0, read)
                    copied += read
                    if (copied - lastSpaceCheck >= SPACE_CHECK_EVERY) {
                        lastSpaceCheck = copied
                        val free = StorageSpace.availableBytes(moviesDir)
                        if (free > 0L && free <= StorageSpace.SAFETY_BYTES) throw NoSpaceException()
                    }
                    if (declaredSize != null && declaredSize > 0L) {
                        onProgress((copied.toDouble() / declaredSize.toDouble()).toFloat().coerceIn(0f, 1f))
                    }
                }
                out.flush()
                runCatching { out.fd.sync() }
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !c.isNull(idx)) c.getString(idx) else null
                }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried.trim()
        val seg = runCatching { uri.lastPathSegment }.getOrNull()?.substringAfterLast('/')?.trim()
        return seg?.takeIf { it.isNotBlank() }
    }

    private fun querySize(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { c ->
                if (!c.moveToFirst()) return@use null
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !c.isNull(idx)) c.getLong(idx) else null
            }
    }.getOrNull()

    private const val DEFAULT_NAME = "video"

    const val MSG_NO_SPACE = "Sem espaço suficiente para importar o vídeo."
    const val MSG_UNREADABLE = "Não foi possível ler este arquivo de vídeo."
    const val MSG_NO_VIDEO_TRACK = "Este arquivo não tem uma faixa de vídeo."
    const val MSG_UNSUPPORTED_CODEC = "Este vídeo usa um formato que o seu aparelho não consegue processar."
    const val MSG_NO_DURATION = "Não foi possível determinar a duração deste vídeo."
    const val MSG_COPY_FAILED = "Não foi possível copiar o vídeo para a biblioteca."
    const val MSG_HDR_WARNING = "Vídeo em HDR/10 bits: as cores das fotos e do vídeo exportados podem ficar diferentes."
}
