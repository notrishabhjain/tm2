package com.taskmind

import com.taskmind.core.DateResolver
import com.taskmind.core.ExportFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ExportFilterTest {

    private fun at(day: Int, hour: Int) =
        LocalDateTime.of(2026, 12, day, hour, 0).atZone(DateResolver.IST).toInstant().toEpochMilli()

    private val today = LocalDate.of(2026, 12, 20)

    @Test
    fun `everything keeps every task`() {
        assertTrue(ExportFilter().includes(at(1, 9), null, null))
    }

    @Test
    fun `the last seven days include both ends, by India time`() {
        val week = ExportFilter.lastDays(7, today)
        assertTrue(week.includes(at(14, 0), null, null))
        assertTrue(week.includes(at(20, 23), null, null))
        assertFalse(week.includes(at(13, 23), null, null))
    }

    @Test
    fun `due and completed look at their own dates`() {
        val due = ExportFilter.lastDays(1, today, ExportFilter.Field.DUE)
        assertTrue(due.includes(at(1, 9), at(20, 18), null))
        assertFalse(due.includes(at(20, 9), null, null))
        val done = ExportFilter(ExportFilter.Field.COMPLETED, from = today)
        assertTrue(done.includes(at(1, 9), null, at(22, 9)))
        assertFalse(done.includes(at(20, 9), null, at(19, 9)))
    }
}
