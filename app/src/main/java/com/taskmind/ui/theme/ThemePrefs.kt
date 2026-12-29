package com.taskmind.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Light, dark or the phone's own setting, in a store that answers synchronously.
 *
 * Same reason as the app lock: the theme is decided before the first frame.
 * A suspending read means the app composes in one palette and repaints in
 * another, which is a visible flash on every launch.
 */
object ThemePrefs {

    /** Bumped on every change, so the app repaints the moment a choice is made. */
    private var changes by mutableIntStateOf(0)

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

    private const val KEY_DARK = "dark_override"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("taskmind_theme", Context.MODE_PRIVATE)
}
