package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeDecisionTest {

    // A typical phone: 411dp wide at density 2.625 (1080px).
    private val d = 2.625f
    private val w = 1080f

    @Test
    fun triggerIsAShareOfTheWidthWithinBounds() {
        // 30% of 1080 = 324px = 123dp -> capped at 120dp.
        assertEquals(120f * d, SwipeDecision.trigger(w, d), 0.01f)
        // A narrow row: 30% of 300px = 90px < 56dp -> floored at 56dp.
        assertEquals(56f * d, SwipeDecision.trigger(300f, d), 0.01f)
        // In between it is the share.
        assertEquals(0.3f * 300f, SwipeDecision.trigger(300f, 1f), 0.01f)
    }

    @Test
    fun farEnoughEitherWayActs() {
        val t = SwipeDecision.trigger(w, d)
        assertEquals(SwipeDecision.Side.RIGHT, SwipeDecision.onRelease(t, 0f, w, d))
        assertEquals(SwipeDecision.Side.LEFT, SwipeDecision.onRelease(-t, 0f, w, d))
        assertEquals(SwipeDecision.Side.RIGHT, SwipeDecision.onRelease(w, 0f, w, d))
    }

    @Test
    fun shortOfTheTriggerAndSlowDoesNothing() {
        val t = SwipeDecision.trigger(w, d)
        assertNull(SwipeDecision.onRelease(t - 1f, 0f, w, d))
        assertNull(SwipeDecision.onRelease(-(t - 1f), 0f, w, d))
        assertNull(SwipeDecision.onRelease(0f, 0f, w, d))
    }

    @Test
    fun aQuickFlickActsShortOfTheTrigger() {
        val fast = 1000f * d
        assertEquals(SwipeDecision.Side.RIGHT, SwipeDecision.onRelease(40f * d, fast, w, d))
        assertEquals(SwipeDecision.Side.LEFT, SwipeDecision.onRelease(-40f * d, -fast, w, d))
    }

    @Test
    fun aFlickNeedsSomeDistanceAndTheSameDirection() {
        val fast = 1000f * d
        // Barely moved: a tap that slipped, not a swipe.
        assertNull(SwipeDecision.onRelease(10f * d, fast, w, d))
        // Moved right but flung back left: changed their mind.
        assertNull(SwipeDecision.onRelease(40f * d, -fast, w, d))
    }

    @Test
    fun armedMatchesTheTrigger() {
        val t = SwipeDecision.trigger(w, d)
        assertFalse(SwipeDecision.armed(0f, w, d))
        assertFalse(SwipeDecision.armed(t - 1f, w, d))
        assertTrue(SwipeDecision.armed(t, w, d))
        assertTrue(SwipeDecision.armed(-t, w, d))
    }
}
