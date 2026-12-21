package com.francoestaile.fotosfaceis.camera

import kotlin.math.roundToInt

/** Lógica pura de exposição em índices reais do range do Android. */
object ExposureLogic {
    fun snapIndex(value: Float, min: Int, max: Int): Int =
        value.roundToInt().coerceIn(min, max)

    fun move(current: Int, delta: Int, min: Int, max: Int): Int =
        (current + delta).coerceIn(min, max)

    fun evText(index: Int, stepNumerator: Int, stepDenominator: Int): String {
        if (stepDenominator <= 0) return "0,0 EV"
        val ev = index * stepNumerator.toFloat() / stepDenominator.toFloat()
        val sign = if (ev > 0f) "+" else ""
        return "%s%.1f EV".format(sign, ev)
    }

    fun reappliedIndex(index: Int, min: Int, max: Int): Int = index.coerceIn(min, max)
}
