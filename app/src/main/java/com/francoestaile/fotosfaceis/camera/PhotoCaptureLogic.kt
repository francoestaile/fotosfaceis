package com.francoestaile.fotosfaceis.camera

import kotlin.math.max
import kotlin.math.min

data class PhotoCrop(val left: Int, val top: Int, val width: Int, val height: Int)

object PhotoCaptureLogic {
    fun cropForAspect(sourceWidth: Int, sourceHeight: Int, aspectWidth: Int, aspectHeight: Int): PhotoCrop {
        if (sourceWidth <= 0 || sourceHeight <= 0 || aspectWidth <= 0 || aspectHeight <= 0) {
            return PhotoCrop(0, 0, max(sourceWidth, 0), max(sourceHeight, 0))
        }
        val target = aspectWidth.toFloat() / aspectHeight.toFloat()
        val source = sourceWidth.toFloat() / sourceHeight.toFloat()
        return if (source > target) {
            val w = (sourceHeight * target).toInt().coerceAtMost(sourceWidth)
            val l = (sourceWidth - w) / 2
            PhotoCrop(l, 0, w, sourceHeight)
        } else {
            val h = (sourceWidth / target).toInt().coerceAtMost(sourceHeight)
            val t = (sourceHeight - h) / 2
            PhotoCrop(0, t, sourceWidth, h)
        }
    }

    fun normalizedRotation(degrees: Int): Int = ((degrees % 360) + 360) % 360

    fun mirrorMatrixFor(lensFacingFront: Boolean, mirrorSelfie: Boolean): Boolean = lensFacingFront && mirrorSelfie

    fun photoFileName(timestampMs: Long): String {
        val date = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date(timestampMs))
        return "FOTO_${date}.jpg"
    }

    fun queueCanAccept(pending: Int, maxPending: Int = 3): Boolean = pending < maxPending
}
