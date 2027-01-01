package com.taskmind.ui.review

import com.taskmind.data.repo.ReviewEdit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskmind.core.DateResolver
import com.taskmind.core.FollowUp
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.entity.ReviewItemEntity
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.data.repo.TaskRepository
import kotlinx.coroutines.flow.map
import com.taskmind.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Spec 16: the review inbox shows the source text with one-tap accept/dismiss
 * and a visible confidence figure. Nothing here has been written to the task
 * list yet - that is the whole point of the middle confidence band.
 */
private const val DAY_MILLIS = 24L * 60 * 60 * 1000

class ReviewViewModel(private val container: AppContainer) : ViewModel() {

    init {
        // The badge means "there is something you have not seen". Opening the
        // screen is seeing it, so the count resets here rather than growing
        // forever across sessions.
        container.notifier.clearReviewNotice()
        // v1.43: a maybe at or above the auto-create bar in Settings is a
        // task, waiting under "To decide" - not a maybe that never leaves.
        viewModelScope.launch {
            runCatching {
                container.taskRepository.promoteSureMaybes(container.settingsRepository.current().autoCreateThreshold)
            }
        }
    }

    val items: StateFlow<List<ReviewItemEntity>> = container.taskRepository.observePendingReview()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Captured tasks waiting for a decision, newest first. */
    val newTasks: StateFlow<List<TaskEntity>> = container.taskRepository.observeTasks()
        .map { all ->
            all.filter { it.inbox && it.status == TaskStatus.ACTIVE && it.parentTaskId == null }
                .sortedByDescending { it.createdAt }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Open tasks a later message suggests are finished (v1.55): asked about
     * here, never closed on the app's own word.
     */
    val maybeDone: StateFlow<List<TaskEntity>> = container.taskRepository.observeTasks()
        .map { all ->
            all.filter {
                !it.inbox && it.status == TaskStatus.ACTIVE && it.parentTaskId == null && FollowUp.MAYBE_DONE_TAG in it.tags
            }.sortedByDescending { it.updatedAt }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The task just marked done from here, so it can be put back. */
    private val _justDone = MutableStateFlow<TaskEntity?>(null)
    val justDone: StateFlow<TaskEntity?> = _justDone.asStateFlow()

    fun markDone(task: TaskEntity) {
        viewModelScope.launch {
            container.taskRepository.complete(task.id)
            _justDone.value = task
        }
    }

    fun undoDone(task: TaskEntity) {
        _justDone.value = null
        viewModelScope.launch { container.taskRepository.reopen(task.id) }
    }

    fun clearJustDone() {
        _justDone.value = null
    }

    fun stillOpen(task: TaskEntity) {
        viewModelScope.launch {
            val now = container.taskRepository.byId(task.id) ?: return@launch
            container.taskRepository.update(now.copy(tags = now.tags - FollowUp.MAYBE_DONE_TAG))
            _message.value = "Kept open"
        }
    }

    /** Today, Later or Drop for one captured task. */
    fun triage(task: TaskEntity, choice: TaskRepository.Triage) {
        viewModelScope.launch {
            container.taskRepository.triage(task.id, choice, DateResolver.dayKey(System.currentTimeMillis()))
            _message.value = when (choice) {
                TaskRepository.Triage.TODAY -> "Added to Today"
                TaskRepository.Triage.LATER -> "Added to your tasks"
                TaskRepository.Triage.DROP -> "Dropped"
            }
        }
    }

    /** Whose it is (v1.39): it leaves the Inbox either way, as a task of yours or one you chase. */
    fun setOwner(task: TaskEntity, mine: Boolean) {
        viewModelScope.launch {
            container.taskRepository.setOwner(task.id, mine)
            _message.value = if (mine) "Yours - on your list" else "Theirs - under Waiting"
        }
    }

    /** Keeps every new item, unplanned: the inbox is cleared, nothing is lost. */
    fun keepAllForLater() {
        viewModelScope.launch {
            val ids = newTasks.value.map { it.id }
            val today = DateResolver.dayKey(System.currentTimeMillis())
            ids.forEach { container.taskRepository.triage(it, TaskRepository.Triage.LATER, today) }
            _message.value = if (ids.size == 1) "Kept 1 for later" else "Kept ${ids.size} for later"
        }
    }

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /**
     * How many waiting candidates are already past the expiry window, and what
     * that window is.
     *
     * Derived from the list on screen rather than from a second query, so the
     * banner and the rows can never disagree - and so it updates the moment you
     * accept or dismiss one of them.
     *
     * The clock is read on each emission. That makes the count go stale if the
     * screen is left open past midnight, which matters not at all: the button
     * recomputes the cutoff when it is pressed.
     */
    val stale: StateFlow<Stale> = combine(
        items,
        container.settingsRepository.settings,
    ) { pending, settings ->
        val days = settings.reviewExpiryDays
        if (days <= 0) {
            Stale(0, 0)
        } else {
            val cutoff = System.currentTimeMillis() - days * DAY_MILLIS
            Stale(pending.count { it.createdAt < cutoff }, days)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Stale(0, 0))

    data class Stale(val count: Int, val days: Int)

    fun accept(item: ReviewItemEntity) {
        viewModelScope.launch {
            val result = container.taskRepository.acceptReviewItem(item.id)
            _message.value = addedMessage(result, item.title)
        }
    }

    /** Accepts the item with the person's corrections. */
    fun acceptEdited(item: ReviewItemEntity, edit: ReviewEdit) {
        viewModelScope.launch {
            val result = container.taskRepository.acceptReviewItem(item.id, edit)
            _message.value = addedMessage(result, edit.title)
        }
    }

    /** Says what really happened (v1.43), not "Added" whatever the outcome. */
    private fun addedMessage(result: com.taskmind.intake.IntakeResult?, title: String): String = when (result) {
        is com.taskmind.intake.IntakeResult.Created -> "Added \"${title.take(40)}\" to your list"
        is com.taskmind.intake.IntakeResult.Duplicate -> "\"${title.take(40)}\" is on your list"
        null -> "That one was already handled"
        else -> "Could not add it: ${result?.summary ?: "unknown reason"}"
    }

    fun dismiss(item: ReviewItemEntity) {
        viewModelScope.launch {
            container.taskRepository.dismissReviewItem(item.id)
            _message.value = "Dismissed"
        }
    }

    /**
     * Clears everything past the window now, rather than waiting for the
     * retention worker's next run.
     *
     * The cutoff is recomputed here from the current clock, so this never acts
     * on a number the screen worked out an hour ago.
     */
    fun clearStale() {
        viewModelScope.launch {
            val days = container.settingsRepository.current().reviewExpiryDays
            if (days <= 0) return@launch
            val cutoff = System.currentTimeMillis() - days * DAY_MILLIS
            val count = container.taskRepository.dismissStaleReviewItems(cutoff)
            _message.value = when (count) {
                0 -> "Nothing was past $days days"
                1 -> "Dismissed 1 item - it is under More, Skipped and dropped"
                else -> "Dismissed $count items - they are under More, Skipped and dropped"
            }
        }
    }

    /**
     * The digest's last step: after keeping the few worth keeping, everything
     * else goes in one tap. Dismissed, not deleted - each one can be put back
     * from Skipped and dropped.
     */
    fun dropTheRest() {
        viewModelScope.launch {
            val count = container.taskRepository.dismissStaleReviewItems(System.currentTimeMillis() + 1)
            _message.value = when (count) {
                0 -> "Nothing left to drop"
                1 -> "Dropped 1 - it is under More, Skipped and dropped"
                else -> "Dropped $count - they are under More, Skipped and dropped"
            }
        }
    }

    fun say(text: String) {
        _message.value = text
    }

    fun clearMessage() {
        _message.value = null
    }
}
