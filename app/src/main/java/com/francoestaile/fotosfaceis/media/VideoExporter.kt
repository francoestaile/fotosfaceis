package com.francoestaile.fotosfaceis.media

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.francoestaile.fotosfaceis.data.LibraryRepository
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.lut.CubeParseResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.lut.LutRepository
import com.francoestaile.fotosfaceis.video.StorageSpace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/** Resultado de uma exportação de vídeo com filtro. */
data class VideoExportSummary(
    val saved: Boolean = false,
    val cancelled: Boolean = false,
    val displayName: String? = null,
    val location: String? = null,
    val error: String? = null,
    val warning: String? = null,
)

/**
 * Exporta um vídeo com o filtro da receita usando o Media3 Transformer:
 * 1. pré-checagens (arquivo, permissão de escrita na galeria, espaço livre, LUT);
 * 2. `EditedMediaItem` com [FilterGlEffect] (H.264/AAC; sem processadores de áudio → áudio
 *    preservado; orientação e fps originais mantidos);
 * 3. saída temporária em `cacheDir/export/`;
 * 4. cópia para `Movies/Fotos Fáceis` via [MediaStoreSaver], registro de `exportedVideoAtMs`
 *    na biblioteca e remoção do temporário (sempre, inclusive em cancelamento/erro).
 *
 * Nunca lança: falhas e cancelamento viram [VideoExportSummary].
 */
object VideoExporter {

    private const val TAG = "VideoExporter"
    const val EXPORT_DIR_NAME = "export"
    private const val POLL_INTERVAL_MS = 200L

    private data class Precheck(
        val error: String? = null,
        val lutId: String? = null,
        val atlas: LutAtlas? = null,
    )

    private data class TransformOutcome(
        val success: Boolean = false,
        val cancelled: Boolean = false,
        val error: String? = null,
    )

    suspend fun export(
        context: Context,
        entry: VideoEntry,
        videoFile: File,
        recipe: FilterRecipe,
        lutRepository: LutRepository,
        library: LibraryRepository,
        onProgress: (Float) -> Unit = {},
    ): VideoExportSummary {
        val app = context.applicationContext

        val pre = withContext(Dispatchers.IO) {
            if (!videoFile.isFile) return@withContext Precheck(error = MSG_VIDEO_MISSING)
            if (!MediaStoreSaver.hasWritePermission(app)) {
                return@withContext Precheck(error = MediaStoreSaver.MSG_NO_PERMISSION)
            }
            val available = StorageSpace.availableBytes(app.cacheDir)
            val needed = StorageSpace.estimatedVideoExportBytes(videoFile.length())
            if (available > 0L && !StorageSpace.hasEnoughSpace(available, needed)) {
                return@withContext Precheck(error = MSG_NO_SPACE)
            }
            val atlas: LutAtlas? = recipe.lutId?.let { id ->
                when (val parsed = runCatching { lutRepository.loadLut(id) }.getOrNull()) {
                    is CubeParseResult.Success -> runCatching { LutAtlas.build(parsed.lut) }.getOrNull()
                    else -> null
                }
            }
            Precheck(lutId = if (atlas != null) recipe.lutId else null, atlas = atlas)
        }
        pre.error?.let { return VideoExportSummary(error = it) }

        val dir = File(app.cacheDir, EXPORT_DIR_NAME)
        val work = File(dir, "export_${entry.id}_${System.currentTimeMillis()}.mp4")
        try {
            withContext(Dispatchers.IO) {
                runCatching { dir.mkdirs() }
                // Limpa temporários órfãos de execuções anteriores.
                runCatching {
                    dir.listFiles()?.forEach { f ->
                        if (f.isFile && f.absolutePath != work.absolutePath) f.delete()
                    }
                }
            }
        } catch (_: Throwable) {
            // se nem listar for possível, o start do Transformer reportará o erro
        }

        val warningRef = AtomicReference<String?>(null)
        val outcome = try {
            withContext(Dispatchers.Main.immediate) {
                runTransformer(
                    app = app,
                    input = videoFile,
                    output = work,
                    recipe = recipe,
                    lutId = pre.lutId,
                    atlas = pre.atlas,
                    onProgress = { p -> onProgress(p.coerceIn(0f, 1f)) },
                    onWarning = { msg -> warningRef.compareAndSet(null, msg) },
                )
            }
        } catch (_: CancellationException) {
            TransformOutcome(cancelled = true)
        } catch (t: Throwable) {
            Log.w(TAG, "falha inesperada na exportação: ${t.message}")
            TransformOutcome(error = MSG_EXPORT_FAILED)
        }

        return withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                finishExport(app, entry, work, outcome, warningRef.get(), library)
            }
        }
    }

    private suspend fun finishExport(
        app: Context,
        entry: VideoEntry,
        work: File,
        outcome: TransformOutcome,
        warning: String?,
        library: LibraryRepository,
    ): VideoExportSummary {
        try {
            if (outcome.cancelled) return VideoExportSummary(cancelled = true, warning = warning)
            if (!outcome.success || outcome.error != null) {
                return VideoExportSummary(error = outcome.error ?: MSG_EXPORT_FAILED, warning = warning)
            }
            if (!work.isFile || work.length() <= 0L) {
                return VideoExportSummary(error = MSG_EXPORT_FAILED, warning = warning)
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "FotosFaceis_$stamp.mp4"
            return when (val res = MediaStoreSaver.saveVideo(app, work, displayName)) {
                is MediaStoreSaver.SaveResult.Saved -> {
                    runCatching {
                        library.update(entry.id) { it.copy(exportedVideoAtMs = System.currentTimeMillis()) }
                    }
                    VideoExportSummary(
                        saved = true,
                        displayName = res.displayName,
                        location = res.location,
                        warning = warning,
                    )
                }
                is MediaStoreSaver.SaveResult.Failed -> VideoExportSummary(error = res.message, warning = warning)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao finalizar exportação: ${t.message}")
            return VideoExportSummary(error = MSG_EXPORT_FAILED, warning = warning)
        } finally {
            runCatching { work.delete() }
        }
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private suspend fun runTransformer(
        app: Context,
        input: File,
        output: File,
        recipe: FilterRecipe,
        lutId: String?,
        atlas: LutAtlas?,
        onProgress: (Float) -> Unit,
        onWarning: (String) -> Unit,
    ): TransformOutcome = suspendCancellableCoroutine { cont ->
        val handler = Handler(Looper.getMainLooper())
        val done = AtomicBoolean(false)
        val progressHolder = ProgressHolder()
        var transformer: Transformer? = null

        val poll = object : Runnable {
            override fun run() {
                if (done.get() || !cont.isActive) return
                val t = transformer ?: return
                try {
                    if (t.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(progressHolder.progress / 100f)
                    }
                } catch (_: Throwable) {
                    // sem progresso disponível neste instante
                }
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }

        fun finish(result: TransformOutcome) {
            if (!done.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            if (cont.isActive) cont.resume(result)
        }

        try {
            val effect = FilterGlEffect(recipe = recipe, lutId = lutId, atlas = atlas, onWarning = onWarning)
            val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(input)))
                .setEffects(Effects(emptyList(), listOf(effect)))
                .build()
            val t = Transformer.Builder(app)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finish(TransformOutcome(success = true))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        Log.w(TAG, "erro do Transformer: ${exportException.errorCodeName} ${exportException.message}")
                        finish(TransformOutcome(error = mapExportError(exportException)))
                    }
                })
                .build()
            transformer = t
            cont.invokeOnCancellation {
                handler.post {
                    done.set(true)
                    handler.removeCallbacksAndMessages(null)
                    runCatching { t.cancel() }
                }
            }
            t.start(edited, output.absolutePath)
            handler.postDelayed(poll, POLL_INTERVAL_MS)
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao iniciar Transformer: ${t.message}")
            finish(TransformOutcome(error = MSG_EXPORT_FAILED))
        }
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun mapExportError(e: ExportException): String = when (e.errorCode) {
        ExportException.ERROR_CODE_DECODER_INIT_FAILED,
        ExportException.ERROR_CODE_DECODING_FAILED,
        ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        -> MSG_DECODE_FAILED
        ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
        ExportException.ERROR_CODE_ENCODING_FAILED,
        ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
        -> MSG_ENCODE_FAILED
        ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
        ExportException.ERROR_CODE_AUDIO_PROCESSING_FAILED,
        -> MSG_FILTER_FAILED
        ExportException.ERROR_CODE_MUXING_FAILED,
        ExportException.ERROR_CODE_MUXING_TIMEOUT,
        ExportException.ERROR_CODE_MUXING_APPEND,
        ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
        ExportException.ERROR_CODE_IO_NO_PERMISSION,
        -> MSG_SAVE_FAILED
        else -> MSG_EXPORT_FAILED
    }

    const val MSG_VIDEO_MISSING = "O arquivo de vídeo não foi encontrado."
    const val MSG_NO_SPACE = "Sem espaço suficiente para exportar o vídeo."
    const val MSG_DECODE_FAILED = "Não foi possível decodificar este vídeo neste aparelho."
    const val MSG_ENCODE_FAILED = "Não foi possível codificar o vídeo em H.264 neste aparelho."
    const val MSG_FILTER_FAILED = "Não foi possível aplicar o filtro ao vídeo neste aparelho."
    const val MSG_SAVE_FAILED = "Não foi possível salvar o vídeo na galeria."
    const val MSG_EXPORT_FAILED = "Não foi possível exportar o vídeo."
}
