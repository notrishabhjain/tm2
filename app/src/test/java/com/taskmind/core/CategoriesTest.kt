package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoriesTest {

    @Test
    fun `the default categories include Personal and Job and fit the limit`() {
        assertTrue(Areas.DEFAULT.containsAll(listOf("Work", "Personal", "Job", "Home", "Money", "Health", "Family")))
        assertTrue(Areas.DEFAULT.size <= Areas.MAX)
    }

    @Test
    fun `a new category is added once, in any case, up to the limit`() {
        val base = listOf("Work", "Home")
        assertEquals(listOf("Work", "Home", "Side project") to "Side project", Areas.with(base, "  Side project "))
        // Already there: the existing spelling, list unchanged.
        assertEquals(base to "Work", Areas.with(base, "work"))
        // Nothing usable.
        assertEquals(base to null, Areas.with(base, " , "))
        // Full.
        val full = (1..Areas.MAX).map { "Area$it" }
        assertEquals(full to null, Areas.with(full, "One more"))
        // Only the first name of a comma list is taken, and long names are capped.
        assertEquals("Reading", Areas.with(base, "Reading, Gym").second)
        assertEquals(Areas.MAX_NAME, Areas.with(base, "x".repeat(60)).second!!.length)
    }

    @Test
    fun `clean returns null for blank input`() {
        assertNull(Areas.clean("   "))
        assertEquals("Gym", Areas.clean(" Gym "))
    }

    @Test
    fun `a model answer is finished with the missing link, the Job category and the job tag`() {
        val text = "We are hiring a Backend Engineer. Apply: https://jobs.example/be/7"
        val bare = SharedItem.Draft("Apply: Backend Engineer", "Remote", null, null, emptyList(), Priority.MEDIUM)
        val done = SharedItem.finish(bare, text, listOf("Work", "Job"))
        assertEquals("Job", done.area)
        assertEquals(listOf("job"), done.tags)
        assertTrue(done.notes.orEmpty().contains("Link: https://jobs.example/be/7"))
    }

    @Test
    fun `finishing leaves a non-job alone and keeps the model's own category`() {
        val text = "Great thread on pricing https://x.example/t/1"
        val d = SharedItem.Draft("Read: pricing thread", null, null, "Work", listOf("read"), Priority.LOW)
        val done = SharedItem.finish(d, text, listOf("Work", "Job"))
        assertEquals("Work", done.area)
        assertEquals(listOf("read"), done.tags)

        val job = SharedItem.Draft("Apply: PM", null, null, "Work", listOf("pm"), Priority.MEDIUM)
        val jobDone = SharedItem.finish(job, "We are hiring a PM", listOf("Work", "Job"))
        assertEquals("Work", jobDone.area)
        assertEquals(listOf("job", "pm"), jobDone.tags)
    }
}
