package com.taskmind.intake

import com.taskmind.core.Ownership
import com.taskmind.core.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertCopyTest {

    @Test
    fun `a captured task in the Inbox can be settled from the notification`() {
        val alert = TaskAlert(from = "Priya", inbox = true)
        assertEquals(AlertCopy.Kind.NEW, AlertCopy.kind(alert))
        assertEquals(
            listOf(AlertCopy.Action.ADD, AlertCopy.Action.THEIRS, AlertCopy.Action.NOT_A_TASK),
            AlertCopy.actions(alert),
        )
        assertEquals("New task from Priya", AlertCopy.heading(alert))
    }

    @Test
    fun `a task already on the list offers Done instead of Add`() {
        val alert = TaskAlert(from = "Priya", priority = true)
        assertEquals(AlertCopy.Action.DONE, AlertCopy.actions(alert).first())
        assertEquals("Priority - Priya - due today 5:00 pm", AlertCopy.heading(alert, "Today 5:00 pm"))
    }

    @Test
    fun `somebody else's promise reads as a chase`() {
        val alert = TaskAlert(from = "Priya", waiting = true, inbox = true)
        assertEquals("To chase - Priya owes you", AlertCopy.heading(alert))
        assertEquals(
            listOf(AlertCopy.Action.KEEP, AlertCopy.Action.MINE, AlertCopy.Action.NOT_A_TASK),
            AlertCopy.actions(alert),
        )
    }

    @Test
    fun `an unclear owner is asked about before anything else`() {
        val alert = TaskAlert(from = "Priya", waiting = true, priority = true, unclearOwner = true)
        assertEquals(AlertCopy.Kind.UNCLEAR, AlertCopy.kind(alert))
        assertEquals("Yours or theirs? - Priya", AlertCopy.heading(alert))
        assertEquals(
            listOf(AlertCopy.Action.MINE, AlertCopy.Action.THEIRS, AlertCopy.Action.NOT_A_TASK),
            AlertCopy.actions(alert),
        )
    }

    @Test
    fun `never more than three buttons`() {
        for (inbox in listOf(true, false)) for (waiting in listOf(true, false)) for (priority in listOf(true, false)) {
            for (unclear in listOf(true, false)) {
                assertTrue(AlertCopy.actions(TaskAlert(inbox = inbox, waiting = waiting, priority = priority, unclearOwner = unclear)).size <= 3)
            }
        }
    }

    @Test
    fun `who it came from is the person, not the label`() {
        assertEquals("Priya Sharma", AlertCopy.from(SourceType.CALL, "Call with Priya Sharma - 14:32"))
        assertEquals("Priya", AlertCopy.from(SourceType.NOTIFICATION, "Priya - WhatsApp"))
        assertNull(AlertCopy.from(SourceType.MANUAL, "Brain dump"))
        assertNull(AlertCopy.from(SourceType.NOTIFICATION, null))
    }

    @Test
    fun `where it was heard`() {
        assertEquals("WhatsApp", AlertCopy.source(SourceType.NOTIFICATION, "com.whatsapp"))
        assertEquals("Call", AlertCopy.source(SourceType.CALL, null))
        assertEquals("Email", AlertCopy.source(SourceType.EMAIL, "com.google.android.gm"))
        assertNull(AlertCopy.source(SourceType.NOTIFICATION, "com.unknown.app"))
        assertNull(AlertCopy.source(SourceType.MANUAL, null))
    }

    @Test
    fun `a reminder says when and with whom`() {
        assertEquals("Due today 5:00 pm · Priya on WhatsApp", AlertCopy.reminderLine("Today 5:00 pm", "Priya", "WhatsApp", waiting = false))
        assertEquals("Priya owes you", AlertCopy.reminderLine(null, "Priya", "Call", waiting = true))
        assertEquals("Reminder", AlertCopy.reminderLine(null, null, null, waiting = false))
    }
}

class OwnershipSwitchTest {

    @Test
    fun `mine undoes the waiting title`() {
        assertEquals("Send revised quote", Ownership.mineTitle("Priya to send revised quote", "Priya Sharma"))
        assertEquals("Send the dump", Ownership.mineTitle("Waiting: send the dump", null))
        // Nothing to undo: left alone.
        assertEquals("Call the bank", Ownership.mineTitle("Call the bank", "Priya"))
        assertEquals("Priyanka to send it", Ownership.mineTitle("Priyanka to send it", "Priya"))
    }

    @Test
    fun `theirs then mine comes back to the same title`() {
        val title = "Send revised quote"
        assertEquals(title, Ownership.mineTitle(Ownership.waitingTitle(title, "Priya"), "Priya"))
    }

    @Test
    fun `the unclear marker is found and removed once settled`() {
        assertTrue(Ownership.isUnclear("Unclear who does this."))
        assertFalse(Ownership.isUnclear("Due Friday"))
        assertFalse(Ownership.isUnclear(null))
        assertEquals("Said on the call", Ownership.settledNotes("Said on the call. unclear who does this"))
        assertNull(Ownership.settledNotes("unclear who does this"))
        assertNull(Ownership.settledNotes(null))
    }
}
