package com.taskmind.core

import kotlin.math.roundToLong

/**
 * Confidence thresholds as the person sets them (v1.43).
 *
 * Kept to two decimals, so what Settings shows ("0.75") is exactly what the
 * app compares against, not 0.7499998 from a slider.
 */
object Thresholds {
    fun round(value: Double): Double = (value.coerceIn(0.0, 1.0) * 100).roundToLong() / 100.0
}
