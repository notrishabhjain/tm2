package com.taskmind

import com.taskmind.core.DateResolver
import com.taskmind.core.DayReading
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class DayReadingTest {

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(DateResolver.IST).toInstant().toEpochMilli()

    private val now = at(15, 9)

    private fun said(day: List<DayReading.Item>, waiting: Int = 0, toDecide: Int = 0) =
        DayReading.lines(day, waiting, toDecide, now).map { it.text }

    @Test
    fun `an empty day is said plainly`() {
        assertEquals(listOf("Nothing is planned for today."), said(emptyList()))
    }

    @Test
    fun `tasks are numbered with their due time in India`() {
        assertEquals(
            listOf(
                "You have 2 tasks for today.",
                "1. Send the deck.",
                "Due today at 5:30 PM.",
                "2. Call Rahul.",
                "You are waiting on others for 1 thing.",
                "3 things to confirm.",
            ),
            said(
                listOf(DayReading.Item("Send the deck.", at(15, 17, 30)), DayReading.Item("Call Rahul", null)),
                waiting = 1,
                toDecide = 3,
            ),
        )
    }

    @Test
    fun `late tasks say so`() {
        assertEquals("Was due yesterday at 4:00 PM.", said(listOf(DayReading.Item("A", at(14, 16))))[2])
        assertEquals("Was due on 2 December.", said(listOf(DayReading.Item("A", at(2, 16))))[2])
    }

    @Test
    fun `a Hindi title asks for the Hindi voice`() {
        val lines = DayReading.lines(listOf(DayReading.Item("बिजली का बिल भरना", null)), 0, 0, now)
        assertEquals(listOf(false, true), lines.map { it.hindi })
    }
}
