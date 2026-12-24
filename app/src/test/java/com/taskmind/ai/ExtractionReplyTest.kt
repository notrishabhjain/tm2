package com.taskmind.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionReplyTest {

    private fun <T> ok(r: AiResult<T>): T = (r as AiResult.Ok<T>).value

    @Test fun `one message can hold several tasks`() {
        val m = ok(ExtractionReply.message("""{"reasoning":"r","tasks":[{"title":"A","evidence":"a","confidence":0.9},{"title":"B","evidence":"b","assignedToMe":false},{"evidence":"no title"}],"done":[{"task":"T1","evidence":"mil gaya"}]}""", 5))
        assertEquals(listOf("A", "B"), m.tasks.map { it.title })
        assertEquals(listOf(true, false), m.tasks.map { it.assignedToMe })
        assertEquals("T1", m.done.single().let { it.ref })
    }

    @Test fun `the shape an edited prompt still asks for is read`() {
        assertEquals("A", ok(ExtractionReply.message("""{"isTask":true,"title":"A","evidence":"a","confidence":0.9}""", null)).tasks.single().title)
        val done = ok(ExtractionReply.message("""{"isTask":false,"doneHint":"T2","evidence":"ho gaya"}""", null))
        assertTrue(done.tasks.isEmpty())
        assertEquals("T2", done.done.single().ref)
    }

    @Test fun `nothing to do is an answer, no list is not`() {
        assertTrue(ok(ExtractionReply.message("""{"reasoning":"chat","tasks":[],"done":[]}""", null)).tasks.isEmpty())
        assertTrue(ExtractionReply.message("""{"reasoning":"chat"}""", null) is AiResult.BadResponse)
        assertTrue(ExtractionReply.transcript("""{"reasoning":"x"}""", null) is AiResult.BadResponse)
        assertTrue(ExtractionReply.message("sorry, I cannot", null) is AiResult.BadResponse)
    }

    @Test fun `the reviewer can correct a date, clear one, or fix the quote`() {
        val v = ok(ExtractionReply.verdicts("""{"verdicts":[{"index":0,"verdict":"fix","dueDate":"none"},"junk",{"index":1,"verdict":"fix","dueDate":"2025-07-09T18:00:00+05:30","evidence":"kal tak"},{"index":2,"verdict":"keep","dueDate":null}]}"""))
        assertEquals(3, v.size)
        assertTrue(v[0].clearDueDate)
        assertNull(v[0].dueDate)
        assertEquals("kal tak", v[1].evidence)
        assertTrue(!v[2].clearDueDate && v[2].dueDate == null)
    }

    @Test fun `a promise is said, never assumed`() {
        val m = ok(ExtractionReply.message("""{"reasoning":"r","tasks":[{"title":"A","evidence":"a","promised":true},{"title":"B","evidence":"b"}],"done":[]}""", null))
        assertEquals(listOf(true, false), m.tasks.map { it.promised })
    }
}
