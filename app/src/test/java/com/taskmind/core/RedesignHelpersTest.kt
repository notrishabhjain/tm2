package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialsTest {

    @Test
    fun `a face for every name`() {
        assertEquals("PS", Initials.of("Priya Sharma"))
        assertEquals("P", Initials.of("Priya"))
        assertEquals("S", Initials.of("Sharma Ji"))
        assertEquals("RV", Initials.of("Rahul Kumar Verma"))
        assertEquals("#", Initials.of("+91 98765 43210"))
        assertEquals("?", Initials.of("  "))
    }

    @Test
    fun `the same person always gets the same colour`() {
        assertEquals(Initials.tone("Priya Sharma", 6), Initials.tone(" priya sharma ", 6))
        repeat(50) { i -> assertTrue(Initials.tone("Person $i", 6) in 0 until 6) }
        assertEquals(0, Initials.tone("Anyone", 0))
    }
}

class RelativeTimeTest {

    private val now = 1_800_000_000_000L
    private val min = 60_000L

    @Test
    fun `how long ago, briefly`() {
        assertEquals("now", RelativeTime.ago(now - 10_000, now))
        assertEquals("2 min", RelativeTime.ago(now - 2 * min, now))
        assertEquals("3 h", RelativeTime.ago(now - 3 * 60 * min, now))
        assertEquals("yesterday", RelativeTime.ago(now - 30 * 60 * min, now))
        assertEquals("4 days", RelativeTime.ago(now - 4 * 24 * 60 * min, now))
        assertEquals("now", RelativeTime.ago(now + 5 * min, now))
    }
}

class CaptureNotesTest {

    @Test
    fun `each note says why, and is read back by kind`() {
        val skipped = CaptureNotes.skipped("group message not addressed to you")
        assertEquals(CaptureNotes.Kind.SKIPPED, CaptureNotes.kindOf(skipped))
        assertEquals("A group message that did not name you", CaptureNotes.reason(skipped))

        val none = CaptureNotes.noTask("just a greeting")
        assertEquals(CaptureNotes.Kind.NO_TASK, CaptureNotes.kindOf(none))
        assertEquals("Just a greeting", CaptureNotes.reason(none))
        assertEquals("The AI found no task", CaptureNotes.reason(CaptureNotes.noTask(null)))

        assertEquals(CaptureNotes.Kind.OTHER, CaptureNotes.kindOf("HTTP 503"))
        assertEquals(CaptureNotes.Kind.OTHER, CaptureNotes.kindOf(null))
    }

    @Test
    fun `only skips that can hide a real task are kept`() {
        assertTrue(CaptureNotes.keepsSkip("group message not addressed to you"))
        assertTrue(CaptureNotes.keepsSkip("text shorter than 6 chars"))
        assertEquals(false, CaptureNotes.keepsSkip("otp/verification pattern"))
        assertEquals(false, CaptureNotes.keepsSkip("transactional pattern"))
        assertEquals(false, CaptureNotes.keepsSkip("group chat ignored by policy"))
    }
}
