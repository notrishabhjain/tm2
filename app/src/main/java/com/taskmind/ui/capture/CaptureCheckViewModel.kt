package com.taskmind.ui.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskmind.capture.PulseReader
import com.taskmind.core.CaptureNotes
import com.taskmind.core.CapturePulse
import com.taskmind.core.CaptureState
import com.taskmind.core.ReadReport
import com.taskmind.core.ReviewState
import com.taskmind.core.SourceRef
import com.taskmind.core.SourceType
import com.taskmind.data.db.entity.RawCaptureEntity
import com.taskmind.data.db.entity.ReviewItemEntity
import com.taskmind.di.AppContainer
import com.taskmind.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * "Skipped and dropped" (v1.41, renamed in v1.55): every message TaskMind has
 * that did not become a task, grouped by why, each with the one action that
 * recovers it.
 *
 * Nothing here is new data. The captures were always kept; what was missing
 * was a place to see them. Opened from More, from the red capture card,
 * from the evening notification and from Health.
 */
class CaptureCheckViewModel(private val container: AppContainer) : ViewModel() {

    data class Item(
        val id: String,
        val who: String,
        val text: String,
        val at: Long,
        val reason: String,
        val sourceType: SourceType,
    )

    data class State(
        val loading: Boolean = true,
        val problem: CapturePulse.Problem? = null,
        /** Read soon: waiting their turn, held by a rate limit, or a call being transcribed. */
        val waiting: List<Item> = emptyList(),
        /** The provider refused them; read again once it is fixed. */
        val stuck: List<Item> = emptyList(),
        /** Tried and given up on. */
        val failed: List<Item> = emptyList(),
        /** Read by the AI, which found no task. */
        val noTask: List<Item> = emptyList(),
        /** Skipped by the filter before any AI read them. */
        val skipped: List<Item> = emptyList(),
        val message: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** What TaskMind found but set aside, newest first . */
    val setAside: StateFlow<List<ReviewItemEntity>> = container.taskRepository.observeDismissedReview(30)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Puts something set aside back on Confirm, to be asked again. */
    fun restore(item: ReviewItemEntity) {
        viewModelScope.launch {
            container.taskRepository.restoreReviewItem(item.id)
            _state.update { it.copy(message = "Back under Confirm") }
        }
    }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val problem = runCatching { PulseReader.read(container) }.getOrNull()
            val lists = withContext(Dispatchers.IO) {
                val dao = container.database.rawCaptureDao()
                val now = System.currentTimeMillis()
                suspend fun load(states: List<CaptureState>, days: Int, limit: Int) = runCatching {
                    dao.recentInStates(states.map { it.name }, now - days * DAY, limit)
                }.getOrDefault(emptyList())
                val waiting = load(
                    listOf(CaptureState.PENDING_EXTRACTION, CaptureState.BUDGET_HELD, CaptureState.PENDING_TRANSCRIPTION),
                    days = 30, limit = 100,
                )
                val stuck = load(listOf(CaptureState.BLOCKED_CONFIG), days = 30, limit = 100)
                val failed = load(listOf(CaptureState.FAILED_PERMANENT), days = 7, limit = 50)
                val rejected = load(listOf(CaptureState.REJECTED), days = 3, limit = 300)
                listOf(
                    waiting.map { it.toItem(waitingReason(it)) },
                    stuck.map { it.toItem("The AI provider refused the request") },
                    failed.map { it.toItem(it.lastError?.take(120) ?: "Could not be read") },
                    rejected.filter { CaptureNotes.kindOf(it.lastError) == CaptureNotes.Kind.NO_TASK }.take(100)
                        .map { it.toItem(CaptureNotes.reason(it.lastError)) },
                    // people's messages first, then what machines sent
                    rejected.filter { CaptureNotes.kindOf(it.lastError) == CaptureNotes.Kind.SKIPPED }
                        .sortedBy { CaptureNotes.isMachine(it.lastError) }.take(100)
                        .map { it.toItem(CaptureNotes.reason(it.lastError)) },
                )
            }
            _state.update {
                it.copy(
                    loading = false,
                    problem = problem,
                    waiting = lists[0],
                    stuck = lists[1],
                    failed = lists[2],
                    noTask = lists[3],
                    skipped = lists[4],
                )
            }
        }
    }

    /** Everything waiting or stuck, read now. */
    fun readAllNow() {
        if (reading) return
        reading = true
        viewModelScope.launch {
            try {
                val busy = container.instantLane.readingNow
                _state.update {
                    it.copy(message = if (busy) "Another read is finishing first, then these are read" else "Reading them now - this can take a minute")
                }
                val report = runCatching { container.instantLane.readNow() }
                    .getOrElse { ReadReport(queued = 1, stillWaiting = 1, problem = it.message ?: it.toString()) }
                _state.update { it.copy(message = report.summary()) }
            } finally {
                reading = false
            }
            refresh()
        }
    }

    private var reading = false

    /** Every message given up on in the last week, back in the queue, then read now. */
    fun retryAllFailed() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val dao = container.database.rawCaptureDao()
                val failed = runCatching {
                    dao.recentInStates(listOf(CaptureState.FAILED_PERMANENT.name), System.currentTimeMillis() - 7 * DAY, 50)
                }.getOrDefault(emptyList())
                failed.filter { it.sourceType == SourceType.NOTIFICATION }.forEach { capture ->
                    val fp = SourceRef.readKey(capture.sourceApp, capture.contextLabel, capture.rawText, capture.sourceRef)
                    runCatching { container.database.fingerprintDao().deleteByHash(fp) }
                    dao.requeue(capture.id)
                }
            }
            readAllNow()
        }
    }

    /**
     * Reads one message again, as if it had just arrived: skipped by the
     * filter, given up on, or read with no task found. Its fingerprint is
     * forgotten first, or the duplicate check would close it again at once.
     */
    fun readAgain(item: Item) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val dao = container.database.rawCaptureDao()
                val capture = dao.byId(item.id) ?: return@withContext
                if (capture.sourceType == SourceType.NOTIFICATION) {
                    val fp = SourceRef.readKey(capture.sourceApp, capture.contextLabel, capture.rawText, capture.sourceRef)
                    runCatching { container.database.fingerprintDao().deleteByHash(fp) }
                }
                dao.requeue(capture.id)
            }
            Scheduler.enqueueExtraction(container.context)
            _state.update { s -> s.copy(message = "Reading it again - a task it finds appears under Confirm") }
            drop(item)
        }
    }

    /**
     * Turns a message into a maybe the user finishes: the whole message as
     * the quote, its first line as the title, ready to edit and add in the
     * Inbox. For when the AI got it wrong and reading again will not help.
     */
    fun makeTask(item: Item) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val capture = container.database.rawCaptureDao().byId(item.id) ?: return@withContext
                val text = capture.rawText.orEmpty().trim()
                val now = System.currentTimeMillis()
                container.database.reviewItemDao().insert(
                    ReviewItemEntity(
                        id = UUID.randomUUID().toString(),
                        title = titleFrom(text),
                        evidence = text.take(400),
                        reasoning = "You picked this message to make a task from.",
                        sourceText = text,
                        sourceType = capture.sourceType,
                        sourceRef = capture.sourceRef,
                        sourceLabel = capture.sourceLabel,
                        sourceApp = capture.sourceApp,
                        rawCaptureId = capture.id,
                        occurredAt = capture.occurredAt,
                        state = ReviewState.PENDING,
                        createdAt = now,
                    ),
                )
            }
            _state.update { it.copy(message = "Added to Confirm - edit it there if you need to") }
            drop(item)
        }
    }

    /** Puts a set-aside task on the list (through the funnel, as Add in the Inbox does). */
    fun addSetAside(item: ReviewItemEntity) {
        viewModelScope.launch {
            runCatching { container.taskRepository.acceptReviewItem(item.id) }
            _state.update { it.copy(message = "Added \"${item.title.take(40)}\"") }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun drop(item: Item) = _state.update { s ->
        s.copy(
            noTask = s.noTask - item,
            skipped = s.skipped - item,
            failed = s.failed - item,
        )
    }

    private fun waitingReason(c: RawCaptureEntity): String = when (c.state) {
        CaptureState.PENDING_TRANSCRIPTION -> "A call waiting to be transcribed"
        CaptureState.BUDGET_HELD -> "Held until the AI can be asked again"
        else -> if ((c.nextAttemptAt ?: 0L) > System.currentTimeMillis()) "Waiting for the chat to go quiet, or for the AI" else "Waiting its turn"
    }

    private fun RawCaptureEntity.toItem(reason: String) = Item(
        id = id,
        who = when {
            com.taskmind.core.ChatContext.isMine(contextLabel) -> "You to " + (sourceLabel?.substringBeforeLast(" - ")?.ifBlank { null } ?: "someone")
            else -> sourceLabel?.substringBeforeLast(" - ")?.ifBlank { null }
                ?: when (sourceType) {
                    SourceType.CALL -> "A call"
                    SourceType.EMAIL -> "An email"
                    else -> "A message"
                }
        },
        text = rawText?.trim()?.ifBlank { null } ?: partialText?.trim().orEmpty(),
        at = occurredAt,
        reason = reason,
        sourceType = sourceType,
    )

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000

        /** The message's first sentence, trimmed to a title's length. */
        fun titleFrom(text: String): String {
            val first = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            val sentence = first.split(Regex("(?<=[.!?])\\s")).firstOrNull()?.trim().orEmpty().ifBlank { first }
            return if (sentence.length <= 80) sentence.ifBlank { "Follow up on this message" } else sentence.take(77).trimEnd() + "..."
        }
    }
}
