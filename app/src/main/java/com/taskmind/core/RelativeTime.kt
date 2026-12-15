package com.taskmind.core

/**
 * "2 min", "3 h", "yesterday", "4 days" (v1.39): how long ago something was
 * said, short enough for the line above a card.
 */
object RelativeTime {

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    fun ago(at: Long, now: Long): String {
        val d = (now - at).coerceAtLeast(0)
        return when {
            d < MINUTE -> "now"
            d < HOUR -> "${d / MINUTE} min"
            d < DAY -> "${d / HOUR} h"
            d < 2 * DAY -> "yesterday"
            d < 30 * DAY -> "${d / DAY} days"
            else -> "${d / (30 * DAY)} mo"
        }
    }
}
