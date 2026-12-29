package com.taskmind.ui.design

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.taskmind.ui.theme.ThemePrefs

/**
 * The measurements every screen shares.
 *
 * Before this, each screen picked its own padding - 12 here, 16 there, 10 in
 * the one written last - and the result read as clutter even where the content
 * was fine. Uneven spacing is what "cluttered" usually means: the eye cannot
 * find the grid, so nothing groups and everything competes.
 *
 * One scale, used everywhere, is most of the fix.
 */
object Space {
    /** The person chooses compact or roomy in Settings; a change redraws every screen. */
    private fun fit(compact: Int, roomy: Int): Dp = (if (ThemePrefs.roomy) roomy else compact).dp

    /** Between a label and the thing it labels. */
    val hair: Dp = 4.dp

    /** The hairline of ground between two rows of one group. */
    val seam: Dp = 1.dp

    /** Inside a row: icon to text, chip to chip. */
    val tight: Dp get() = fit(4, 4)

    /** Between lines of related text. */
    val snug: Dp get() = fit(6, 8)

    /** The default gap between siblings. */
    val step: Dp get() = fit(8, 12)

    /** Screen margins. */
    val edge: Dp get() = fit(12, 16)

    /** Inside a card. */
    val card: Dp get() = fit(14, 20)

    /** Between one group and the next. */
    val section: Dp get() = fit(16, 24)

    /** Above a section header that follows content. */
    val breath: Dp get() = fit(24, 32)

    /** Clears a floating action button at the end of a list. */
    val listBottom: Dp = 96.dp

    val screen get() = PaddingValues(horizontal = edge)
}

/**
 * Corner radii, by how much the surface should feel like it is floating.
 *
 * Material's default is a single radius everywhere, which flattens the
 * hierarchy: a full-width card and a small chip read as the same kind of
 * object. Varying it by size restores the difference.
 */
object Radius {
    /** Where two rows of one group meet. */
    val inner: Dp = 4.dp

    /** Small marks and menus. */
    val chip: Dp get() = if (ThemePrefs.roomy) 10.dp else 8.dp

    /** Text fields. */
    val field: Dp get() = if (ThemePrefs.roomy) 14.dp else 12.dp
    val row: Dp get() = if (ThemePrefs.roomy) 20.dp else 16.dp
    val card: Dp get() = if (ThemePrefs.roomy) 28.dp else 20.dp
    val sheet: Dp get() = if (ThemePrefs.roomy) 28.dp else 24.dp

    /** Fully round: pills, avatars, every button. */
    val pill: Dp = 100.dp
}

/**
 * Minimum touch target, per the accessibility guidelines and per anyone who
 * has tried to tick a checkbox on a moving train.
 */
object Touch {
    val min: Dp = 48.dp

    /** How tall a button looks. Android still keeps [min] of room to press around it. */
    val button: Dp get() = if (ThemePrefs.roomy) 48.dp else 40.dp

    /** A line of a list. */
    val row: Dp get() = if (ThemePrefs.roomy) 64.dp else 52.dp
}
