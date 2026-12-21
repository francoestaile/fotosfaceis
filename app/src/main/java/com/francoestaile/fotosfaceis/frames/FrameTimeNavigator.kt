package com.francoestaile.fotosfaceis.frames

import kotlin.math.abs

/**
 * Navegação pelo ajuste fino usando SEMPRE os timestamps reais dos quadros
 * (presentationTimeUs) — nunca índice/fps. Funciona com VFR.
 */
object FrameTimeNavigator {

    const val HALF_WINDOW_US = 500_000L

    /**
     * Quadros reais dentro de [centerUs - radiusUs, centerUs + radiusUs], em ordem cronológica.
     * [frameTimesUs] deve estar ordenado; entradas inválidas são ignoradas.
     */
    fun window(
        frameTimesUs: LongArray,
        centerUs: Long,
        radiusUs: Long = HALF_WINDOW_US,
    ): List<Long> {
        val r = radiusUs.coerceAtLeast(0L)
        val lo = centerUs - r
        val hi = centerUs + r
        val out = ArrayList<Long>()
        for (ts in frameTimesUs) {
            if (ts in lo..hi) out.add(ts)
        }
        return out
    }

    /** Timestamp real mais próximo de [targetUs] (empate → o mais cedo). */
    fun nearest(frameTimesUs: LongArray, targetUs: Long): Long? {
        if (frameTimesUs.isEmpty()) return null
        var best = frameTimesUs[0]
        var bestDist = abs(best - targetUs)
        for (ts in frameTimesUs) {
            val d = abs(ts - targetUs)
            if (d < bestDist || (d == bestDist && ts < best)) {
                best = ts
                bestDist = d
            }
        }
        return best
    }

    /** Índice (em [windowFrames]) do quadro real mais próximo de [targetUs], ou -1 se vazio. */
    fun nearestIndex(windowFrames: List<Long>, targetUs: Long): Int {
        if (windowFrames.isEmpty()) return -1
        var bestIdx = 0
        var bestDist = abs(windowFrames[0] - targetUs)
        for (i in 1 until windowFrames.size) {
            val d = abs(windowFrames[i] - targetUs)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    /** Passo de 1 quadro para a direita (+1) ou esquerda (-1), limitado às pontas. */
    fun step(windowFrames: List<Long>, currentIndex: Int, direction: Int): Int {
        if (windowFrames.isEmpty()) return -1
        val dir = direction.coerceIn(-1, 1)
        return (currentIndex.coerceIn(0, windowFrames.lastIndex) + dir).coerceIn(0, windowFrames.lastIndex)
    }

    /** Indexa a lista completa de timestamps reais → posição do quadro exato (ou mais próximo). */
    fun indexOfTimestamp(frameTimesUs: LongArray, timestampUs: Long): Int {
        var bestIdx = -1
        var bestDist = Long.MAX_VALUE
        for (i in frameTimesUs.indices) {
            val d = abs(frameTimesUs[i] - timestampUs)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }
}
