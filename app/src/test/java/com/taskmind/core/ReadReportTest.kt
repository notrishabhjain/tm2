package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What "Read now" tells the user: only what the pass actually did. */
class ReadReportTest {

    @Test
    fun `nothing waiting says so`() {
        assertEquals("Nothing is waiting - everything has been read.", ReadReport().summary())
    }

    @Test
    fun `an offline phone says nothing was sent`() {
        val text = ReadReport(queued = 3, stillWaiting = 3, offline = true).summary()
        assertTrue(text, text.startsWith("No internet connection, so nothing could be sent."))
        assertTrue(text, text.contains("3 messages will be read"))
    }

    @Test
    fun `a read that found tasks counts them`() {
        val text = ReadReport(queued = 5, read = 5, tasks = 2, maybes = 1, noTask = 2).summary()
        assertEquals("Read 5 messages: 2 tasks added, 1 maybe to decide, 2 had no task", text)
    }

    @Test
    fun `singular forms read naturally`() {
        assertEquals("Read 1 message: 1 task added", ReadReport(queued = 1, read = 1, tasks = 1).summary())
    }

    @Test
    fun `a provider that answered nothing is named, not hidden`() {
        val text = ReadReport(
            queued = 4, stillWaiting = 4,
            problem = "bad response: the model sent no answer (it used its whole limit thinking)",
        ).summary()
        assertTrue(text, text.startsWith("Could not read 4 messages: bad response"))
    }

    @Test
    fun `a partial read reports what is still waiting and why`() {
        val text = ReadReport(queued = 6, read = 4, tasks = 3, stillWaiting = 2, problem = "provider rate limited").summary()
        assertEquals("Read 4 messages: 3 tasks added. 2 still waiting - provider rate limited", text)
    }

    @Test
    fun `a long provider error is cut to one short line`() {
        val long = "x".repeat(400) + "\n" + "y".repeat(50)
        val text = ReadReport(queued = 1, stillWaiting = 1, problem = long).summary()
        assertTrue(text.length < 220)
        assertTrue(text.endsWith("..."))
        assertTrue('\n' !in text)
    }
}
