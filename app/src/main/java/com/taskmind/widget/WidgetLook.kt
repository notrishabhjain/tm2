package com.taskmind.widget

import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.widget.RemoteViews
import com.taskmind.R
import com.taskmind.ui.theme.RjTheme
import com.taskmind.ui.theme.ThemePrefs

/**
 * The colour and text size chosen in the app, put on the widget.
 *
 * The widget is drawn by the launcher, so everything here is a resource name
 * rather than a colour value: the launcher then picks the light or the dark
 * one itself, even when the phone changes over while the app is not running.
 */
internal object WidgetLook {

    private class Parts(
        val accent: Int,
        val frame: Int,
        val badge: Int,
        val quiet: Int,
    )

    private fun parts(context: Context) = when (ThemePrefs.theme(context)) {
        RjTheme.PLUM -> Parts(R.color.widget_accent, R.drawable.widget_background, R.drawable.widget_badge, R.drawable.widget_quiet_circle)
        RjTheme.INDIGO -> Parts(R.color.widget_accent_indigo, R.drawable.widget_background_indigo, R.drawable.widget_badge_indigo, R.drawable.widget_quiet_circle_indigo)
        RjTheme.BLUE -> Parts(R.color.widget_accent_blue, R.drawable.widget_background_blue, R.drawable.widget_badge_blue, R.drawable.widget_quiet_circle_blue)
        RjTheme.TEAL -> Parts(R.color.widget_accent_teal, R.drawable.widget_background_teal, R.drawable.widget_badge_teal, R.drawable.widget_quiet_circle_teal)
        RjTheme.GREEN -> Parts(R.color.widget_accent_green, R.drawable.widget_background_green, R.drawable.widget_badge_green, R.drawable.widget_quiet_circle_green)
        RjTheme.GRAPHITE -> Parts(R.color.widget_accent_graphite, R.drawable.widget_background_graphite, R.drawable.widget_badge_graphite, R.drawable.widget_quiet_circle_graphite)
    }

    fun accent(context: Context): Int = parts(context).accent

    /** The frame and the buttons at the top. */
    fun frame(context: Context, views: RemoteViews) {
        val p = parts(context)
        val text = ThemePrefs.text(context)
        views.setInt(R.id.widget_root, "setBackgroundResource", p.frame)
        views.setInt(R.id.widget_review_badge, "setBackgroundResource", p.badge)
        views.setInt(R.id.widget_add, "setBackgroundResource", p.badge)
        views.setInt(R.id.widget_dump, "setBackgroundResource", p.quiet)
        color(context, views, R.id.widget_prev, "setTextColor", p.accent)
        color(context, views, R.id.widget_next, "setTextColor", p.accent)
        size(views, R.id.widget_title, text.body + 1)
        size(views, R.id.widget_review_badge, text.small)
        size(views, R.id.widget_summary, text.small)
        size(views, R.id.widget_empty, text.body)
        size(views, R.id.widget_more, text.small)
    }

    /** One task. */
    fun row(context: Context, views: RemoteViews, title: Int, meta: Int, done: Int, bar: Int, overdue: Boolean) {
        val text = ThemePrefs.text(context)
        size(views, title, text.body)
        size(views, meta, text.small)
        color(context, views, done, "setTextColor", accent(context))
        color(context, views, bar, "setBackgroundColor", if (overdue) R.color.widget_overdue else accent(context))
    }

    private fun size(views: RemoteViews, id: Int, sp: Float) =
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)

    private fun color(context: Context, views: RemoteViews, id: Int, method: String, color: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColor(id, method, color)
        } else {
            views.setInt(id, method, context.getColor(color))
        }
    }
}
