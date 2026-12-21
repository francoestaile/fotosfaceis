package com.francoestaile.fotosfaceis.frames

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer

/**
 * Leitor sequencial de quadros de vídeo: MediaExtractor + MediaCodec (saída
 * YUV420 flexível; plano Y lido via `getOutputImage()` respeitando crop/stride).
 *
 * Uso: [open] → (opcional [seekTo]) → [step] em laço até devolver false → [close].
 * Todo recurso nativo é liberado em [close] (sempre em `finally` de quem usa).
 */
internal class VideoFrameReader(private val file: File) : Closeable {

    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private var released = false
    private var inputDone = false
    private var outputDone = false
    private var lastSampleTimeUs = -1L

    var trackFormat: MediaFormat? = null
        private set
    var mime: String? = null
        private set
    var width: Int = 0
        private set
    var height: Int = 0
        private set

    /** [step] decodifica quadros do vídeo em ordem de apresentação. */
    /**
     * Abre extrator e codec. Devolve null em sucesso ou uma mensagem amigável de erro.
     * Nunca lança.
     */
    fun open(): String? {
        if (released) return "Leitor já foi liberado."
        if (!file.isFile) return MSG_INVALID
        try {
            extractor.setDataSource(file.absolutePath)
        } catch (_: Throwable) {
            return MSG_INVALID
        }
        var found = -1
        var fmt: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = runCatching { extractor.getTrackFormat(i) }.getOrNull() ?: continue
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                found = i
                fmt = f
                break
            }
        }
        if (found < 0 || fmt == null) return MSG_INVALID
        trackFormat = fmt
        mime = fmt.getString(MediaFormat.KEY_MIME)
        width = runCatching { fmt.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
        height = runCatching { fmt.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
        extractor.selectTrack(found)

        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS) }.getOrNull() ?: return MSG_UNSUPPORTED
        val decoderName = runCatching { list.findDecoderForFormat(fmt) }.getOrNull() ?: return MSG_UNSUPPORTED
        val c = runCatching { MediaCodec.createByCodecName(decoderName) }.getOrNull() ?: return MSG_UNSUPPORTED

        var configured = false
        val variants = ArrayList<MediaFormat>(2)
        variants.add(fmt)
        runCatching {
            val flex = MediaFormat.createVideoFormat(mime ?: "", width.coerceAtLeast(1), height.coerceAtLeast(1))
            flex.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            variants.add(flex)
        }
        for (v in variants) {
            if (runCatching { c.configure(v, null, null, 0); true }.getOrDefault(false)) {
                configured = true
                break
            }
        }
        if (!configured || !runCatching { c.start(); true }.getOrDefault(false)) {
            runCatching { c.release() }
            return MSG_UNSUPPORTED
        }
        codec = c
        return null
    }

    /** Reposiciona a leitura; [mode] usa as constantes `MediaExtractor.SEEK_TO_*`. */
    fun seekTo(us: Long, mode: Int) {
        if (released) return
        runCatching { extractor.seekTo(us.coerceAtLeast(0L), mode) }
        runCatching { codec?.flush() }
        inputDone = false
        outputDone = false
        lastSampleTimeUs = -1L
    }

    /**
     * Avança até decodificar o próximo quadro e chama [onFrame] com o timestamp real
     * (presentationTimeUs), a [Image] (YUV flexível) e/ou o buffer de saída.
     * Devolve true se um quadro foi entregue; false no fim do stream/erro.
     */
    fun step(onFrame: (timestampUs: Long, image: Image?, buffer: ByteBuffer?, outFormat: MediaFormat?) -> Unit): Boolean {
        val c = codec ?: return false
        if (released || outputDone) return false
        val info = MediaCodec.BufferInfo()
        var idle = 0
        try {
            while (idle < 400) {
                if (!inputDone) {
                    val inIdx = c.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val buf = c.getInputBuffer(inIdx)
                        val remaining = if (buf == null) -1 else runCatching { extractor.readSampleData(buf, 0) }.getOrDefault(-1)
                        if (buf == null || remaining < 0) {
                            c.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            var ts = extractor.sampleTime
                            if (ts < 0L) ts = lastSampleTimeUs + 1L
                            if (ts <= lastSampleTimeUs) ts = lastSampleTimeUs + 1L
                            lastSampleTimeUs = ts
                            c.queueInputBuffer(inIdx, 0, remaining, ts, extractor.sampleFlags)
                            runCatching { extractor.advance() }
                        }
                        idle = 0
                    }
                }
                val outIdx = c.dequeueOutputBuffer(info, TIMEOUT_US)
                if (outIdx >= 0) {
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val config = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val ts = info.presentationTimeUs
                    if (!config && info.size > 0 && ts >= 0L) {
                        val image = runCatching { c.getOutputImage(outIdx) }.getOrNull()
                        val buffer = if (image == null) runCatching { c.getOutputBuffer(outIdx) }.getOrNull() else null
                        val outFormat = if (buffer != null) runCatching { c.outputFormat }.getOrNull() else null
                        try {
                            onFrame(ts, image, buffer, outFormat)
                        } finally {
                            runCatching { image?.close() }
                        }
                    }
                    runCatching { c.releaseOutputBuffer(outIdx, false) }
                    if (eos) {
                        outputDone = true
                        return false
                    }
                    return true
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    idle = 0
                } else {
                    idle++
                }
            }
        } catch (_: Throwable) {
            return false
        }
        return false
    }

    override fun close() {
        if (released) return
        released = true
        val c = codec
        codec = null
        if (c != null) {
            runCatching { c.stop() }
            runCatching { c.release() }
        }
        runCatching { extractor.release() }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L

        /** Mensagem exigida para formatos que o aparelho não decodifica. */
        const val MSG_UNSUPPORTED = "Este vídeo usa um formato que o seu aparelho não consegue processar"
        const val MSG_INVALID = "Este arquivo não parece ser um vídeo válido."

        /** Garante que o buffer reutilizado tem o tamanho pedido. */
        fun supportsFormat(format: MediaFormat): Boolean {
            val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS) }.getOrNull() ?: return false
            return runCatching { list.findDecoderForFormat(format) }.getOrNull() != null
        }
    }
}
