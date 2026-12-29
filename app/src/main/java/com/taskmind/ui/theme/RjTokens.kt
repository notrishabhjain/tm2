package com.taskmind.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The RJ design system's colours: the same values as the web app's
 * `styles/tokens.css` and as PM Workspace, so all three read as one family.
 *
 * One accent, plum. Every other colour is either a state (ok, warn, bad) or a
 * category ([RjHue]). Screens take these through MaterialTheme or [LocalRj];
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

val RjLight = RjColors(
    dark = false,
    bg = Color(0xFFF5F3F6),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFEAE6ED),
    text = Color(0xFF1E1A22),
    muted = Color(0xFF5E5866),
    accent = Color(0xFFA8316F),
    accentInk = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFFBE4EF),
    line = Color(0xFFDFDAE3),
    field = Color(0xFF857C90),
    ok = Color(0xFF1B6B43),
    okSoft = Color(0xFFDDF2E6),
    warn = Color(0xFF8A5200),
    warnSoft = Color(0xFFFCEBCF),
    bad = Color(0xFFB3261E),
    badSoft = Color(0xFFFBE3E0),
    badInk = Color(0xFFFFFFFF),
)

val RjDark = RjColors(
    dark = true,
    bg = Color(0xFF241B2B),
    surface = Color(0xFF33283C),
    surface2 = Color(0xFF43364E),
    text = Color(0xFFF4F0F6),
    muted = Color(0xFFC9C0D1),
    accent = Color(0xFFFFA9D0),
    accentInk = Color(0xFF2A1326),
    accentSoft = Color(0xFF4B1C35),
    line = Color(0xFF4A3B55),
    field = Color(0xFF9A89A8),
    ok = Color(0xFF8ADBAE),
    okSoft = Color(0xFF1D4434),
    warn = Color(0xFFF2C078),
    warnSoft = Color(0xFF4A3517),
    bad = Color(0xFFFFB0A8),
    badSoft = Color(0xFF552A2C),
    badInk = Color(0xFF2A1326),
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
val LocalRj = staticCompositionLocalOf { RjLight }
