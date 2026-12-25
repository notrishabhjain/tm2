package com.taskmind.capture

import android.content.Context
import com.taskmind.core.CaptureNotes
import com.taskmind.core.CaptureState
import com.taskmind.core.ChatContext
import com.taskmind.core.LogLevel
import com.taskmind.core.Missed
import com.taskmind.core.PriorityChats
import com.taskmind.core.ReviewState
import com.taskmind.core.SourceType
import com.taskmind.core.Stage
import com.taskmind.core.WaitingOn
import com.taskmind.data.db.entity.ReviewItemEntity
import com.taskmind.di.AppContainer
import com.taskmind.intake.IntakeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * "Did I miss anything?" (v1.50): finds the last day's messages that may have
 * been tasks (see [Missed], which decides), and adds the ones the user picks.
 *
 * Adding goes the way every maybe does - a review item, accepted at once -
 * so the task is still made by the funnel and nowhere else.
 */
class MissedMessages(private val container: AppContainer) {

    private val prefs get() = container.context.getSharedPreferences("missed_messages", Context.MODE_PRIVATE)

    suspend fun find(): List<Missed.Pick> = withContext(Dispatchers.IO) {
        val settings = container.settingsRepository.current()
        val since = System.currentTimeMillis() - Missed.WINDOW_MILLIS
        val done = decided().toSet()
        val captures = container.database.rawCaptureDao()
            .recentInStates(listOf(CaptureState.REJECTED.name), since, SCAN)
            .filter { it.sourceType == SourceType.NOTIFICATION && it.id !in done && !ChatContext.isMine(it.contextLabel) }
            .filter { CaptureNotes.kindOf(it.lastError).let { k -> k == CaptureNotes.Kind.NO_TASK || k == CaptureNotes.Kind.SKIPPED } }
        if (captures.isEmpty()) return@withContext emptyList()

        val items = container.database.reviewItemDao().since(since)
        // Already a maybe, or already said yes to: not missed.
        val open = items.filter { it.state != ReviewState.DISMISSED }.mapNotNull { it.rawCaptureId }.toSet()
        val found = items.filter { it.state == ReviewState.DISMISSED && it.rawCaptureId != null }.associateBy { it.rawCaptureId }

        Missed.pick(
            captures.filter { it.id !in open }.map { c ->
                val chat = ChatContext.parseLabel(c.contextLabel)
                Missed.Message(
                    id = c.id,
                    sender = chat.sender,
                    group = chat.group,
                    text = c.rawText.orEmpty(),
                    at = c.occurredAt,
                    note = c.lastError,
                    priority = PriorityChats.matches(settings.priorityChats, chat.sender, chat.group),
                    foundTitle = found[c.id]?.title,
                )
            },
            settings.ownNames,
        )
    }

    /** Puts it on the list. Returns false when no task could be made of it. */
    suspend fun add(pick: Missed.Pick): Boolean = withContext(Dispatchers.IO) {
        val capture = container.database.rawCaptureDao().byId(pick.message.id) ?: return@withContext false
        val dao = container.database.reviewItemDao()
        // Found once and set aside: that one is said yes to, so it does not
        // also stay under Dropped.
        val aside = dao.since(capture.capturedAt).firstOrNull {
            it.rawCaptureId == capture.id && it.state == ReviewState.DISMISSED && it.title == pick.title
        }
        val item = aside ?: ReviewItemEntity(
            id = UUID.randomUUID().toString(),
            title = pick.title,
            dueAt = pick.dueAt,
            evidence = pick.message.text.trim().take(400),
            reasoning = "You added this from \"Did I miss anything?\".",
            sourceText = capture.rawText.orEmpty(),
            sourceType = capture.sourceType,
            sourceRef = capture.sourceRef,
            sourceLabel = capture.sourceLabel,
            sourceApp = capture.sourceApp,
            rawCaptureId = capture.id,
            occurredAt = capture.occurredAt,
            state = ReviewState.PENDING,
            createdAt = System.currentTimeMillis(),
            tags = if (pick.waitingOn) listOf(WaitingOn.TAG) else emptyList(),
        )
        if (aside == null) dao.insert(item)
        val result = container.taskRepository.acceptReviewItem(item.id)
        val added = result is IntakeResult.Created || result is IntakeResult.Duplicate
        if (added) {
            decide(pick.message.id)
            container.logger.write(Stage.FUNNEL, LogLevel.INFO, "added from Did I miss anything", pick.title)
        } else {
            // Not left behind as a maybe nobody asked for.
            dao.setState(item.id, ReviewState.DISMISSED)
        }
        added
    }

    /** Not a task: it is not offered again. */
    fun decide(captureId: String) = decideAll(listOf(captureId))

    fun decideAll(captureIds: List<String>) {
        prefs.edit().putString(K_DECIDED, (decided() + captureIds).distinct().takeLast(KEEP).joinToString(",")).apply()
    }

    private fun decided(): List<String> = prefs.getString(K_DECIDED, null)?.split(',')?.filter { it.isNotBlank() }.orEmpty()

    private companion object {
        const val K_DECIDED = "decided"
        const val KEEP = 300
        const val SCAN = 1000
    }
}
