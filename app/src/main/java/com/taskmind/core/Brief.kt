package com.taskmind.core

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The two moments a day TaskMind speaks first.
 *
 * Morning: what is on today, what is already late, who you are waiting on.
 * Evening: what slipped, so it can be moved to tomorrow in one tap instead of
 * turning into tomorrow's overdue pile.
 *
 * Silence is a valid answer. A brief with nothing in it is not sent - a
 * notification that says "nothing to do" every day is one people learn to
 * swipe away unread, and then the day it matters it is swiped away too.
 *
 * Pure, so what it says can be tested without a phone.
 */
object Brief {

    enum class Kind { MORNING, EVENING }

    /** The few facts about a task a brief needs. */
    data class Item(
        val title: String,
        val dueAt: Long?,
        val waitingOn: Boolean,
        /** On today's list: left undone tonight, it is what slipped too. */
        val plannedToday: Boolean = false,
    )

    data class Message(
        val title: String,
        /** One line per task, most urgent first, already capped. */
        val lines: List<String>,
        /** Tasks the evening "move to tomorrow" button would move. Empty in the morning. */
        val slipped: Int,
        /** Maybe-tasks waiting in the digest. Evening only. */
        val maybes: Int = 0,
        /** Messages that were not made tasks and may be worth a look. Evening only. */
        val missed: Int = 0,
    )

    private const val MAX_LINES = 5
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

    /** One of the day's top things, from [Importance.focus], with why it is there. */
    data class Pick(val title: String, val why: String?)

    /** How many picks the morning leads with. */
    const val PICKS = 3

    /** A calendar event today. [start] is null for an all-day event. */
    data class Meeting(val start: Long?, val title: String)

    /**
     * [active] must be the active tasks only. [meetings] are today's calendar
     * events, read only when the person turned that on; the morning uses
     * them, the evening does not.
     */
    fun compose(
        kind: Kind,
        active: List<Item>,
        now: Long,
        meetings: List<Meeting> = emptyList(),
        /** Maybe-tasks waiting for a keep-or-drop; the evening carries the digest. */
        maybes: Int = 0,
        /** The day's top things, best first. The morning leads with up to [PICKS]. */
        picks: List<Pick> = emptyList(),
        /** Captured tasks waiting in the Inbox for a decision. */
        inbox: Int = 0,
        /** Messages read today that may have been tasks (see [Missed]). Evening only. */
        missed: Int = 0,
    ): Message? =
        when (kind) {
            Kind.MORNING -> morning(active, now, meetings, picks.take(PICKS), inbox)
            Kind.EVENING -> evening(active, now, maybes, missed)
        }

    private fun morning(active: List<Item>, now: Long, meetings: List<Meeting>, picks: List<Pick>, inbox: Int): Message? {
        val startOfToday = DateResolver.startOfDay(now)
        val endOfToday = DateResolver.endOfDay(now)
        val overdue = active.filter { it.dueAt != null && it.dueAt < startOfToday }
        val today = active.filter { it.dueAt != null && it.dueAt in startOfToday..endOfToday }
            .sortedBy { it.dueAt }
        val waiting = active.count { it.waitingOn }
        if (picks.isEmpty() && overdue.isEmpty() && today.isEmpty() && waiting == 0 && meetings.isEmpty() && inbox == 0) return null

        val title = listOfNotNull(
            picks.size.takeIf { it > 0 }?.let { if (it == 1) "your 1 thing today" else "your $it things today" },
            meetings.size.takeIf { it > 0 }?.let { if (it == 1) "1 meeting" else "$it meetings" },
            today.size.takeIf { it > 0 }?.let { "$it due today" },
            overdue.size.takeIf { it > 0 }?.let { "$it overdue" },
            waiting.takeIf { it > 0 }?.let { "waiting on $it" },
            inbox.takeIf { it > 0 }?.let { "$it new in Inbox" },
        ).joinToString(", ").replaceFirstChar { it.uppercase() }

        // Meetings first: they are fixed in time, so the day is planned
        // around them.
        val meetingLines = meetings.sortedBy { it.start ?: 0L }.map { m ->
            val at = m.start?.let { Instant.ofEpochMilli(it).atZone(DateResolver.IST).format(TIME) } ?: "All day"
            "$at  Meeting: ${m.title}"
        }
        // The picks lead, numbered, each with its reason. What they already
        // cover is not repeated below them.
        val picked = picks.map { it.title }.toSet()
        val pickLines = picks.mapIndexed { i, p -> "${i + 1}. ${p.title}" + (p.why?.let { " - $it" } ?: "") }
        val lines = (
            pickLines + meetingLines +
                overdue.filter { it.title !in picked }.sortedBy { it.dueAt }.map { "Late: ${it.title}" } +
                today.filter { it.title !in picked }.map { line(it) }
            ).take(MAX_LINES + 2) +
            listOfNotNull(inbox.takeIf { it > 0 }?.let { "Inbox: $it new - send each to Today or Later" })
        return Message(title, lines, slipped = 0)
    }

    /**
     * The evening wrap-up, which is also the daily digest.
     *
     * Maybe-tasks used to raise a notification each, all day. They now wait
     * here: one evening notification says what is still open AND how many
     * maybes are worth a look, instead of two notifications half an hour apart.
     */
    private fun evening(active: List<Item>, now: Long, maybes: Int, missed: Int): Message? {
        val endOfToday = DateResolver.endOfDay(now)
        // Everything due by the end of today that is still open: whatever was
        // due earlier today and the backlog from before. Waiting-on tasks are
        // left out - they slip because someone else has not done something,
        // and moving them does not chase anybody.
        // And what was put on today's list and not done: the plan for today
        // slipped as surely as a deadline did.
        val slipped = active.filter { !it.waitingOn && ((it.dueAt != null && it.dueAt <= endOfToday) || it.plannedToday) }
            .sortedBy { it.dueAt ?: Long.MAX_VALUE }
        if (slipped.isEmpty() && maybes == 0 && missed == 0) return null
        val title = listOfNotNull(
            slipped.size.takeIf { it > 0 }?.let { if (it == 1) "1 thing still open" else "$it things still open" },
            maybes.takeIf { it > 0 }?.let { if (it == 1) "1 maybe to look at" else "$it maybes to look at" },
            missed.takeIf { it > 0 }?.let { if (it == 1) "1 message you may have missed" else "$it messages you may have missed" },
        ).joinToString(", ")
        val lines = slipped.take(MAX_LINES).map { it.title } +
            listOfNotNull(maybes.takeIf { it > 0 }?.let { "Digest: $it possible tasks - keep or drop" }) +
            listOfNotNull(missed.takeIf { it > 0 }?.let { "Did I miss anything? $it to check" })
        return Message(title, lines, slipped = slipped.size, maybes = maybes, missed = missed)
    }

    private fun line(item: Item): String {
        val due = item.dueAt ?: return item.title
        if (SmartReminder.isDateOnly(due)) return item.title
        return "${Instant.ofEpochMilli(due).atZone(DateResolver.IST).format(TIME)}  ${item.title}"
    }

    /** The next [hour]:[minute] IST strictly after [now]. */
    fun nextAt(hour: Int, now: Long, minute: Int = 0): Long {
        val today = SmartReminder.withTime(DateResolver.startOfDay(now), hour, minute)
        return if (today > now) today else SmartReminder.withTime(DateResolver.nextMidnight(now), hour, minute)
    }
}
