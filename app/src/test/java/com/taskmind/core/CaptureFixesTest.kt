package com.taskmind.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ways a real request used to be lost before the model ever saw it (v1.48). */
class CaptureFixesTest {

    private fun verdict(text: String, sender: String = "Priya") =
        PreFilter.evaluate(PreFilter.Input(packageName = "com.whatsapp", senderKey = sender, text = text))

    private fun passes(text: String, sender: String = "Priya") =
        assertEquals("dropped: $text", PreFilter.Verdict.Pass, verdict(text, sender))

    private fun rejected(text: String, sender: String = "Priya") =
        assertTrue("read: $text", verdict(text, sender) is PreFilter.Verdict.Reject)

    @Test fun `the filter agrees with every sample`() {
        MessageSamples.ALL.forEach { if (it.free) rejected(it.message, it.sender) else passes(it.message, it.sender) }
    }

    @Test fun `requests that sound like a machine are read`() {
        passes("Share the promo code sheet for 2027 with me")
        passes("Your order for the racks is delivered late, please call the vendor")
        passes("Please unsubscribe me from the ops list")
        passes("sign it")
        passes("Send the leave policy", sender = "Infosys HR")
        passes("Please review the deck", sender = "Updates from Priya")
    }

    @Test fun `what a machine sends is still dropped`() {
        rejected("Your OTP is 448213. Do not share it with anyone.")
        rejected("Rs 4,500.00 debited from a/c XX1234 on 07-Jul. Avl bal Rs 10,000")
        rejected("Your package has been shipped and is arriving today")
        rejected("Your statement for July is ready to view", sender = "VM-HDFCBK-S")
        rejected("ok sir")
        rejected("thanks")
    }

    @Test fun `a sample is scored by the asks found and the extras made`() {
        assertEquals(MessageSamples.Score(2, 3, 1), MessageSamples.score(MessageSamples.ALL.first { it.asks.size == 3 }, listOf("PO sign", "the deck", "lunch")))
    }

    // -- the same words sent again -------------------------------------------

    private val min = 60_000L

    @Test fun `the same words sent again later are a new message`() {
        assertTrue(SourceRef.isRepeat(sentAt = 60 * min, exactTime = true, lastSeenAt = 0))
        assertFalse(SourceRef.isRepeat(sentAt = 2 * min, exactTime = true, lastSeenAt = 0))
        assertFalse("a re-post with a fresh time", SourceRef.isRepeat(sentAt = 60 * min, exactTime = false, lastSeenAt = 0))
        assertTrue(SourceRef.isRepeat(sentAt = 7 * 60 * min, exactTime = false, lastSeenAt = 0))
    }

    @Test fun `a repeat has its own keys, which sort within its words' range`() {
        val base = SourceRef.forNotification("com.whatsapp", "Priya", "any update?")
        val again = SourceRef.repeatOf(base, 60 * min)
        assertTrue(again > base && again < SourceRef.repeatsEnd(base))
        assertNotEquals(
            SourceRef.readKey("com.whatsapp", "Priya", "any update?", base),
            SourceRef.readKey("com.whatsapp", "Priya", "any update?", again),
        )
        assertEquals(
            SourceRef.fingerprint("com.whatsapp", "Priya", "any update?"),
            SourceRef.readKey("com.whatsapp", "Priya", "any update?", base),
        )
    }

    // -- several messages in one notification --------------------------------

    private fun msg(text: String, sender: String?, at: Long) = NotificationResolver.Message(text = text, sender = sender, timestamp = at)

    @Test fun `every unread line of a bundle is read, oldest first, with its own time`() {
        val all = NotificationResolver.resolveAll(
            NotificationResolver.Fields(
                packageName = "com.whatsapp", title = "Priya", postTime = 10 * min,
                messages = listOf(msg("Send the PO", "Priya", 8 * min), msg("ok", null, 9 * min), msg("And the deck", "Priya", 10 * min)),
            ),
        )
        assertEquals(listOf("Send the PO", "And the deck"), all.map { it.messageText })
        assertEquals(listOf(8 * min, 10 * min), all.map { it.sentAt })
        assertTrue(all.all { it.exactTime })
    }

    @Test fun `lines from days ago are not read again`() {
        val day = 24 * 60 * min
        val all = NotificationResolver.resolveAll(
            NotificationResolver.Fields(
                packageName = "com.whatsapp", title = "Priya", postTime = 5 * day,
                messages = listOf(msg("Old one", "Priya", day), msg("New one", "Priya", 5 * day)),
            ),
        )
        assertEquals(listOf("New one"), all.map { it.messageText })
    }
}
