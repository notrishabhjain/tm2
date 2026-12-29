package com.taskmind.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The RJ design system's colours: the same values as the web app's
 * `styles/tokens.css` and as PM Workspace, so all three read as one family.
 *
 * One accent at a time, the one the person chose ([RjTheme]). Every other
 * colour is either a state (ok, warn, bad) or a category ([RjHue]). Screens take these through MaterialTheme or [LocalRj];
 * no screen names a raw colour.
 */
class RjColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accentInk: Color,
    val accentSoft: Color,
    val line: Color,
    val field: Color,
    val ok: Color,
    val okSoft: Color,
    val warn: Color,
    val warnSoft: Color,
    val bad: Color,
    val badSoft: Color,
    val badInk: Color,
)

/**
 * A hue names one thing - here, a person - and follows it everywhere. The
 * order is the web app's, so somebody is the same colour in both.
 */
enum class RjHue(val text: Color, val textDark: Color, val soft: Color, val softDark: Color) {
    VERMILION(Color(0xFFA63A24), Color(0xFFFFB59B), Color(0xFFFBE7E0), Color(0xFF4A2218)),
    BLUE(Color(0xFF2F4F8A), Color(0xFFA9C4F5), Color(0xFFE4EAF6), Color(0xFF233556)),
    BRONZE(Color(0xFF7A4E08), Color(0xFFF1C57E), Color(0xFFF7EAD2), Color(0xFF46340F)),
    INDIGO(Color(0xFF4F40B5), Color(0xFFC3BAFF), Color(0xFFEAE7FB), Color(0xFF322A66)),
    GREEN(Color(0xFF23693A), Color(0xFF97DDA9), Color(0xFFE1F1E5), Color(0xFF1D4229)),
    ROSE(Color(0xFFA8316F), Color(0xFFFFA9D0), Color(0xFFFBE4EF), Color(0xFF4B1C35)),
}

/** The palette in use. Follows the app's own light/dark choice, not only the phone's. */
val LocalRj = staticCompositionLocalOf { RjTheme.PLUM.light }
