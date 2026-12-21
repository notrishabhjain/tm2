package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a captured task is stored under: short enough to read at a glance. */
class TaskTitleTest {

    @Test fun `a clean short title is left alone`() {
        assertEquals("Send signed PO and bank details to Priya", TaskTitle.tidy("Send signed PO and bank details to Priya"))
        assertEquals("Pay 25,000 to Sharma Ji", TaskTitle.tidy("Pay 25,000 to Sharma Ji"))
    }

    @Test fun `labels and politeness come off the front`() {
        assertEquals("Send the deck to Neha", TaskTitle.tidy("Task: please send the deck to Neha"))
        assertEquals("Share the invoice", TaskTitle.tidy("Reminder - kindly share the invoice"))
        assertEquals("Call the vendor", TaskTitle.tidy("Could you call the vendor"))
    }

    @Test fun `please and punctuation come off the end`() {
        assertEquals("Send the file to Rahul", TaskTitle.tidy("send the file to Rahul please!"))
        assertEquals("Book the room", TaskTitle.tidy("Book the room."))
    }

    @Test fun `the first letter is capitalised`() {
        assertEquals("Confirm the venue", TaskTitle.tidy("confirm the venue"))
    }

    @Test fun `a long but sensible title is kept whole`() {
        val raw = "Send the revised budget sheet for the Pune office to the Finance team before the quarterly review"
        assertEquals(raw, TaskTitle.tidy(raw))
    }

    @Test fun `only a runaway title is cut at a word, with an ellipsis`() {
        val t = TaskTitle.tidy("Send the revised budget sheet for the Pune office to the Finance team before the quarterly review " +
            "and copy Ravi and Asha and the regional heads so that everyone has the same numbers")
        assertTrue(t, t.length <= TaskTitle.MAX + 1)
        assertTrue(t, t.endsWith("…"))
        assertTrue(t, !t.dropLast(1).endsWith(" "))
        assertTrue(t, "Send the revised budget sheet for the Pune office to the".startsWith(t.dropLast(1).take(20)))
    }

    @Test fun `words that merely start like noise are not removed`() {
        assertEquals("Team lunch booking", TaskTitle.tidy("Team lunch booking"))
        assertEquals("All hands deck", TaskTitle.tidy("All hands deck"))
        assertEquals("Main entrance repair", TaskTitle.tidy("Main entrance repair"))
        assertEquals("Notes for Monday review", TaskTitle.tidy("Notes for Monday review"))
    }

    @Test fun `a title that would be emptied is kept as given`() {
        assertEquals("Please", TaskTitle.tidy("Please"))
        assertEquals("Hindi: काम करो", TaskTitle.tidy("Hindi: काम करो"))
    }

    @Test fun `a title in another script is not harmed`() {
        assertEquals("शर्मा जी को भुगतान करो", TaskTitle.tidy("शर्मा जी को भुगतान करो।"))
    }
}
