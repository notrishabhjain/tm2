package com.taskmind.sync

import com.taskmind.core.LlmJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebMergeTest {

    private val at = 1_783_425_600_000L // 2026-07-07T12:00:00Z
    private fun merge(changes: String) = WebMerge.of(LlmJson.parseObject("""{"web_changes":$changes}""")!!)

    @Test fun `no changes recorded means the whole row is compared by time`() {
        assertNull(merge("{}"))
        assertNull(WebMerge.of(LlmJson.parseObject("""{"title":"x"}""")!!))
    }

    @Test fun `a field only the browser changed is taken, even though the phone edited the task later`() {
        val m = merge("""{"title":{"at":"2026-07-07T12:00:00+00:00","was":"Send deck"}}""")!!
        assertTrue(m.take("title", "Send deck", at + 60_000))
        assertFalse("not changed there", m.take("notes", "x", 0))
    }

    @Test fun `a field both changed goes to the later edit`() {
        val m = merge("""{"title":{"at":"2026-07-07T12:00:00+00:00","was":"Send deck"}}""")!!
        assertFalse(m.take("title", "Send the board deck", at + 60_000))
        assertTrue(m.take("title", "Send the board deck", at - 60_000))
    }

    @Test fun `times are compared as instants, and null counts as a value`() {
        val m = merge("""{"due_at":{"at":"2026-07-07T12:00:00+00:00","was":"2026-07-08T18:00:00+05:30"},"reminder_at":{"at":"2026-07-07T12:00:00+00:00","was":null}}""")!!
        assertTrue(m.takeTime("due_at", 1_783_513_800_000L, at + 1))
        assertTrue(m.takeTime("reminder_at", null, at + 1))
        assertFalse(m.takeTime("reminder_at", 5L, at + 1))
    }

    @Test fun `tags added and removed on both sides are all kept to`() {
        val m = merge("""{"tags":{"at":"2026-07-07T12:00:00+00:00","was":["client","old"]}}""")!!
        assertEquals(listOf("client", "mine", "board"), m.tags(listOf("client", "old", "mine"), listOf("Client", "board")))
        assertEquals(true, m.tagChange("waiting-on", listOf("waiting-on")))
        assertNull(m.tagChange("client", listOf("client")))
        assertEquals(false, m.tagChange("old", emptyList()))
    }
}
