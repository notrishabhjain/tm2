package com.taskmind.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.taskmind.core.Priority
import com.taskmind.ui.design.Radius

/**
 * The RJ palette laid over Material's colour roles.
 *
 * The ground is `background` and `surface`; anything lifted off it - a card, a
 * sheet, the bar at the bottom - is one of the `surfaceContainer`s. `tertiary`
 * is the "needs a look" amber: a maybe, a promise still owed.
 */
private fun scheme(c: RjColors, other: RjColors) = (if (c.dark) darkColorScheme() else lightColorScheme()).copy(
    primary = c.accent,
    onPrimary = c.accentInk,
    primaryContainer = c.accentSoft,
    onPrimaryContainer = c.accent,
    secondary = c.muted,
    onSecondary = c.surface,
    secondaryContainer = c.accentSoft,
    onSecondaryContainer = c.accent,
    tertiary = c.warn,
    onTertiary = c.surface,
    tertiaryContainer = c.warnSoft,
    onTertiaryContainer = c.warn,
    error = c.bad,
    onError = c.badInk,
    errorContainer = c.badSoft,
    onErrorContainer = c.bad,
    background = c.bg,
    onBackground = c.text,
    surface = c.bg,
    onSurface = c.text,
    surfaceVariant = c.surface2,
    onSurfaceVariant = c.muted,
    surfaceTint = c.accent,
    surfaceBright = c.surface,
    surfaceDim = c.bg,
    surfaceContainerLowest = c.surface,
    surfaceContainerLow = c.surface,
    surfaceContainer = c.surface,
    surfaceContainerHigh = c.surface,
    surfaceContainerHighest = c.surface2,
    outline = c.field,
    outlineVariant = c.line,
    inverseSurface = c.text,
    inverseOnSurface = c.bg,
    inversePrimary = other.accent,
)

/**
 * The app's one theme.
 *
 * Android's wallpaper colours are never used: a colour here means something -
 * the accent is what you can act on, red is late - and a palette taken from a
 * photograph cannot keep that promise. The person picks from [RjTheme] instead.
 *
 * The answer comes from the store synchronously, because a suspending read
 * means the first frame is drawn in one palette and repainted in another.
 */
@Composable
fun TaskMindTheme(
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dark = darkTheme ?: ThemePrefs.darkOverride(context) ?: isSystemInDarkTheme()

    val theme = ThemePrefs.theme(context)
    val text = ThemePrefs.text(context)
    val colors = if (dark) theme.dark else theme.light
    val scheme = remember(colors) { scheme(colors, if (dark) theme.light else theme.dark) }
    val typography = remember(text) { typography(text) }

    CompositionLocalProvider(LocalRj provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = shapes(),
            content = content,
        )
    }
}

/**
 * One radius scale, from [Radius], so a dropdown menu and the card it opens
 * over have the same corners.
 */
private fun shapes() = Shapes(
    extraSmall = RoundedCornerShape(Radius.chip),
    small = RoundedCornerShape(Radius.field),
    medium = RoundedCornerShape(Radius.row),
    large = RoundedCornerShape(Radius.card),
    extraLarge = RoundedCornerShape(Radius.sheet),
)

/** How a priority is said and coloured. The word is always there with the colour. */
object PriorityStyle {

    @Composable
    fun color(priority: Priority): Color = when (priority) {
        Priority.URGENT -> LocalRj.current.bad
        Priority.HIGH -> LocalRj.current.warn
        Priority.MEDIUM, Priority.LOW -> LocalRj.current.muted
    }

    fun label(priority: Priority): String = when (priority) {
        Priority.URGENT -> "Urgent"
        Priority.HIGH -> "High"
        Priority.MEDIUM -> "Medium"
        Priority.LOW -> "Low"
    }
}
