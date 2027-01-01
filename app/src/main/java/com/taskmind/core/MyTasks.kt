package com.taskmind.core

/**
 * Where one of your confirmed tasks shows on the Tasks tab (v1.55).
 *
 * Every open task of yours lands in exactly one section: Late and Today make
 * up the Today view, the rest make up Upcoming. A task with no date sits under
 * Upcoming until it is given one or put on today's list.
 */
object MyTasks {

    enum class Section(val label: String, val today: Boolean) {
        LATE("Late", true),
        TODAY("Today", true),
        TOMORROW("Tomorrow", false),
        THIS_WEEK("This week", false),
        LATER("Later", false),
        NO_DATE("No date", false),
    }

    fun sectionOf(dueAt: Long?, plannedFor: String?, now: Long): Section {
        val startOfToday = DateResolver.startOfDay(now)
        val endOfToday = DateResolver.endOfDay(now)
        // Chosen for today, or for an earlier day and still open.
        val chosen = plannedFor != null && plannedFor <= DateResolver.dayKey(now)
        return when {
            dueAt != null && dueAt < startOfToday -> Section.LATE
            chosen || (dueAt != null && dueAt <= endOfToday) -> Section.TODAY
            dueAt == null -> Section.NO_DATE
            dueAt <= endOfToday + DAY -> Section.TOMORROW
            dueAt <= endOfToday + 7 * DAY -> Section.THIS_WEEK
            else -> Section.LATER
        }
    }

    /**
     * The sections that have something in them, in reading order. Within a
     * section: soonest first, then by [rank] (smaller is more pressing).
     */
    fun <T> sections(
        items: List<T>,
        now: Long,
        dueAt: (T) -> Long?,
        plannedFor: (T) -> String?,
        rank: (T) -> Int,
    ): List<Pair<Section, List<T>>> =
        items.groupBy { sectionOf(dueAt(it), plannedFor(it), now) }
            .toList()
            .sortedBy { it.first.ordinal }
            .map { (section, rows) ->
                section to rows.sortedWith(compareBy<T> { dueAt(it) ?: Long.MAX_VALUE }.thenBy { rank(it) })
            }

    private const val DAY = 24L * 60 * 60 * 1000
}
