package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ThresholdsTest {
    @Test
    fun `a slider value is kept to the two decimals Settings shows`() {
        assertEquals(0.75, Thresholds.round(0.7499998), 0.0)
        assertEquals(0.3, Thresholds.round(0.30000001), 0.0)
        assertEquals(0.81, Thresholds.round(0.806), 0.0)
    }

    @Test
    fun `out of range values are clamped`() {
        assertEquals(1.0, Thresholds.round(1.2), 0.0)
        assertEquals(0.0, Thresholds.round(-0.1), 0.0)
    }
}
