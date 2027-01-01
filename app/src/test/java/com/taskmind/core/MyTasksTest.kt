package com.taskmind.core

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class MyTasksTest {

    private fun ist(day: Int, hour: Int = 12) =
        LocalDateTime.of(2026, 12, day, hour, 0).atZone(DateResolver.IST).toInstant().toEpochMilli()

    private val now = ist(15, 10)

    private fun section(dueAt: Long?, plannedFor: String? = null) = MyTasks.sectionOf(dueAt, plannedFor, now)

    @Test
    fun `due dates sort into today and upcoming`() {
        assertEquals(MyTasks.Section.LATE, section(ist(14, 23)))
        assertEquals(MyTasks.Section.TODAY, section(ist(15, 9)))
        assertEquals(MyTasks.Section.TODAY, section(ist(15, 23)))
        assertEquals(MyTasks.Section.TOMORROW, section(ist(16, 9)))
        assertEquals(MyTasks.Section.THIS_WEEK, section(ist(20)))
        assertEquals(MyTasks.Section.LATER, section(ist(30)))
        assertEquals(MyTasks.Section.NO_DATE, section(null))
    }

    @Test
    fun `a task chosen for today or left from before is in today`() {
        assertEquals(MyTasks.Section.TODAY, section(null, "2026-12-15"))
        assertEquals(MyTasks.Section.TODAY, section(ist(20), "2026-12-12"))
        // Already past its date: late, however it was chosen.
        assertEquals(MyTasks.Section.LATE, section(ist(10), "2026-12-15"))
        // Chosen for a day still to come changes nothing.
        assertEquals(MyTasks.Section.NO_DATE, section(null, "2026-12-16"))
    }

    @Test
    fun `every task is in exactly one section, soonest first`() {
        val items = listOf("later" to ist(30), "late" to ist(1), "undated" to null, "b" to ist(15, 18), "a" to ist(15, 11))
        val out = MyTasks.sections(items, now, dueAt = { it.second }, plannedFor = { null }, rank = { 0 })
        assertEquals(
            listOf(MyTasks.Section.LATE, MyTasks.Section.TODAY, MyTasks.Section.LATER, MyTasks.Section.NO_DATE),
            out.map { it.first },
        )
        assertEquals(listOf("late", "a", "b", "later", "undated"), out.flatMap { it.second }.map { it.first })
    }
}
