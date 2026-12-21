package com.francoestaile.fotosfaceis.video

import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

/** Resultado da sondagem de um arquivo de vídeo (validação de importação). */
data class VideoProbeResult(
    val mime: String?,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val isHdr: Boolean,
    val hasVideoTrack: Boolean,
    val decodable: Boolean,
)

/**
 * Sonda um arquivo de vídeo sem decodificar: faixa de vídeo, codec, duração, HDR e se
 * existe decodificador no aparelho ([MediaCodecList]). Nunca lança.
 */
object VideoProbe {

    fun probe(file: File): VideoProbeResult? {
        if (!file.isFile) return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    track = i
                    format = f
                    break
                }
            }
            if (track < 0 || format == null) {
                VideoProbeResult(null, 0, 0, 0L, false, hasVideoTrack = false, decodable = false)
            } else {
                val mime = format.getString(MediaFormat.KEY_MIME)
                val width = format.intOr(MediaFormat.KEY_WIDTH, 0)
                val height = format.intOr(MediaFormat.KEY_HEIGHT, 0)
                val durationUs = format.longOr(MediaFormat.KEY_DURATION, 0L)
                val durationMs = if (durationUs > 0L) durationUs / 1000L else 0L
                val isHdr = isHdrFormat(format)
                VideoProbeResult(
                    mime = mime,
                    width = width,
                    height = height,
                    durationMs = durationMs,
                    isHdr = isHdr,
                    hasVideoTrack = true,
                    decodable = canDecode(format, mime, width, height),
                )
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    /** Heurística de HDR/10 bits: transferência PQ/HLG ou primárias BT.2020. */
    fun isHdrFormat(format: MediaFormat): Boolean {
        val transfer = format.intOrNull(MediaFormat.KEY_COLOR_TRANSFER)
        val standard = format.intOrNull(MediaFormat.KEY_COLOR_STANDARD)
        if (transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG) return true
        if (standard == MediaFormat.COLOR_STANDARD_BT2020 && transfer != null &&
            transfer != MediaFormat.COLOR_TRANSFER_SDR_VIDEO && transfer != MediaFormat.COLOR_TRANSFER_LINEAR
        ) return true
        return runCatching { format.containsKey(MediaFormat.KEY_HDR_STATIC_INFO) }.getOrDefault(false) &&
            transfer != MediaFormat.COLOR_TRANSFER_SDR_VIDEO
    }

    /** Verifica se o aparelho tem decodificador para o codec (H.264, HEVC, VP9, AV1...). */
    fun canDecode(format: MediaFormat, mime: String?, width: Int, height: Int): Boolean {
        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS) }.getOrNull() ?: return false
        if (runCatching { list.findDecoderForFormat(format) }.getOrNull() != null) return true
        if (mime.isNullOrBlank() || width <= 0 || height <= 0) return false
        val generic = runCatching { MediaFormat.createVideoFormat(mime, width, height) }.getOrNull() ?: return false
        return runCatching { list.findDecoderForFormat(generic) }.getOrNull() != null
    }

    private fun MediaFormat.intOr(key: String, default: Int): Int =
        runCatching { if (containsKey(key)) getInteger(key) else default }.getOrDefault(default)

    private fun MediaFormat.intOrNull(key: String): Int? =
        runCatching { if (containsKey(key)) getInteger(key) else null }.getOrNull()

    private fun MediaFormat.longOr(key: String, default: Long): Long =
        runCatching {
            if (!containsKey(key)) default
            else try { getLong(key) } catch (_: Throwable) { getInteger(key).toLong() }
        }.getOrDefault(default)
}
