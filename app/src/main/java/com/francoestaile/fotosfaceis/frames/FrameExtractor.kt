package com.francoestaile.fotosfaceis.frames

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import com.francoestaile.fotosfaceis.video.YuvConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.nio.ByteBuffer

/** Eventos do fluxo de extração/triagem de um vídeo. */
sealed interface ExtractEvent {
    /** Progresso 0..1 e melhores quadros por janela já fechadas (ordem cronológica). */
    data class Update(val progress: Float, val bestPerWindow: List<FrameScore>) : ExtractEvent

    /** Fim da análise: lista completa de melhores por janela + erro (se nada pôde ser lido). */
    data class Done(val bestPerWindow: List<FrameScore>, val error: String? = null) : ExtractEvent
}

/**
 * Extrai candidatas de um vídeo em streaming:
 * - MediaExtractor + MediaCodec sequenciais (formato YUV420 flexível; `getOutputImage()` →
 *   plano Y com crop/rowStride/pixelStride);
 * - nitidez = variância do Laplaciano no Y reduzido (~480 px de largura);
 * - melhor quadro de cada janela de ~0,75 s (timestamp REAL `presentationTimeUs`, VFR ok);
 * - miniatura de cada melhor quadro (≤ 720 px, já rotacionada) salva em [FrameCache];
 * - cancelamento da corrotina libera codec/extrator no `finally`.
 */
class FrameExtractor(
    private val cache: FrameCache,
    private val config: TriageConfig = TriageConfig(),
) {

    /**
     * Fluxo de análise de [file]. Emite [ExtractEvent.Update] conforme as janelas fecham e
     * um [ExtractEvent.Done] no final. A filtragem pela mediana fica com [FrameSelector]
     * (o chamador pode aplicá-la a cada atualização para mostrar candidatas parciais).
     */
    fun scan(file: File, videoId: String, rotationDegrees: Int): Flow<ExtractEvent> = flow {
        val reader = VideoFrameReader(file)
        val openError = reader.open()
        if (openError != null) {
            emit(ExtractEvent.Done(emptyList(), openError))
            return@flow
        }
        try {
            cache.clearVideo(videoId)
            val format = reader.trackFormat
            val durationUs = runCatching {
                if (format != null && format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            }.getOrDefault(0L).coerceAtLeast(1L)

            val best = ArrayList<FrameScore>()
            var currentWindow = Long.MIN_VALUE
            var windowBestScore = Float.NEGATIVE_INFINITY
            var windowBestTs = -1L
            var windowBestBitmap: Bitmap? = null
            var lastEmitMs = 0L
            var anyFrame = false

            fun flushWindow() {
                val bmp = windowBestBitmap
                if (windowBestTs >= 0L && windowBestScore.isFinite()) {
                    if (bmp != null) {
                        cache.saveJpeg(cache.candidateFile(videoId, windowBestTs), bmp, CANDIDATE_JPEG_QUALITY)
                        runCatching { bmp.recycle() }
                    }
                    best.add(FrameScore(windowBestTs, windowBestScore.coerceAtLeast(0f)))
                } else if (bmp != null) {
                    runCatching { bmp.recycle() }
                }
                windowBestBitmap = null
                windowBestTs = -1L
                windowBestScore = Float.NEGATIVE_INFINITY
            }

            while (true) {
                currentCoroutineContext().ensureActive()
                var frameTs = -1L
                val more = reader.step { ts, image, buffer, outFormat ->
                    frameTs = ts
                    val score = scoreFrame(image, buffer, outFormat)
                    if (score.isNaN()) return@step
                    anyFrame = true
                    val w = FrameSelector.windowIndexOf(ts, config.windowUs)
                    if (w != currentWindow) {
                        flushWindow()
                        currentWindow = w
                    }
                    if (score > windowBestScore) {
                        val bmp = decodeSmall(image, buffer, outFormat, rotationDegrees, FrameCache.CANDIDATE_MAX_SIDE)
                        if (bmp != null) {
                            windowBestBitmap?.let { runCatching { it.recycle() } }
                            windowBestBitmap = bmp
                            windowBestScore = score
                            windowBestTs = ts
                        }
                    }
                }
                if (frameTs >= 0L) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastEmitMs >= PROGRESS_INTERVAL_MS) {
                        lastEmitMs = now
                        // Inclui a janela em andamento (se já tem um melhor) para aparecer antes.
                        val partial = ArrayList<FrameScore>(best.size + 1)
                        partial.addAll(best)
                        val pending = windowBestBitmap
                        if (windowBestTs >= 0L && pending != null && windowBestScore.isFinite()) {
                            partial.add(FrameScore(windowBestTs, windowBestScore.coerceAtLeast(0f)))
                        }
                        emit(ExtractEvent.Update((frameTs.toDouble() / durationUs.toDouble()).toFloat().coerceIn(0f, 1f), partial))
                    }
                }
                if (!more) break
            }
            flushWindow()
            emit(
                ExtractEvent.Done(
                    bestPerWindow = best.toList(),
                    error = if (!anyFrame || best.isEmpty()) MSG_NO_FRAMES else null,
                ),
            )
        } finally {
            reader.close()
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Decodifica uma vez a janela [centerUs ± halfWindowUs] e salva miniaturas menores
     * (≤ [maxSide], `f_<timestampUs>.jpg`). Devolve os timestamps REAIS dos quadros da
     * janela em ordem cronológica (base do ajuste fino quadro a quadro).
     */
    fun decodeWindow(
        file: File,
        videoId: String,
        centerUs: Long,
        rotationDegrees: Int,
        halfWindowUs: Long = FrameTimeNavigator.HALF_WINDOW_US,
        maxSide: Int = FrameCache.FINE_MAX_SIDE,
        checkActive: () -> Unit = {},
    ): List<Long> {
        val lo = (centerUs - halfWindowUs).coerceAtLeast(0L)
        val hi = centerUs + halfWindowUs
        val stamps = ArrayList<Long>()
        val reader = VideoFrameReader(file)
        if (reader.open() != null) return emptyList()
        try {
            cache.clearFine(videoId)
            reader.seekTo(lo, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            while (true) {
                checkActive()
                var stop = false
                val more = reader.step { ts, image, buffer, outFormat ->
                    if (ts < lo) return@step
                    if (ts > hi) {
                        stop = true
                        return@step
                    }
                    val bmp = decodeSmall(image, buffer, outFormat, rotationDegrees, maxSide)
                    if (bmp != null) {
                        if (cache.saveJpeg(cache.fineFile(videoId, ts), bmp, FINE_JPEG_QUALITY)) stamps.add(ts)
                        runCatching { bmp.recycle() }
                    }
                }
                if (stop || !more) break
            }
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao decodificar janela: ${t.message}")
        } finally {
            reader.close()
        }
        stamps.sort()
        return stamps
    }

    private fun scoreFrame(image: Image?, buffer: ByteBuffer?, format: MediaFormat?): Float {
        if (image != null) {
            return try {
                val crop = image.cropRect
                val y = image.planes[0]
                SharpnessScorer.scoreYPlane(
                    yBuffer = y.buffer,
                    cropLeft = crop.left,
                    cropTop = crop.top,
                    cropWidth = crop.width(),
                    cropHeight = crop.height(),
                    rowStride = y.rowStride,
                    pixelStride = y.pixelStride,
                    targetWidth = SharpnessScorer.TARGET_WIDTH,
                )
            } catch (_: Throwable) {
                Float.NaN
            }
        }
        if (buffer != null && format != null) {
            return runCatching { scoreBuffer(buffer, format) }.getOrDefault(Float.NaN)
        }
        return Float.NaN
    }

    /** Fallback para codecs que só entregam buffer (YUV420 plano ou semiplano). */
    private fun scoreBuffer(buffer: ByteBuffer, format: MediaFormat): Float {
        val colorFormat = runCatching { format.getInteger(MediaFormat.KEY_COLOR_FORMAT) }.getOrDefault(-1)
        val semiPlanar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar ||
            colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar
        val planar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar ||
            colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar
        if (!semiPlanar && !planar) return Float.NaN
        val width = runCatching { format.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
        val height = runCatching { format.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
        if (width <= 0 || height <= 0) return Float.NaN
        val rowStride = runCatching { format.getInteger(MediaFormat.KEY_STRIDE) }.getOrDefault(0).takeIf { it >= width } ?: width
        val step = (width + SharpnessScorer.TARGET_WIDTH - 1) / SharpnessScorer.TARGET_WIDTH
        val s = step.coerceAtLeast(1)
        val outW = width / s
        val outH = height / s
        if (outW < 3 || outH < 3) return Float.NaN
        val out = FloatArray(outW * outH)
        val limit = buffer.limit()
        val dup = buffer.duplicate()
        for (y in 0 until outH) {
            for (x in 0 until outW) {
                val idx = (y * s) * rowStride + (x * s)
                out[y * outW + x] = if (idx in 0 until limit) (dup.get(idx).toInt() and 0xFF).toFloat() else 0f
            }
        }
        return SharpnessScorer.varianceOfLaplacian(SharpnessScorer.LumaImage(outW, outH, out))
    }

    private fun decodeSmall(
        image: Image?,
        buffer: ByteBuffer?,
        format: MediaFormat?,
        rotationDegrees: Int,
        maxSide: Int,
    ): Bitmap? {
        return try {
            if (image != null) {
                YuvConverter.toBitmap(image, rotationDegrees, maxSide)
            } else if (buffer != null && format != null) {
                YuvConverter.toBitmapFromBuffer(buffer, format, rotationDegrees, maxSide)
            } else {
                null
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val TAG = "FrameExtractor"
        private const val PROGRESS_INTERVAL_MS = 150L
        private const val CANDIDATE_JPEG_QUALITY = 85
        private const val FINE_JPEG_QUALITY = 82

        /** Nenhum quadro pôde ser analisado (codec sem saída YUV ou vídeo vazio). */
        const val MSG_NO_FRAMES = "Não foi possível extrair quadros deste vídeo."
    }
}

/**
 * Decodificação do quadro EXATO para exportação de foto em resolução cheia:
 * `seekTo(alvo, SEEK_TO_PREVIOUS_SYNC)` e decodifica até `presentationTimeUs >= alvo`
 * (respeitando o tempo real de cada quadro, inclusive VFR). Aplica a rotação do vídeo.
 */
object FrameDecoder {

    private const val TAG = "FrameDecoder"

    /**
     * Devolve o quadro com timestamp >= [targetUs] (o primeiro a partir do alvo), já
     * rotacionado. Se o alvo estiver depois do último quadro, usa o último quadro do vídeo.
     * [maxSide] null = resolução cheia. Pode lançar [OutOfMemoryError] (tratado pelo chamador).
     */
    fun decodeFrame(file: File, targetUs: Long, rotationDegrees: Int, maxSide: Int?): Bitmap? {
        var attempt = targetUs.coerceAtLeast(0L)
        var lastTs = -1L
        repeat(2) { round ->
            val (bmp, seenLast) = decodeOnce(file, attempt, rotationDegrees, maxSide)
            if (bmp != null) return bmp
            if (round == 0 && seenLast >= 0L && seenLast < attempt) {
                lastTs = seenLast
                attempt = lastTs
            } else {
                return null
            }
        }
        return null
    }

    private fun decodeOnce(file: File, targetUs: Long, rotationDegrees: Int, maxSide: Int?): Pair<Bitmap?, Long> {
        val reader = VideoFrameReader(file)
        if (reader.open() != null) return null to -1L
        try {
            reader.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var result: Bitmap? = null
            var lastTs = -1L
            while (result == null) {
                val more = reader.step { ts, image, buffer, format ->
                    lastTs = ts
                    if (ts >= targetUs) {
                        result = if (image != null) {
                            YuvConverter.toBitmap(image, rotationDegrees, maxSide)
                        } else if (buffer != null && format != null) {
                            YuvConverter.toBitmapFromBuffer(buffer, format, rotationDegrees, maxSide)
                        } else {
                            null
                        }
                    }
                }
                if (result != null || !more) break
            }
            return result to lastTs
        } catch (e: OutOfMemoryError) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao decodificar quadro: ${t.message}")
            return null to -1L
        } finally {
            reader.close()
        }
    }
}
