package com.taskmind.core

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedItemTest {

    private val ist = ZoneId.of("Asia/Kolkata")

    // 15 Dec 2026, 11:00 IST
    private val now = LocalDate.of(2026, 12, 15).atTime(11, 0).atZone(ist).toInstant().toEpochMilli()

    private val areas = listOf("Work", "Personal", "Job", "Home")

    private fun day(millis: Long): LocalDate = java.time.Instant.ofEpochMilli(millis).atZone(ist).toLocalDate()

    private val jobPost = """
        We're hiring!
        Senior Product Manager - Acme Technologies
        Location: Bengaluru (hybrid)
        Experience: 6+ years
        CTC: 35-45 LPA
        Apply by 15 Jan 2027: https://careers.acme.example/jobs/pm-123
    """.trimIndent()

    // ------------------------------------------------------------ job posts

    @Test
    fun `a pasted job post becomes an Apply task with the link, the deadline and the Job category`() {
        val d = SharedItem.fallback(jobPost, now, areas)
        assertEquals("Apply: Senior Product Manager - Acme Technologies", d.title)
        assertEquals("Job", d.area)
        assertEquals(listOf("job"), d.tags)
        assertTrue(d.notes.orEmpty(), d.notes.orEmpty().contains("Link: https://careers.acme.example/jobs/pm-123"))
        assertTrue(d.notes.orEmpty().contains("35-45 LPA"))
        assertEquals(LocalDate.of(2027, 1, 15), day(d.dueAt!!))
        assertEquals(18, java.time.Instant.ofEpochMilli(d.dueAt!!).atZone(ist).hour)
    }

    @Test
    fun `the hiring banner line is not used as the title`() {
        val d = SharedItem.fallback("#hiring\nWe are hiring\nBackend Engineer at Zeta\nhttps://zeta.example/careers/1", now, areas)
        assertEquals("Apply: Backend Engineer at Zeta", d.title)
    }

    @Test
    fun `a LinkedIn style share is a job from its link alone`() {
        val d = SharedItem.fallback("Senior Data Analyst - Globex - Pune https://www.linkedin.com/jobs/view/3847561", now, areas)
        assertEquals("Apply: Senior Data Analyst - Globex - Pune", d.title)
        assertEquals("Job", d.area)
        assertTrue(d.notes.orEmpty().contains("https://www.linkedin.com/jobs/view/3847561"))
    }

    @Test
    fun `role and company labels make the title`() {
        val d = SharedItem.fallback("Hiring now\nRole: UX Designer\nCompany: Pixel Labs\nLocation: Remote\nApply here https://pixel.example/apply", now, areas)
        assertEquals("Apply: UX Designer at Pixel Labs", d.title)
    }

    @Test
    fun `without a Job category the post is still saved, just not filed`() {
        val d = SharedItem.fallback(jobPost, now, listOf("Work", "Home"))
        assertNull(d.area)
        assertEquals(listOf("job"), d.tags)
    }

    @Test
    fun `a deadline within three days makes it high priority`() {
        val d = SharedItem.fallback("Hiring: Sales Executive at Metro. Apply by 17 Dec. https://metro.example/jobs/9", now, areas)
        assertEquals(LocalDate.of(2026, 12, 17), day(d.dueAt!!))
        assertEquals(Priority.HIGH, d.priority)
    }

    // ------------------------------------------------------------ job or not

    @Test
    fun `job sites and hiring phrases are recognised, ordinary text is not`() {
        assertTrue(SharedItem.looksLikeJob("https://www.naukri.com/job-listings-abc-123"))
        assertTrue(SharedItem.looksLikeJob("We are hiring a designer"))
        assertTrue(SharedItem.looksLikeJob("Responsibilities: own the roadmap. CTC 30 LPA"))
        assertFalse(SharedItem.looksLikeJob("Call Rahul about the rack quote"))
        assertFalse(SharedItem.looksLikeJob("I have two openings in my calendar next week"))
        assertFalse(SharedItem.looksLikeJob("Great read on pricing https://blog.example/pricing"))
    }

    // ------------------------------------------------------------- deadlines

    @Test
    fun `calendar dates after a deadline cue are read in the forms people write them`() {
        assertEquals(LocalDate.of(2027, 1, 20), day(SharedItem.deadline("Last date to apply: 20th January 2027", now)!!))
        assertEquals(LocalDate.of(2026, 12, 28), day(SharedItem.deadline("Deadline - Dec 28", now)!!))
        assertEquals(LocalDate.of(2027, 2, 3), day(SharedItem.deadline("apply before 03/02/2027", now)!!))
        assertEquals(LocalDate.of(2026, 12, 31), day(SharedItem.deadline("Applications close on 31 December", now)!!))
    }

    @Test
    fun `a date with no year is the next such day`() {
        assertEquals(LocalDate.of(2027, 1, 5), day(SharedItem.deadline("Apply by 5 Jan", now)!!))
        assertEquals(LocalDate.of(2026, 12, 20), day(SharedItem.deadline("Apply by 20 Dec", now)!!))
    }

    @Test
    fun `day words after a cue are read too`() {
        assertEquals(LocalDate.of(2026, 12, 16), day(SharedItem.deadline("Apply by tomorrow", now)!!))
    }

    @Test
    fun `a date with no cue is not a deadline, and impossible dates are ignored`() {
        assertNull(SharedItem.deadline("Founded on 5 March 1998, offices in Pune", now))
        assertNull(SharedItem.deadline("Apply by 31 Feb 2027", now))
        assertNull(SharedItem.deadline("ruby 15 Jan", now))
    }

    // --------------------------------------------------------- other shares

    @Test
    fun `an article link is a Check task with the link kept`() {
        val d = SharedItem.fallback("How to price a SaaS product\nhttps://blog.example.com/pricing-saas", now, areas)
        assertEquals("Check: How to price a SaaS product", d.title)
        assertTrue(d.notes.orEmpty().contains("Link: https://blog.example.com/pricing-saas"))
        assertNull(d.area)
        assertTrue(d.tags.isEmpty())
    }

    @Test
    fun `a bare link is named by its site`() {
        val d = SharedItem.fallback("https://www.example.org/some/page", now, areas)
        assertEquals("Check: example.org", d.title)
    }

    @Test
    fun `a message with a date keeps the date and drops the date words from the title`() {
        val d = SharedItem.fallback("send the revised deck tomorrow 5pm", now, areas)
        assertEquals("Send the revised deck", d.title)
        assertNotNull(d.dueAt)
        assertEquals(LocalDate.of(2026, 12, 16), day(d.dueAt!!))
    }

    @Test
    fun `a very long first line is shortened in the title but kept whole in the notes`() {
        val long = "Please review and approve the attached quarterly budget proposal for the northern region including all the line items " +
            "and send comments"
        val d = SharedItem.fallback(long, now, areas)
        assertTrue(d.title.length <= 80)
        assertTrue(d.notes.orEmpty().contains("send comments"))
    }

    // --------------------------------------------------------- conversations

    @Test
    fun `a chat export is a conversation and a job post with labelled lines is not`() {
        val chat = """
            [15/12/26, 10:31] Rahul: can you send the quote
            [15/12/26, 10:32] Me: sure, by 5
            [15/12/26, 10:33] Rahul: great
        """.trimIndent()
        val speakers = "Speaker 1: hello\nSpeaker 2: hi\nSpeaker 1: send the report"
        assertTrue(SharedItem.isConversation(chat))
        assertTrue(SharedItem.isConversation(speakers))
        assertFalse(SharedItem.isConversation(jobPost))
        assertFalse(SharedItem.isConversation("Location: Pune\nExperience: 3 yrs\nSalary: 12 LPA\nNotice period: 30 days"))
        assertFalse(SharedItem.isConversation("9:00 Registration\n10:00 Keynote\n11:00 Break\n12:00 Panel"))
    }

    // ------------------------------------------------------------ the model

    @Test
    fun `the model's answer becomes a draft, with only categories the person has`() {
        val answer = """{"title":"Apply: PM at Acme","notes":"Bengaluru, 35-45 LPA","dueDate":"2027-01-15T18:00:00+05:30","area":"job","tags":["#Job","Product Management","job"],"priority":"HIGH"}"""
        val d = SharedItem.parse(answer, now, areas)!!
        assertEquals("Apply: PM at Acme", d.title)
        assertEquals("Job", d.area)
        assertEquals(listOf("job", "product-management"), d.tags)
        assertEquals(Priority.HIGH, d.priority)
        assertEquals(LocalDate.of(2027, 1, 15), day(d.dueAt!!))

        val noJob = SharedItem.parse(answer, now, listOf("Work", "Home"))!!
        assertNull(noJob.area)
    }

    @Test
    fun `an answer wrapped in a code fence is still read, and one with no title is not`() {
        assertNotNull(SharedItem.parse("```json\n{\"title\":\"Read: pricing\",\"notes\":null,\"dueDate\":null,\"area\":null,\"tags\":[],\"priority\":\"LOW\"}\n```", now, areas))
        assertNull(SharedItem.parse("""{"title":"","notes":null}""", now, areas))
        assertNull(SharedItem.parse("not json at all", now, areas))
    }

    @Test
    fun `a link the model left out is put back in the notes`() {
        val draft = SharedItem.Draft("Apply: PM", "Bengaluru", null, null, emptyList(), Priority.MEDIUM)
        val fixed = SharedItem.withLinks(draft, "Great role https://jobs.example/pm/1. Apply soon")
        assertTrue(fixed.notes.orEmpty(), fixed.notes.orEmpty().contains("Link: https://jobs.example/pm/1"))
        // Already there: left alone.
        val kept = SharedItem.withLinks(fixed, "Great role https://jobs.example/pm/1.")
        assertEquals(fixed, kept)
    }

    @Test
    fun `links lose the full stop that ended the sentence and are not repeated`() {
        assertEquals(
            listOf("https://a.example/x", "https://b.example"),
            SharedItem.links("see https://a.example/x. Also https://b.example, and https://a.example/x"),
        )
    }

    @Test
    fun `tags are cleaned to short lowercase labels`() {
        assertEquals("job-search", SharedItem.cleanTag("#Job Search"))
        assertNull(SharedItem.cleanTag("  !!  "))
        assertEquals(20, SharedItem.cleanTag("a".repeat(40))!!.length)
    }
}
