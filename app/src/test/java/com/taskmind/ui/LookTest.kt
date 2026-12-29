package com.taskmind.ui

import androidx.compose.ui.graphics.Color
import com.taskmind.ui.theme.RjText
import com.taskmind.ui.theme.RjTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Whatever colour and text size the person picks, the app stays readable. */
class LookTest {

    private fun light(c: Color): Double {
        fun part(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * part(c.red) + 0.7152 * part(c.green) + 0.0722 * part(c.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val x = light(a)
        val y = light(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    @Test
    fun `every theme is readable in light and dark`() {
        for (theme in RjTheme.entries) for (c in listOf(theme.light, theme.dark)) {
            val pairs = listOf(
                c.text to c.bg, c.text to c.surface, c.muted to c.bg, c.muted to c.surface,
                c.accentInk to c.accent, c.accent to c.surface,
                c.ok to c.surface, c.warn to c.surface, c.bad to c.surface,
            )
            for ((ink, ground) in pairs) assertTrue("$theme ${contrast(ink, ground)}", contrast(ink, ground) >= 4.5)
        }
    }

    @Test
    fun `text sizes go up in order and never below 13`() {
        val bodies = RjText.entries.map { it.body }
        assertEquals(bodies.sorted(), bodies)
        assertTrue(RjText.entries.all { it.small >= 13f && it.small < it.body })
    }
}
