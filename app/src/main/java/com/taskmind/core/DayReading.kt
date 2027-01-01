package com.taskmind.core

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "Read my day" (v1.53): the words that are said. Kept apart from the voice so
 * they can be tested.
 */
object DayReading {

    data class Item(val title: String, val dueAt: Long?)

    /** @param hindi written in Devanagari, so it needs the Hindi voice. */
    data class Line(val text: String, val hindi: Boolean = false)

    private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val date = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)

    fun lines(day: List<Item>, waiting: Int, toDecide: Int, now: Long): List<Line> = buildList {
        add(
            Line(
                when (day.size) {
                    0 -> "Nothing is planned for today."
                    1 -> "You have 1 task for today."
                    else -> "You have ${day.size} tasks for today."
                },
            ),
        )
        day.forEachIndexed { i, item ->
            val title = item.title.trim().trimEnd('.', '।')
            add(Line("${i + 1}. $title.", hindi = title.any { it in '\u0900'..'\u097F' }))
            item.dueAt?.let { add(Line(due(it, now))) }
        }
        if (waiting > 0) add(Line("You are waiting on others for $waiting ${plural(waiting)}."))
        if (toDecide > 0) add(Line("$toDecide ${plural(toDecide)} to confirm."))
    }

    private fun plural(n: Int) = if (n == 1) "thing" else "things"

    private fun due(millis: Long, now: Long): String {
        val at = Instant.ofEpochMilli(millis).atZone(DateResolver.IST)
        val today = Instant.ofEpochMilli(now).atZone(DateResolver.IST).toLocalDate()
        val day = at.toLocalDate()
        // A day-only task is stored at a default hour, which nobody said.
        val time = if (SmartReminder.isDateOnly(millis)) "" else " at " + at.format(clock)
        return when {
            day == today.minusDays(1) -> "Was due yesterday$time."
            day < today -> "Was due on ${at.format(date)}."
            day == today && millis < now && time.isNotEmpty() -> "Was due today$time."
            day == today -> "Due today$time."
            day == today.plusDays(1) -> "Due tomorrow$time."
            else -> "Due on ${at.format(date)}$time."
        }
    }
}
