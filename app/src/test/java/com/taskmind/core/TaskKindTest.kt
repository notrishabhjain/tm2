package com.taskmind.core

import com.taskmind.core.TaskKind.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The phone labels a task with the same rules as the PM workspace's
 * `pm_classify_task`, so one task never carries two different labels. These
 * cases mirror that function's own tests.
 */
class TaskKindTest {

    private fun kind(title: String, notes: String? = null, waiting: Boolean = false) =
        TaskKind.classify(title, notes, waiting)

    @Test fun `a chase is a follow-up`() {
        assertEquals(Kind.FOLLOWUP, kind("Follow up with Rahul on the quote"))
        assertEquals(Kind.FOLLOWUP, kind("Chase Priya for the signed copy"))
        assertEquals(Kind.FOLLOWUP, kind("Awaiting legal sign-off"))
        assertEquals(Kind.FOLLOWUP, kind("Rahul se puchna about the invoice"))
    }

    @Test fun `waiting on somebody is a follow-up even without chase words`() {
        assertEquals(Kind.FOLLOWUP, kind("Vendor PO", waiting = true))
    }

    @Test fun `remind me is not a chase`() {
        assertEquals(Kind.TASK, kind("Remind me to renew the passport"))
    }

    @Test fun `a promise is a commitment, in English and Hinglish`() {
        assertEquals(Kind.COMMITMENT, kind("Send the invoice", "I will send it by Friday"))
        assertEquals(Kind.COMMITMENT, kind("Priya will share the quote"))
        assertEquals(Kind.COMMITMENT, kind("Confirm the date", "Abhishek bola kal tak karega, bhej dunga"))
        assertEquals(Kind.COMMITMENT, kind("Pay the vendor", "Promised on the call"))
    }

    @Test fun `a thing you hand over is a deliverable`() {
        assertEquals(Kind.DELIVERABLE, kind("Q3 roadmap deck"))
        assertEquals(Kind.DELIVERABLE, kind("Draft the BRD for payments"))
        assertEquals(Kind.DELIVERABLE, kind("Prepare the status report"))
        assertEquals(Kind.DELIVERABLE, kind("Share the release notes"))
    }

    @Test fun `an action on somebody else's document is a plain task`() {
        assertEquals(Kind.TASK, kind("Review the BRD"))
        assertEquals(Kind.TASK, kind("Approve the proposal"))
        assertEquals(Kind.TASK, kind("Discuss the roadmap with Neha"))
    }

    @Test fun `a document word without a making verb is a plain task`() {
        assertEquals(Kind.TASK, kind("Report card pickup"))
    }

    @Test fun `ordinary errands are plain tasks`() {
        assertEquals(Kind.TASK, kind("Pay 25,000 to Sharma Ji"))
        assertEquals(Kind.TASK, kind("Book flight tickets"))
    }

    @Test fun `a follow-up beats a commitment, and a commitment beats a deliverable`() {
        assertEquals(Kind.FOLLOWUP, kind("Chase Priya", "she promised the deck"))
        assertEquals(Kind.COMMITMENT, kind("Share the proposal deck", "I will send it Monday"))
    }

    @Test fun `only the interesting types get a tag`() {
        assertNull(TaskKind.tagFor("Book flight tickets"))
        assertEquals("deliverable", TaskKind.tagFor("Q3 roadmap deck"))
        assertEquals("follow-up", TaskKind.tagFor("Chase the PO"))
        assertEquals("commitment", TaskKind.tagFor("Send it", "I'll send it today"))
    }

    @Test fun `case does not matter`() {
        assertEquals(Kind.FOLLOWUP, kind("FOLLOW UP WITH RAHUL"))
        assertEquals(Kind.DELIVERABLE, kind("ROADMAP DECK"))
    }
}
