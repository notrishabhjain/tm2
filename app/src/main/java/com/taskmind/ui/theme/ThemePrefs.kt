package com.taskmind.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * How the app looks: colour, text size, spacing, light or dark, in a store
 * that answers synchronously.
 *
 * Same reason as the app lock: the look is decided before the first frame.
 * A suspending read means the app composes in one palette and repaints in
 * another, which is a visible flash on every launch.
 */
object ThemePrefs {

    /** Bumped on every change, so the app repaints the moment a choice is made. */
    private var changes by mutableIntStateOf(0)

    /**
     * Roomy or compact. Held here rather than read from disk each time because
     * every gap on every screen asks. [load] fills it before the first frame.
     */
    var roomy by mutableStateOf(false)
        private set

    fun load(context: Context) {
        roomy = prefs(context).getBoolean(KEY_ROOMY, false)
    }

    fun setRoomy(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ROOMY, on).apply()
        roomy = on
    }

    /** null follows the system, which is the default. */
    fun darkOverride(context: Context): Boolean? {
        changes
        return prefs(context).let { if (it.contains(KEY_DARK)) it.getBoolean(KEY_DARK, false) else null }
    }

    fun setDarkOverride(context: Context, dark: Boolean?) {
        prefs(context).edit().apply {
            if (dark == null) remove(KEY_DARK) else putBoolean(KEY_DARK, dark)
        }.apply()
        changes++
    }

    fun theme(context: Context): RjTheme {
        changes
        return named(prefs(context).getString(KEY_THEME, null), RjTheme.PLUM)
    }

    fun setTheme(context: Context, theme: RjTheme) {
        prefs(context).edit().putString(KEY_THEME, theme.name).apply()
        changes++
    }

    fun text(context: Context): RjText {
        changes
        return named(prefs(context).getString(KEY_TEXT, null), RjText.MEDIUM)
    }

    fun setText(context: Context, text: RjText) {
        prefs(context).edit().putString(KEY_TEXT, text.name).apply()
        changes++
    }

    /** A name this version does not know falls back to the usual choice. */
    private inline fun <reified T : Enum<T>> named(name: String?, usual: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: usual

    private const val KEY_DARK = "dark_override"
    private const val KEY_THEME = "colour"
    private const val KEY_TEXT = "text"
    private const val KEY_ROOMY = "roomy"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("taskmind_theme", Context.MODE_PRIVATE)
}
