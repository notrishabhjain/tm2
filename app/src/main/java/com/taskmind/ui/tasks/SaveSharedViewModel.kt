package com.taskmind.ui.tasks

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskmind.capture.ScreenshotReader
import com.taskmind.core.Priority
import com.taskmind.core.SharedItem
import com.taskmind.data.repo.SharedItemReader
import com.taskmind.di.AppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the "Save to TaskMind" sheet shows. */
data class SaveSharedState(
    val open: Boolean = false,
    /** A new share gets a new number, so its sheet starts clean even if the last was edited. */
    val session: Int = 0,
    /** What was shared, kept for handing on ("Find several tasks"). */
    val text: String = "",
    val prefill: EditorPrefill? = null,
    /** The picture or the model is still being read. */
    val reading: Boolean = false,
    /** One line under the heading: what is happening, or what to check. */
    val status: String? = null,
)

/**
 * Something shared into TaskMind from another app, on its way to being a
 * task (v1.47): shown at once as the rules read it, replaced by the model's
 * reading when that arrives (unless the person has already started editing),
 * and saved only when they say so.
 */
class SaveSharedViewModel(private val container: AppContainer) : ViewModel() {

    private val reader = SharedItemReader(container)

    private val _state = MutableStateFlow(SaveSharedState())
    val state: StateFlow<SaveSharedState> = _state.asStateFlow()

    private var job: Job? = null
    private var version = 0
    private var session = 0

    /** Shared text: the rules' draft now, the model's a moment later. */
    fun start(text: String) {
        job?.cancel()
        session++
        job = viewModelScope.launch { process(text) }
    }

    /** Shared pictures: read the words on the phone first, then as text. */
    fun startImages(context: Context, uris: List<Uri>) {
        job?.cancel()
        session++
        _state.value = SaveSharedState(open = true, session = session, reading = true, status = "Reading the picture...")
        job = viewModelScope.launch {
            val text = runCatching { ScreenshotReader.read(context, uris) }.getOrDefault("")
            if (text.isBlank()) {
                _state.value = SaveSharedState(
                    open = true,
                    session = session,
                    status = "No words could be read in that picture. You can still type the task.",
                )
            } else {
                process(text)
            }
        }
    }

    fun close() {
        job?.cancel()
        _state.value = SaveSharedState()
    }

    private suspend fun process(raw: String) {
        val text = raw.trim().take(SharedItem.MAX_CHARS)
        if (text.isBlank()) return
        val areas = container.settingsRepository.current().areas
        val duplicate = alreadySaved(text)
        val quick = SharedItem.fallback(text, System.currentTimeMillis(), areas)
        publish(text, quick, reading = true, status = statusOf("Reading it...", duplicate))

        val result = reader.read(text, areas)
        // Rules only: nothing new to show, unless there is something to say.
        if (!result.usedModel) {
            _state.value = _state.value.copy(reading = false, status = statusOf(result.note, duplicate))
            return
        }
        publish(text, result.draft, reading = false, status = statusOf(null, duplicate))
    }

    private fun publish(text: String, draft: SharedItem.Draft, reading: Boolean, status: String?) {
        _state.value = SaveSharedState(
            open = true,
            session = session,
            text = text,
            prefill = EditorPrefill(
                title = draft.title,
                notes = draft.notes.orEmpty(),
                tags = draft.tags,
                dueAt = draft.dueAt,
                area = draft.area,
                priority = draft.priority,
                version = ++version,
            ),
            reading = reading,
            status = status,
        )
    }

    private fun statusOf(note: String?, duplicate: Boolean): String? = when {
        duplicate && note != null -> "You already have a task with this link. $note"
        duplicate -> "You already have a task with this link."
        else -> note
    }

    /** Whether an open task already holds the first link shared. */
    private suspend fun alreadySaved(text: String): Boolean {
        val link = SharedItem.links(text).firstOrNull() ?: return false
        return runCatching { container.database.taskDao().countOpenWithLink(link) > 0 }.getOrDefault(false)
    }
}

/** What a new task starts with: a share, read into a draft, or nothing. */
data class EditorPrefill(
    val title: String = "",
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val dueAt: Long? = null,
    val area: String? = null,
    val priority: Priority = Priority.MEDIUM,
    /** Bumped when a better reading arrives; it replaces only what the person has not touched. */
    val version: Int = 0,
)
