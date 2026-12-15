package com.taskmind.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * When a swiped task row acts (v1.42).
 *
 * Kept apart from the composable so the rule can be tested without a phone:
 * the gesture layer only measures, and this decides.
 *
 * A row acts when it is let go far enough out ([trigger]), or flung hard
 * enough in one direction ([FLING_DP_PER_SECOND]) after moving at least a
 * little ([MIN_FLING_DP]), so a quick flick works as well as a slow drag
 * while a nudge, or a scroll that wobbles sideways, does nothing.
 */
object SwipeDecision {

    enum class Side { RIGHT, LEFT }

    /** How far a row must be dragged, as a share of its width... */
    const val TRIGGER_FRACTION = 0.3f

    /** ...but never more than this, so a wide tablet row is not a marathon. */
    const val MAX_TRIGGER_DP = 120f

    /** And never less than this, so a narrow row is not a hair trigger. */
    const val MIN_TRIGGER_DP = 56f

    /** A flick this fast acts even if the row was let go short of [trigger]. */
    const val FLING_DP_PER_SECOND = 800f

    /** ...provided the row moved at least this far in the same direction. */
    const val MIN_FLING_DP = 24f

    /** The distance, in pixels, a row of [widthPx] must travel to act. */
    fun trigger(widthPx: Float, density: Float): Float {
        val share = widthPx * TRIGGER_FRACTION
        return min(max(share, MIN_TRIGGER_DP * density), MAX_TRIGGER_DP * density)
    }

    /**
     * Which way the row acts on release, or null to spring back and do
     * nothing. [offsetPx] is how far the row is from rest (positive to the
     * right) and [velocityPx] how fast it was moving, in pixels per second.
     */
    fun onRelease(offsetPx: Float, velocityPx: Float, widthPx: Float, density: Float): Side? {
        val trigger = trigger(widthPx, density)
        val fling = FLING_DP_PER_SECOND * density
        val minFling = MIN_FLING_DP * density
        return when {
            offsetPx >= trigger -> Side.RIGHT
            offsetPx <= -trigger -> Side.LEFT
            offsetPx >= minFling && velocityPx >= fling -> Side.RIGHT
            offsetPx <= -minFling && velocityPx <= -fling -> Side.LEFT
            else -> null
        }
    }

    /** True once the row is far enough out to act if let go now. */
    fun armed(offsetPx: Float, widthPx: Float, density: Float): Boolean =
        offsetPx != 0f && abs(offsetPx) >= trigger(widthPx, density)
}
