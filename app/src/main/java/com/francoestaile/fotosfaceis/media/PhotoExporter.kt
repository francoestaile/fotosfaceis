package com.francoestaile.fotosfaceis.media

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.francoestaile.fotosfaceis.data.LibraryRepository
import com.francoestaile.fotosfaceis.data.SelectedFrame
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.OffscreenFilter
import com.francoestaile.fotosfaceis.frames.FrameDecoder
import com.francoestaile.fotosfaceis.lut.CubeParseResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.lut.LutRepository
import com.francoestaile.fotosfaceis.video.StorageSpace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Resultado da exportação de fotos selecionadas para a galeria. */
data class PhotoExportSummary(
    val saved: Int = 0,
    val failed: Int = 0,
    val cancelled: Boolean = false,
    val warning: String? = null,
    val error: String? = null,
)

/**
 * Exporta os quadros selecionados na triagem como fotos JPEG (~95) na galeria
 * (`Pictures/Fotos Fáceis`), uma por vez:
 * - decodifica o quadro EXATO em resolução cheia ([FrameDecoder]: seek ao keyframe anterior +
 *   decodifica até o timestamp real; rotação do vídeo aplicada);
 * - aplica a receita do vídeo em `QUALITY_PHOTO` (LUT em atlas 2D), reutilizando [OffscreenFilter];
 * - `OutOfMemoryError` → tenta UMA vez em resolução reduzida (lado maior 1920 px) com aviso;
 * - cancelamento entre fotos (e durante a decodificação) mantém as já salvas e persiste
 *   `exportedPhotos`/`selectedFrames` na biblioteca;
 * - nunca lança: falhas viram contagem + mensagem.
 */
object PhotoExporter {

    private const val TAG = "PhotoExporter"
    const val FALLBACK_MAX_SIDE = 1920
    private const val JPEG_QUALITY = 95

    suspend fun exportSelected(
        context: Context,
        library: LibraryRepository,
        entry: VideoEntry,
        videoFile: File,
        timestampsUs: List<Long>,
        lutRepository: LutRepository,
        saveOriginal: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PhotoExportSummary = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val ordered = timestampsUs.distinct().sorted()
        if (ordered.isEmpty()) return@withContext PhotoExportSummary(error = MSG_NOTHING_SELECTED)
        if (!videoFile.isFile) return@withContext PhotoExportSummary(error = MSG_VIDEO_MISSING)

        val rot = ((entry.rotationDegrees % 360) + 360) % 360
        val swap = rot == 90 || rot == 270
        val outW = if (swap) entry.height else entry.width
        val outH = if (swap) entry.width else entry.height
        val needed = StorageSpace.estimatedPhotosBytes(outW.coerceAtLeast(1), outH.coerceAtLeast(1), ordered.size)
        val available = StorageSpace.availableBytes(app.filesDir)
        if (available > 0L && !StorageSpace.hasEnoughSpace(available, needed)) {
            return@withContext PhotoExportSummary(error = MSG_NO_SPACE)
        }

        val atlas: LutAtlas? = entry.recipe.lutId?.let { lutId ->
            when (val parsed = runCatching { lutRepository.loadLut(lutId) }.getOrNull()) {
                is CubeParseResult.Success -> runCatching { LutAtlas.build(parsed.lut) }.getOrNull()
                else -> null
            }
        }
        val lutId = if (atlas != null) entry.recipe.lutId else null

        val filter = OffscreenFilter("PhotoExportFilter")
        var saved = 0
        var failed = 0
        var cancelled = false
        var warning: String? = null
        var filteredFallbackWarning: String? = null
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        try {
            for ((index, ts) in ordered.withIndex()) {
                currentCoroutineContext().ensureActive()
                var decoded: Bitmap? = null
                var reduced = false
                try {
                    decoded = FrameDecoder.decodeFrame(videoFile, ts, entry.rotationDegrees, maxSide = null)
                } catch (_: OutOfMemoryError) {
                    decoded = null
                }
                if (decoded == null) {
                    // Uma única tentativa em resolução reduzida (evita OOM em fotos 4K/1080p).
                    decoded = try {
                        FrameDecoder.decodeFrame(videoFile, ts, entry.rotationDegrees, maxSide = FALLBACK_MAX_SIDE)
                    } catch (_: OutOfMemoryError) {
                        null
                    }
                    if (decoded != null) reduced = true
                }
                if (decoded == null) {
                    failed++
                    onProgress(index + 1, ordered.size)
                    continue
                }
                if (reduced) warning = MSG_REDUCED

                var output: Bitmap? = decoded
                val filtered = filter.render(decoded, entry.recipe, FilterQuality.PHOTO, lutId, atlas)
                if (filtered != null) {
                    output = filtered
                } else {
                    filter.lastWarning?.let { filteredFallbackWarning = MSG_FILTER_FALLBACK }
                }

                val displayName = "FotosFaceis_${stamp}_${(index + 1).toString().padStart(2, '0')}.jpg"
                val target = output ?: decoded
                if (saveOriginal) {
                    val originalName = displayName.removeSuffix(".jpg") + "_original.jpg"
                    runCatching { MediaStoreSaver.saveImage(app, decoded, originalName, JPEG_QUALITY) }
                }
                val result = runCatching {
                    MediaStoreSaver.saveImage(app, target, displayName, JPEG_QUALITY)
                }.getOrNull()
                when (result) {
                    is MediaStoreSaver.SaveResult.Saved -> saved++
                    is MediaStoreSaver.SaveResult.Failed -> {
                        failed++
                        if (result.message == MediaStoreSaver.MSG_NO_PERMISSION) {
                            // Sem permissão não adianta tentar as demais.
                            warning = warning ?: result.message
                        }
                    }
                    null -> failed++
                }

                if (filtered != null && filtered !== decoded) runCatching { filtered.recycle() }
                runCatching { decoded.recycle() }
                currentCoroutineContext().ensureActive()
                onProgress(index + 1, ordered.size)
            }
        } catch (_: CancellationException) {
            cancelled = true
        } catch (t: Throwable) {
            Log.w(TAG, "falha na exportação de fotos: ${t.message}")
            if (saved == 0 && failed == 0) {
                return@withContext PhotoExportSummary(error = MSG_SAVE_FAILED)
            }
        } finally {
            filter.release()
        }

        // Persiste a seleção e o total de fotos exportadas (mesmo se cancelado após salvar algumas).
        withContext(NonCancellable) {
            runCatching {
                library.update(entry.id) { cur ->
                    cur.copy(
                        selectedFrames = ordered.map { SelectedFrame(it) },
                        exportedPhotos = cur.exportedPhotos + saved,
                    )
                }
            }
        }

        PhotoExportSummary(
            saved = saved,
            failed = failed,
            cancelled = cancelled,
            warning = warning ?: filteredFallbackWarning,
            error = if (!cancelled && saved == 0) MSG_SAVE_FAILED else null,
        )
    }

    const val MSG_NOTHING_SELECTED = "Nenhuma foto selecionada para exportar."
    const val MSG_VIDEO_MISSING = "O arquivo de vídeo não foi encontrado."
    const val MSG_NO_SPACE = "Sem espaço suficiente para exportar as fotos."
    const val MSG_SAVE_FAILED = "Não foi possível exportar as fotos para a galeria."
    const val MSG_REDUCED = "Uma ou mais fotos foram salvas em resolução reduzida por falta de memória."
    const val MSG_FILTER_FALLBACK = "Não foi possível aplicar o filtro em uma ou mais fotos; elas foram salvas sem filtro."
}
