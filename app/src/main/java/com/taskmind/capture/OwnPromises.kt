package com.taskmind.capture

import android.content.Context
import com.taskmind.core.CaptureState
import com.taskmind.core.ChatContext
import com.taskmind.core.LogLevel
import com.taskmind.core.QuickRead
import com.taskmind.core.SourceRef
import com.taskmind.core.SourceType
import com.taskmind.core.Stage
import com.taskmind.data.db.entity.RawCaptureEntity
import com.taskmind.data.memory.MemoryStore
import com.taskmind.di.AppContainer
import com.taskmind.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * What the user promised people on WhatsApp (v1.50).
 *
 * Notifications only ever show what other people write, so "I'll send it
 * Friday" typed by the user was never seen and never became a task. WhatsApp's
 * nightly backup has both sides. After each refresh the user's own new
 * messages are looked through on the phone, and only the ones that sound like
 * a promise (see [QuickRead.isOwnPromise]) are queued for the AI, through the
 * same pipeline and the same funnel as every other message.
 */
class OwnPromises(private val container: AppContainer) {

    private val prefs get() = container.context.getSharedPreferences("own_promises", Context.MODE_PRIVATE)

    /** Returns how many messages were queued to be read. */
    suspend fun run(): Int = withContext(Dispatchers.IO) {
        val settings = container.settingsRepository.current()
        if (!settings.cloudConsent || !settings.captureNotifications) return@withContext 0
        val now = System.currentTimeMillis()
        val through = prefs.getLong(K_THROUGH, 0L)
        val since = maxOf(through, now - MAX_AGE_MILLIS)
        val messages = container.memoryStore.mineSince(since, SCAN)
        val dao = container.database.rawCaptureDao()
        var queued = 0
        var reached = since

        for (m in messages) {
            // Past the cap the mark stops here, and the rest is next night's.
            if (queued >= MAX_PER_RUN) break
            reached = maxOf(reached, m.at)
            val body = m.body.trim()
            if (!QuickRead.isOwnPromise(body)) continue
            val to = promisedTo(m) ?: continue
            val ref = SourceRef.forNotification(PACKAGE, "me>${m.chat}", "$body|${m.at}")
            if (dao.bySourceRef(SourceType.NOTIFICATION.name, ref) != null) continue
            val inserted = dao.insert(
                RawCaptureEntity(
                    id = UUID.randomUUID().toString(),
                    sourceType = SourceType.NOTIFICATION,
                    sourceRef = ref,
                    sourceApp = PACKAGE,
                    // The person it was promised to, in the shape every other
                    // label has, so the task shows up on their page.
                    sourceLabel = buildString {
                        append(to)
                        if (m.isGroup) append(" in ").append(m.chat)
                        append(" - WhatsApp")
                    },
                    rawText = body,
                    capturedAt = now,
                    occurredAt = m.at,
                    state = CaptureState.PENDING_EXTRACTION,
                    contextLabel = buildString {
                        append("sender=").append(to)
                        if (m.isGroup) append("|group=").append(m.chat)
                        append("|isGroup=").append(m.isGroup)
                        append('|').append(ChatContext.MINE)
                        // The same words on two days are two promises.
                        append("|at=").append(m.at)
                    },
                ),
            )
            if (inserted != -1L) queued++
        }

        prefs.edit().putLong(K_THROUGH, maxOf(reached, through)).apply()
        if (queued > 0) {
            container.logger.write(Stage.CAPTURE, LogLevel.INFO, "$queued message(s) you sent sound like a promise - reading them")
            Scheduler.enqueueExtraction(container.context)
        }
        queued
    }

    /**
     * Who it was promised to: the other person, or in a group whoever wrote
     * last before the user did. A group nobody else spoke in has no one.
     */
    private fun promisedTo(m: MemoryStore.Message): String? {
        if (!m.isGroup) return named(m.chat)
        return container.memoryStore.between(m.chat, m.at - ANSWER_WINDOW_MILLIS, m.at, 15)
            .filter { !it.fromMe }
            .maxByOrNull { it.at }
            ?.let { named(it.sender) }
    }

    /** A number that is not in the contacts has no name to put a promise under. */
    private fun named(who: String): String = if (who == NOT_IN_CONTACTS) "Unknown" else who

    private companion object {
        const val K_THROUGH = "through"
        const val PACKAGE = "com.whatsapp"

        /** What the backup import calls somebody it has only a hidden id for. */
        const val NOT_IN_CONTACTS = "Unknown contact"
        const val MAX_AGE_MILLIS = 3L * 24 * 60 * 60 * 1000
        const val ANSWER_WINDOW_MILLIS = 12L * 60 * 60 * 1000
        const val SCAN = 2000
        const val MAX_PER_RUN = 40
    }
}
