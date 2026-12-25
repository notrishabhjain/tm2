package com.taskmind.core

import com.taskmind.core.Missed.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** v1.50: the user's own promises, and "Did I miss anything?". */
class PhaseFourTest {

    private val now = LocalDateTime.of(2026, 12, 23, 18, 30).atZone(DateResolver.IST).toInstant().toEpochMilli()
    private val me = setOf("Rishabh", "RJ")

    private fun msg(
        text: String, sender: String = "Priya", group: String? = null, note: String? = CaptureNotes.noTask("nothing asked"),
        priority: Boolean = false, found: String? = null, id: String = text,
    ) = Message(id, sender, group, text, now, note, priority, found)

    private fun picks(vararg m: Message) = Missed.pick(m.toList(), me)

    @Test
    fun `what the user says they will do is worth reading`() {
        for (text in listOf(
            "I'll send the deck by Friday", "sure, I will share it tomorrow", "ok kal tak bhej dunga",
            "haan main check kar dunga aaj", "I’ll just forward the invoice in the evening", "We'll review it on Monday",
            "Thanks! I'll definitely confirm the venue by 5", "भेज दूंगा कल तक",
        )) assertTrue(text, QuickRead.isOwnPromise(text))
    }

    @Test
    fun `chatter is not`() {
        for (text in listOf(
            "ok", "I'll be there", "will you send it?", "bhej diya", "already sent, will check nothing", "thanks a lot for this",
            "Can you send me the deck?", "I will miss you all", "https://x.example I'll send", "kal milte hain",
        )) assertFalse(text, QuickRead.isOwnPromise(text))
    }

    @Test
    fun `the prompt says who wrote it, whatever the system prompt says`() {
        val own = Prompts.notificationUser(now, "WhatsApp", "Priya", null, "kal bhej dunga", mine = true)
        assertTrue(own, own.contains("The user wrote this message"))
        assertTrue(own, own.contains("WhatsApp message YOU sent to \"Priya\": \"kal bhej dunga\""))
        val group = Prompts.notificationUser(now, "WhatsApp", "Priya", "Infra", "kal bhej dunga", mine = true)
        assertTrue(group, group.contains("YOU sent to \"Priya\" in the group \"Infra\""))
        val theirs = Prompts.notificationUser(now, "WhatsApp", "Priya", null, "kal bhej dunga")
        assertFalse(theirs, theirs.contains("YOU"))
    }

    @Test
    fun `a capture knows the user wrote it`() {
        val label = "sender=Priya|isGroup=false|${ChatContext.MINE}|at=1"
        assertTrue(ChatContext.isMine(label))
        assertEquals("Priya", ChatContext.parseLabel(label).sender)
        assertFalse(ChatContext.isMine("sender=Priya|isGroup=false"))
        assertFalse(ChatContext.isMine(null))
    }

    @Test
    fun `a promise marks the task, but never one the user waits for`() {
        fun patch(tags: List<String>) = FollowUp.Patch(null, null, Priority.MEDIUM, tags, null, listOf("note"))
        assertEquals(listOf("x", "promised"), patch(listOf("x")).promising(true).tags)
        assertEquals(listOf("promised"), patch(listOf("promised")).promising(true).tags)
        assertEquals(listOf("waiting-on"), patch(listOf("waiting-on")).promising(true).tags)
        assertEquals(listOf("x"), patch(listOf("x")).promising(false).tags)
    }

    @Test
    fun `an ask that made no task is offered, with a title that works alone`() {
        val pick = picks(msg("Please share the vendor list by tomorrow")).single()
        assertEquals("Share the vendor list (Priya)", pick.title)
        assertNotNull(pick.dueAt)
        assertFalse(pick.waitingOn)
    }

    @Test
    fun `a question is a reply to give, a promise is something to wait for`() {
        assertEquals("Reply to Priya: What is the budget for the Pune office?", picks(msg("What is the budget for the Pune office?")).single().title)
        assertTrue(picks(msg("I'll send the signed copy tomorrow")).single().waitingOn)
    }

    @Test
    fun `chatter, machines and what is already there are left out`() {
        assertTrue(
            picks(
                msg("ok thanks"), msg("Reached home, had a good trip"), msg("kahan ho?"),
                msg("Please rate your delivery today", note = CaptureNotes.skipped("transactional pattern: delivery")),
                msg("Please send the PO today", note = CaptureNotes.noTask("what it found was set aside (Inbox, Dropped) or is already on your list")),
                msg("@Amit please send the file today", group = "Infra"),
                msg("I'll send the file to Amit tomorrow", group = "Infra"),
            ).isEmpty(),
        )
    }

    @Test
    fun `a group ask needs a name, a date or a priority chat`() {
        val note = CaptureNotes.skipped("group message not addressed to you")
        assertTrue(picks(msg("can someone share the logs", group = "Infra", note = note)).isEmpty())
        assertEquals(1, picks(msg("can someone share the logs by 5 pm", group = "Infra", note = note)).size)
        assertEquals(1, picks(msg("can someone share the logs", group = "Infra", note = note, priority = true)).size)
        assertEquals(1, picks(msg("Rishabh can you share the logs", group = "Infra")).size)
    }

    @Test
    fun `what was found and set aside comes back under its own title`() {
        val pick = picks(msg("the PO thing from last week, signed copy", found = "Send signed PO to Priya", note = CaptureNotes.noTask("what it found was set aside (Inbox, Dropped) or is already on your list"))).single()
        assertEquals("Send signed PO to Priya", pick.title)
    }

    @Test
    fun `likeliest first, once each, and never a long list`() {
        val many = (1..30).map { msg("Please send report number $it", id = "m$it") }
        assertEquals(Missed.MAX, Missed.pick(many, me).size)
        val two = picks(msg("What is the plan for Monday?", id = "q"), msg("Rishabh please send the PO today, urgent", id = "a"))
        assertEquals("a", two.first().message.id)
        assertEquals(1, picks(msg("Please send the PO", id = "1"), msg("please send the PO ", id = "2")).size)
    }

    @Test
    fun `a long message does not make a long title`() {
        val title = Missed.titleFrom("What do you think about " + "the long plan ".repeat(20) + "?", "Priya")
        assertTrue(title, title.length <= 100 && title.startsWith("Reply to Priya: "))
    }

    @Test
    fun `the evening mentions them, and stays silent without`() {
        val m = Brief.compose(Brief.Kind.EVENING, emptyList(), now, missed = 3)!!
        assertEquals("3 messages you may have missed", m.title)
        assertEquals(3, m.missed)
        assertNull(Brief.compose(Brief.Kind.EVENING, emptyList(), now))
        assertNull(Brief.compose(Brief.Kind.MORNING, emptyList(), now, missed = 3))
    }
}
