package com.taskmind.core

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Whether message capture is actually working, said on the task list (v1.37.1).
 *
 * The app used to fail quietly: notification access switched off by the
 * phone, the AI paused by its daily limit, messages stuck behind a rejected
 * key - and the only sign was that tasks stopped appearing. This names the
 * first thing wrong, in plain words, with the one action that fixes it. When
 * everything works it says nothing.
 */
object CapturePulse {

    enum class Action { FIX_NOTIFICATION_ACCESS, OPEN_PRIVACY, OPEN_PROVIDERS, RETRY_NOW, OPEN_HEALTH }

    data class Problem(val title: String, val body: String, val action: Action, val actionLabel: String)

    data class Input(
        val now: Long,
        val notificationAccess: Boolean,
        val cloudConsent: Boolean,
        val captureNotifications: Boolean,
        val hasKey: Boolean,
        /** When WhatsApp last posted any notification; null when never. */
        val whatsAppLastSeen: Long?,
        val pending: Int,
        val oldestPendingAt: Long?,
        val blocked: Int,
        val cooldownUntil: Long,
    )

    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val DAY_HM = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH)
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    /** Waiting longer than this is worth saying. */
    const val STUCK_AFTER = 15 * MINUTE

    /** No WhatsApp notification at all for this long is suspicious in the daytime. */
    const val SILENT_AFTER = 12 * HOUR

    fun assess(i: Input): Problem? {
        if (!i.notificationAccess) {
            return Problem(
                "TaskMind cannot see your messages",
                "Notification access is off, so no WhatsApp message reaches TaskMind. Phones sometimes switch it off after an update.",
                Action.FIX_NOTIFICATION_ACCESS,
                "Turn it on",
            )
        }
        if (!i.cloudConsent || !i.captureNotifications) {
            return Problem(
                "Message capture is off",
                "Messages are not being read for tasks.",
                Action.OPEN_PRIVACY,
                "Review",
            )
        }
        if (!i.hasKey) {
            return Problem("No AI key", "Messages are kept, but none can be read for tasks until a key is set.", Action.OPEN_PROVIDERS, "Add a key")
        }
        if (i.blocked > 0) {
            return Problem(
                "${count(i.blocked)} stuck",
                "The AI provider rejected the request (a key, model or billing problem), so these are waiting.",
                Action.OPEN_PROVIDERS,
                "Check the provider",
            )
        }
        val waitingLong = i.pending > 0 && i.oldestPendingAt != null && i.now - i.oldestPendingAt > STUCK_AFTER
        if (i.cooldownUntil > i.now && i.pending > 0) {
            return Problem(
                "${count(i.pending)} waiting",
                "The AI reached its limit and is paused until ${time(i.cooldownUntil, i.now)}. Nothing is lost: they are read then.",
                Action.OPEN_HEALTH,
                "Details",
            )
        }
        if (waitingLong) {
            val mins = (i.now - i.oldestPendingAt!!) / MINUTE
            return Problem(
                "${count(i.pending)} waiting for ${if (mins >= 60) "${mins / 60} h" else "$mins min"}",
                "They should have been read by now. Android may be holding TaskMind back in the background.",
                Action.RETRY_NOW,
                "Read them now",
            )
        }
        val seen = i.whatsAppLastSeen
        if (seen != null && i.now - seen > SILENT_AFTER && daytime(i.now)) {
            return Problem(
                "No WhatsApp message seen since ${time(seen, i.now)}",
                "If you have had messages since, the phone has probably stopped TaskMind in the background. " +
                    "Health shows how to keep it running.",
                Action.OPEN_HEALTH,
                "Open Health",
            )
        }
        return null
    }

    private fun count(n: Int) = if (n == 1) "1 message" else "$n messages"

    private fun daytime(now: Long): Boolean = Instant.ofEpochMilli(now).atZone(DateResolver.IST).hour in 9..21

    private fun time(at: Long, now: Long): String {
        val z = Instant.ofEpochMilli(at).atZone(DateResolver.IST)
        return if (z.toLocalDate() == Instant.ofEpochMilli(now).atZone(DateResolver.IST).toLocalDate()) z.format(HM) else z.format(DAY_HM)
    }
}
