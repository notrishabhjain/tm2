package com.taskmind.core

import com.taskmind.core.ChatContext.Channel
import com.taskmind.tagging.AutoTagger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * A person is one conversation spread over channels: a call, then "as we
 * discussed" on WhatsApp. These pin how that reaches the model - the context
 * is labelled by channel, and the prompts tell the model what to do with it.
 */
class CrossChannelTest {

    private fun ist(text: String): Long =
        LocalDateTime.parse(text).atZone(DateResolver.IST).toInstant().toEpochMilli()

    private val call = ChatContext.Line(
        ist("2026-10-26T11:30"),
        "Call with Priya (the user called them, about 6 min)",
        "Discussed the vendor PO. The user agreed to send it back signed by Wednesday.",
        Channel.CALL,
    )
    private val chat = ChatContext.Line(ist("2026-10-27T10:00"), "Priya", "Mail bhej diya hai")
    private val whatsapp = ChatContext.Line(ist("2026-10-27T09:00"), "Priya", "sending the PO", Channel.MESSAGES)

    @Test fun `each channel gets its own heading`() {
        val text = ChatContext.render(ChatContext.block(listOf(call, chat, whatsapp), emptyList(), emptyList()))
        assertTrue(text.contains("Earlier in this chat (oldest first):"))
        assertTrue(text.contains("Their WhatsApp chat with the user, both sides (oldest first):"))
        assertTrue(text.contains("Calls with this person (oldest first):"))
        assertTrue(text.indexOf("Priya: Mail bhej diya hai") < text.indexOf("Call with Priya"))
    }

    @Test fun `only the sections that have lines are written`() {
        val text = ChatContext.render(ChatContext.block(listOf(chat), emptyList(), emptyList()))
        assertTrue(text.contains("Earlier in this chat"))
        assertFalse(text.contains("Calls with this person"))
        assertFalse(text.contains("WhatsApp chat"))
    }

    @Test fun `a busy chat cannot push the call out of the prompt`() {
        val noisy = (1..30).map { ChatContext.Line(ist("2026-10-27T10:00").plus(it * 1000L), "Priya", "line $it") }
        val block = ChatContext.block(noisy + call, emptyList(), emptyList())
        assertEquals(ChatContext.MAX_RECENT, block.recent.count { it.channel == Channel.CHAT })
        assertEquals(1, block.recent.count { it.channel == Channel.CALL })
    }

    @Test fun `calls and chat lines are capped separately`() {
        val calls = (1..6).map { call.copy(at = call.at + it * 60_000L, text = "call $it") }
        val msgs = (1..30).map { whatsapp.copy(at = whatsapp.at + it * 1000L, text = "wa $it") }
        val block = ChatContext.block(calls + msgs, emptyList(), emptyList())
        assertEquals(ChatContext.MAX_CALLS, block.recent.count { it.channel == Channel.CALL })
        assertEquals(ChatContext.MAX_MESSAGES, block.recent.count { it.channel == Channel.MESSAGES })
        // The newest calls survive, not the oldest.
        assertTrue(block.recent.any { it.text == "call 6" })
        assertFalse(block.recent.any { it.text == "call 1" })
    }

    @Test fun `a call summary is kept longer than a chat line`() {
        val long = "x".repeat(600)
        val text = ChatContext.render(
            ChatContext.block(
                listOf(call.copy(text = long), chat.copy(text = long)),
                emptyList(),
                emptyList(),
            ),
        )
        assertTrue(text.contains("x".repeat(600)))
        assertFalse(text.contains("x".repeat(300) + "\n" + "x"))
        // The chat line is cut at 280, the call is not.
        assertEquals(1, Regex("x{600}").findAll(text).count())
    }

    // -- the prompts agree with what the context renders ---------------------

    @Test fun `the prompts name the sections the context really writes`() {
        listOf(Prompts.DEFAULT_NOTIFICATION_SYSTEM, Prompts.DEFAULT_CALL_SYSTEM).forEach { p ->
            assertTrue(p.contains("Calls with this person"))
        }
        assertTrue(Prompts.DEFAULT_CALL_SYSTEM.contains("Their WhatsApp chat with the user, both sides"))
        assertTrue(Prompts.DEFAULT_NOTIFICATION_SYSTEM.contains("Earlier in this chat"))
    }

    @Test fun `both prompts explain that a call and a message are one conversation`() {
        assertTrue(Prompts.DEFAULT_NOTIFICATION_SYSTEM.contains("ONE CONVERSATION"))
        assertTrue(Prompts.DEFAULT_CALL_SYSTEM.contains("ONE CONVERSATION"))
    }

    @Test fun `context from another channel never becomes a task by itself`() {
        assertTrue(Prompts.DEFAULT_NOTIFICATION_SYSTEM.contains("never a source of tasks by itself"))
        assertTrue(Prompts.DEFAULT_CALL_SYSTEM.contains("not a task from this call"))
    }

    @Test fun `the grounding rule survived the rewrite`() {
        listOf(Prompts.DEFAULT_NOTIFICATION_SYSTEM, Prompts.DEFAULT_CALL_SYSTEM, Prompts.DEFAULT_EMAIL_SYSTEM).forEach {
            assertTrue(it.contains("GROUNDING"))
            assertTrue(it.contains("\"evidence\""))
        }
    }

    @Test fun `every extraction prompt asks for a short title and a one-line note`() {
        listOf(Prompts.DEFAULT_NOTIFICATION_SYSTEM, Prompts.DEFAULT_CALL_SYSTEM, Prompts.DEFAULT_EMAIL_SYSTEM).forEach {
            assertTrue(it.contains("WRITING THE TASK"))
            assertTrue(it.contains("short command: verb, thing, person"))
            assertTrue(it.contains("\"notes\": \"<one short line"))
            assertFalse(it.contains("1-2 sentences: who asked"))
        }
    }

    @Test fun `every example title is short enough to read at a glance`() {
        val titles = Regex("\"title\":\"([^\"]+)\"").findAll(Prompts.DEFAULT_NOTIFICATION_SYSTEM)
            .map { it.groupValues[1] }.toList()
        assertTrue(titles.size >= 8)
        titles.forEach { assertTrue("too long: $it", it.length <= 50) }
    }

    @Test fun `every example note is one short line`() {
        Regex("\"notes\":\"([^\"]+)\"").findAll(Prompts.DEFAULT_NOTIFICATION_SYSTEM)
            .map { it.groupValues[1] }
            .forEach { assertTrue("too long: $it", it.length <= 60 && !it.contains(". ")) }
    }

    @Test fun `the user message carries the labelled sections ahead of the message`() {
        val context = ChatContext.render(ChatContext.block(listOf(call, chat), emptyList(), emptyList()))
        val user = Prompts.notificationUser(
            occurredAtMillis = ist("2026-10-27T15:00"),
            appLabel = "WhatsApp",
            senderKey = "Priya",
            groupName = null,
            messageText = "as discussed, please send it back signed",
            context = context,
        )
        assertTrue(user.indexOf("Calls with this person") < user.indexOf("as discussed, please send"))
    }

    // -- the type tag --------------------------------------------------------

    @Test fun `a deliverable is tagged as one and a plain task is not`() {
        fun types(title: String, notes: String? = null) = AutoTagger.tags(
            sourceType = SourceType.NOTIFICATION,
            sourceApp = "com.whatsapp",
            sourceLabel = "Priya - WhatsApp",
            title = title,
            notes = notes,
        ).filter { it.kind == AutoTagger.Kind.TYPE }.map { it.value }
        assertEquals(listOf("deliverable"), types("Prepare the Q3 roadmap deck"))
        assertEquals(listOf("commitment"), types("Send the PO", "Priya promised the final copy"))
        assertEquals(emptyList<String>(), types("Book flight tickets"))
    }

    @Test fun `the type is not a topic, so grouping related tasks is unchanged`() {
        val tags = AutoTagger.tags(
            sourceType = SourceType.NOTIFICATION,
            sourceApp = "com.whatsapp",
            sourceLabel = "Priya - WhatsApp",
            title = "Prepare the Q3 roadmap deck",
        )
        assertFalse(tags.any { it.kind == AutoTagger.Kind.TOPIC && it.value == "deliverable" })
    }
}
