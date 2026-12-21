package com.francoestaile.fotosfaceis.video

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Conversão YUV420 (planos Y/U/V com rowStride/pixelStride/crop) → ARGB_8888 aplicando
 * a rotação do vídeo e, opcionalmente, redução para [maxSide] no lado maior.
 *
 * Tudo em Kotlin puro sobre os [ByteBuffer] dos planos (funciona para Image do MediaCodec
 * e para buffers planos/semi-planos com os strides informados). Nunca lança: devolve null.
 */
object YuvConverter {

    /**
     * Converte a imagem atual do codec (formato YUV420Flexible) em bitmap já na orientação
     * de exibição. [maxSide] null = resolução cheia.
     */
    fun toBitmap(image: Image, rotationDegrees: Int, maxSide: Int?): Bitmap? {
        return try {
            val crop = image.cropRect
            val planes = image.planes
            if (planes.size < 3) return null
            val y = planes[0]
            val u = planes[1]
            val v = planes[2]
            convert(
                yBuf = y.buffer,
                yRowStride = y.rowStride,
                yPixelStride = y.pixelStride,
                uBuf = u.buffer,
                uRowStride = u.rowStride,
                uPixelStride = u.pixelStride,
                vBuf = v.buffer,
                vRowStride = v.rowStride,
                vPixelStride = v.pixelStride,
                cropLeft = crop.left,
                cropTop = crop.top,
                cropWidth = crop.width(),
                cropHeight = crop.height(),
                chromaShift = 1,
                rotationDegrees = rotationDegrees,
                maxSide = maxSide,
            )
        } catch (e: OutOfMemoryError) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Converte um buffer plano/semi-plano (fallback quando o codec não devolve Image)
     * segundo o [format] de saída do codec.
     */
    fun toBitmapFromBuffer(
        buffer: ByteBuffer,
        format: MediaFormat?,
        rotationDegrees: Int,
        maxSide: Int?,
    ): Bitmap? {
        return try {
            if (format == null) return null
            val cropLeft = format.intOr(MediaFormat.KEY_CROP_LEFT, 0)
            val cropRight = format.intOr(MediaFormat.KEY_CROP_RIGHT, -1)
            val cropTop = format.intOr(MediaFormat.KEY_CROP_TOP, 0)
            val cropBottom = format.intOr(MediaFormat.KEY_CROP_BOTTOM, -1)
            val width = format.intOr(MediaFormat.KEY_WIDTH, 0)
            val height = format.intOr(MediaFormat.KEY_HEIGHT, 0)
            val cropW = if (cropRight > cropLeft) cropRight - cropLeft + 1 else width - cropLeft
            val cropH = if (cropBottom > cropTop) cropBottom - cropTop + 1 else height - cropTop
            if (cropW <= 0 || cropH <= 0) return null
            val rowStride = format.intOr(MediaFormat.KEY_STRIDE, 0).takeIf { it >= cropW + cropLeft } ?: width
            val sliceHeight = format.intOr("slice-height", 0).takeIf { it >= cropH + cropTop } ?: height
            val colorFormat = format.intOr(MediaFormat.KEY_COLOR_FORMAT, -1)
            val semiPlanar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar ||
                colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar
            if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar || colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar) {
                val ySize = rowStride * sliceHeight
                val uvStride = rowStride / 2
                val uvHeight = sliceHeight / 2
                val uStart = ySize
                val vStart = ySize + uvStride * uvHeight
                if (buffer.limit() < vStart + uvStride * uvHeight) return null
                convertAbsolute(
                    buffer = buffer,
                    yOffset = 0, yRowStride = rowStride, yPixelStride = 1,
                    uOffset = uStart, uRowStride = uvStride, uPixelStride = 1,
                    vOffset = vStart, vRowStride = uvStride, vPixelStride = 1,
                    cropLeft = cropLeft, cropTop = cropTop, cropWidth = cropW, cropHeight = cropH,
                    rotationDegrees = rotationDegrees, maxSide = maxSide,
                )
            } else if (semiPlanar) {
                val ySize = rowStride * sliceHeight
                val uvStart = ySize
                val uvHeight = sliceHeight / 2
                if (buffer.limit() < uvStart + rowStride * uvHeight) return null
                convertAbsolute(
                    buffer = buffer,
                    yOffset = 0, yRowStride = rowStride, yPixelStride = 1,
                    uOffset = uvStart, uRowStride = rowStride, uPixelStride = 2,
                    vOffset = uvStart + 1, vRowStride = rowStride, vPixelStride = 2,
                    cropLeft = cropLeft, cropTop = cropTop, cropWidth = cropW, cropHeight = cropH,
                    rotationDegrees = rotationDegrees, maxSide = maxSide,
                )
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun convert(
        yBuf: ByteBuffer,
        yRowStride: Int,
        yPixelStride: Int,
        uBuf: ByteBuffer,
        uRowStride: Int,
        uPixelStride: Int,
        vBuf: ByteBuffer,
        vRowStride: Int,
        vPixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        chromaShift: Int = 1,
        rotationDegrees: Int = 0,
        maxSide: Int? = null,
    ): Bitmap? {
        val planes = arrayOf(
            ArrayPlane(yBuf, 0, yRowStride, yPixelStride),
            ArrayPlane(uBuf, 0, uRowStride, uPixelStride),
            ArrayPlane(vBuf, 0, vRowStride, vPixelStride),
        )
        return convertWithPlanes(
            planes = planes,
            cropLeft = cropLeft.coerceAtLeast(0),
            cropTop = cropTop.coerceAtLeast(0),
            cropWidth = cropWidth,
            cropHeight = cropHeight,
            chromaShift = chromaShift,
            rotationDegrees = rotationDegrees,
            maxSide = maxSide,
        )
    }

    private fun convertAbsolute(
        buffer: ByteBuffer,
        yOffset: Int,
        yRowStride: Int,
        yPixelStride: Int,
        uOffset: Int,
        uRowStride: Int,
        uPixelStride: Int,
        vOffset: Int,
        vRowStride: Int,
        vPixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
        maxSide: Int?,
    ): Bitmap? {
        val planes = arrayOf(
            ArrayPlane(buffer, yOffset, yRowStride, yPixelStride),
            ArrayPlane(buffer, uOffset, uRowStride, uPixelStride),
            ArrayPlane(buffer, vOffset, vRowStride, vPixelStride),
        )
        return convertWithPlanes(
            planes = planes,
            cropLeft = cropLeft.coerceAtLeast(0),
            cropTop = cropTop.coerceAtLeast(0),
            cropWidth = cropWidth,
            cropHeight = cropHeight,
            chromaShift = 1,
            rotationDegrees = rotationDegrees,
            maxSide = maxSide,
        )
    }

    /** Plano de leitura por índice absoluto: índice = offset + y*rowStride + x*pixelStride. */
    private class ArrayPlane(
        val buffer: ByteBuffer,
        val offset: Int,
        val rowStride: Int,
        val pixelStride: Int,
    ) {
        val limit: Int = buffer.limit()

        fun byteAt(y: Int, x: Int): Int {
            val idx = offset + y * rowStride + x * pixelStride
            if (idx < 0 || idx >= limit) return 0
            return buffer.get(idx).toInt() and 0xFF
        }
    }

    private fun convertWithPlanes(
        planes: Array<ArrayPlane>,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        chromaShift: Int,
        rotationDegrees: Int,
        maxSide: Int?,
    ): Bitmap? {
        if (cropWidth <= 0 || cropHeight <= 0) return null
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        if (yPlane.rowStride <= 0 || yPlane.pixelStride <= 0) return null

        val rot = ((rotationDegrees % 360) + 360) % 360
        val rotNorm = when (rot) { 90, 180, 270 -> rot; else -> 0 }

        val longest = max(cropWidth, cropHeight)
        val scale = if (maxSide != null && maxSide > 0 && longest > maxSide) maxSide.toFloat() / longest else 1f
        val outW = (cropWidth * scale).roundToInt().coerceAtLeast(1)
        val outH = (cropHeight * scale).roundToInt().coerceAtLeast(1)
        val swap = rotNorm == 90 || rotNorm == 270
        val dstW = if (swap) outH else outW
        val dstH = if (swap) outW else outH

        val pixels = IntArray(dstW * dstH)
        val shift = chromaShift.coerceAtLeast(0)
        val yOff = yPlane.offset
        for (dy in 0 until dstH) {
            val rowBase = dy * dstW
            for (dx in 0 until dstW) {
                // Destino → coordenadas no quadro já escalado, sem rotação.
                val ax: Int
                val ay: Int
                when (rotNorm) {
                    90 -> { ax = dy; ay = outH - 1 - dx }
                    180 -> { ax = outW - 1 - dx; ay = outH - 1 - dy }
                    270 -> { ax = outW - 1 - dy; ay = dx }
                    else -> { ax = dx; ay = dy }
                }
                // Escalado → crop de origem.
                val sx = if (outW == cropWidth) ax else ((ax.toLong() * cropWidth) / outW).toInt().coerceIn(0, cropWidth - 1)
                val sy = if (outH == cropHeight) ay else ((ay.toLong() * cropHeight) / outH).toInt().coerceIn(0, cropHeight - 1)

                val yAbs = cropTop + sy
                val xAbs = cropLeft + sx
                var yIdx = yOff + yAbs * yPlane.rowStride + xAbs * yPlane.pixelStride
                val yVal = if (yIdx in 0 until yPlane.limit) yPlane.buffer.get(yIdx).toInt() and 0xFF else 0

                val cAbs = yAbs shr shift
                val cxAbs = xAbs shr shift
                var uIdx = uPlane.offset + cAbs * uPlane.rowStride + cxAbs * uPlane.pixelStride
                var vIdx = vPlane.offset + cAbs * vPlane.rowStride + cxAbs * vPlane.pixelStride
                val uVal = if (uIdx in 0 until uPlane.limit) uPlane.buffer.get(uIdx).toInt() and 0xFF else 128
                val vVal = if (vIdx in 0 until vPlane.limit) vPlane.buffer.get(vIdx).toInt() and 0xFF else 128

                pixels[rowBase + dx] = yuvToArgb(yVal, uVal, vVal)
            }
        }
        return try {
            Bitmap.createBitmap(pixels, dstW, dstH, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /** BT.709 limitado (faixa de vídeo) para conteúdo moderno; aritmética inteira. */
    fun yuvToArgb(y: Int, u: Int, v: Int): Int {
        val yScaled = 1192 * (y - 16)
        val du = u - 128
        val dv = v - 128
        val r = (yScaled + 1836 * dv + 512) shr 10
        val g = (yScaled - 218 * dv - 546 * du + 512) shr 10
        val b = (yScaled + 2162 * du + 512) shr 10
        val rr = r.coerceIn(0, 255)
        val gg = g.coerceIn(0, 255)
        val bb = b.coerceIn(0, 255)
        return (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
    }

    private fun MediaFormat.intOr(key: String, default: Int): Int =
        runCatching { if (containsKey(key)) getInteger(key) else default }.getOrDefault(default)
}
