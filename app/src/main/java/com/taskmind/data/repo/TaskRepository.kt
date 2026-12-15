package com.taskmind.data.repo

import com.taskmind.core.Feedback
import com.taskmind.core.LogLevel
import com.taskmind.core.Priority
import com.taskmind.core.Recurrence
import com.taskmind.core.ReviewState
import com.taskmind.core.SmartReminder
import com.taskmind.core.SourceType
import com.taskmind.core.Stage
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.dao.CallRecordDao
import com.taskmind.data.db.dao.ProjectDao
import com.taskmind.data.db.dao.RawCaptureDao
import com.taskmind.data.db.dao.ReviewItemDao
import com.taskmind.data.db.dao.TagDao
import com.taskmind.data.db.dao.TaskDao
import com.taskmind.data.db.entity.ProjectEntity
import com.taskmind.data.db.entity.TagEntity
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.intake.IntakeFunnel
import com.taskmind.intake.IntakeResult
import com.taskmind.intake.TaskCandidate
import com.taskmind.tagging.AutoTagger
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * The task manager (spec 16). Creation always goes through the intake funnel;
 * everything else - edits, completion, archiving - operates on rows that
 * already exist and is safe to do directly.
 */
class TaskRepository(
    private val taskDao: TaskDao,
    private val reviewItemDao: ReviewItemDao,
    private val projectDao: ProjectDao,
    private val tagDao: TagDao,
    private val rawCaptureDao: RawCaptureDao,
    private val callRecordDao: CallRecordDao,
    private val funnel: IntakeFunnel,
    private val logger: ActivityLogger,
    /** Where kept and dropped captures are recorded; null records nothing. */
    private val learning: LearningStore? = null,
    /**
     * Told when a task is settled - done, deleted, not mine, or taken out of
     * the Inbox - so a notification about it does not linger in the shade
     * after it was dealt with in the app (v1.39).
     */
    private val onSettled: (taskId: String) -> Unit = {},
) {

    private fun settled(id: String) {
        runCatching { onSettled(id) }
    }

    // ------------------------------------------------------------ feedback

    /**
     * Notes what the user did with a captured task or a digest item, and who
     * it came from. Typed tasks teach nothing about senders and are skipped.
     * Never allowed to break the action it records.
     */
    private suspend fun learn(kind: Feedback.Kind?, sourceType: SourceType, sourceLabel: String?) {
        val store = learning ?: return
        if (kind == null || sourceType == SourceType.MANUAL) return
        runCatching {
            val parsed = AutoTagger.parseLabel(sourceType, sourceLabel)
            store.record(Feedback.Event(System.currentTimeMillis(), kind, parsed.person, parsed.group))
        }
    }

    private suspend fun learnTask(id: String, kind: (TaskEntity) -> Feedback.Kind?) {
        val task = taskDao.byId(id) ?: return
        learn(kind(task), task.sourceType, task.sourceLabel)
    }

    /** The task was somebody else's: deleted, and remembered as the strongest "no". */
    suspend fun notMine(id: String) {
        learnTask(id) { Feedback.Kind.NOT_MINE }
        taskDao.setStatus(id, TaskStatus.DELETED, null, System.currentTimeMillis())
        settled(id)
    }

    /**
     * The user said whose a task is (v1.39), from a notification or the task
     * screen. Theirs: it becomes a Waiting on task titled for them ("Priya to
     * send the quote"). Mine: the other way round. Either way it leaves the
     * Inbox - saying whose it is was the decision the Inbox was waiting for.
     */
    suspend fun setOwner(id: String, mine: Boolean) {
        val task = taskDao.byId(id) ?: return
        val parsed = AutoTagger.parseLabel(task.sourceType, task.sourceLabel)
        val person = parsed.person.takeIf { parsed.group == null }
        val others = task.tags.filterNot { it.equals(com.taskmind.core.WaitingOn.TAG, ignoreCase = true) }
        update(
            task.copy(
                title = if (mine) {
                    com.taskmind.core.Ownership.mineTitle(task.title, person)
                } else {
                    com.taskmind.core.Ownership.waitingTitle(task.title, person)
                },
                tags = if (mine) others else others + com.taskmind.core.WaitingOn.TAG,
                notes = com.taskmind.core.Ownership.settledNotes(task.notes),
                inbox = false,
            ),
        )
        logger.write(Stage.FUNNEL, LogLevel.INFO, if (mine) "owner set to the user" else "owner set to the other person", task.title)
        settled(id)
    }

    // ----------------------------------------------------------- observation

    fun observeTasks(): Flow<List<TaskEntity>> = taskDao.observeAll()
    fun observeTask(id: String): Flow<TaskEntity?> = taskDao.observeById(id)
    fun observeSubTasks(parentId: String): Flow<List<TaskEntity>> = taskDao.observeSubTasks(parentId)
    fun observeProjects(): Flow<List<ProjectEntity>> = projectDao.observeAll()
    fun observeTags(): Flow<List<TagEntity>> = tagDao.observeAll()
    fun observePendingReview() = reviewItemDao.observePending()

    /** Capped: this is a "did the app get that one wrong" list, not an archive. */
    fun observeDismissedReview(limit: Int = 50) = reviewItemDao.observeDismissed(limit)

    /** Puts an auto-dismissed candidate back in the queue. */
    suspend fun restoreReviewItem(id: String) {
        reviewItemDao.setState(id, ReviewState.PENDING)
    }

    /**
     * Dismisses every pending candidate older than [before], and says how many.
     *
     * The retention worker and the button on the review screen both come here
     * rather than each running their own query. They did not, briefly, and two
     * copies of "what counts as stale" is exactly the kind of thing that drifts
     * the first time one side is changed.
     *
     * Dismissed, never deleted: the Dismissed tab can hand any of them back.
     */
    suspend fun dismissStaleReviewItems(before: Long): Int {
        val count = reviewItemDao.countPendingOlderThan(before)
        if (count > 0) reviewItemDao.expirePending(before)
        return count
    }

    fun observePendingReviewCount() = reviewItemDao.observePendingCount()
    fun observeCalls(limit: Int = 100) = callRecordDao.observeRecent(limit)

    suspend fun byId(id: String): TaskEntity? = taskDao.byId(id)

    // -------------------------------------------------------------- creation

    /**
     * Manual entry. Goes through the funnel like every other source - that is
     * the point of spec 5, and `IntakeFunnelTest` asserts all five sources
     * converge here.
     */
    suspend fun createManualTask(
        title: String,
        notes: String? = null,
        dueAt: Long? = null,
        priority: Priority = Priority.MEDIUM,
        projectId: String? = null,
        tags: List<String> = emptyList(),
        reminderAt: Long? = null,
        recurrenceRule: String? = null,
        parentTaskId: String? = null,
        area: String? = null,
        plannedFor: String? = null,
    ): IntakeResult {
        tags.forEach { tagDao.insert(TagEntity(it, System.currentTimeMillis())) }
        return funnel.submit(
            TaskCandidate(
                title = title,
                evidence = null,
                priority = priority,
                dueAtRaw = null,
                notes = notes,
                confidence = null,
                sourceType = SourceType.MANUAL,
                sourceRef = null,
                sourceLabel = null,
                sourceApp = null,
                rawCaptureId = null,
                inferenceOrigin = "manual",
                sourceText = "",
                occurredAt = System.currentTimeMillis(),
                tags = tags,
                projectId = projectId,
                reminderAt = reminderAt,
                recurrenceRule = recurrenceRule,
                parentTaskId = parentTaskId,
                area = area,
                plannedFor = plannedFor,
            ),
        ).also { result ->
            // A manual task has no dueAtRaw string, so set the date afterwards.
            if (result is IntakeResult.Created && dueAt != null) {
                taskDao.setDueAt(result.taskId, dueAt, System.currentTimeMillis())
            }
        }
    }

    // ------------------------------------------------------- inbox and today

    /** Where an Inbox item goes when the user decides. */
    enum class Triage { TODAY, LATER, DROP }

    /**
     * The user's decision on a captured task in the Inbox. Today plans it for
     * today; Later keeps it on the list unplanned; Drop deletes it, and counts
     * as a "no" for the rule ideas when it comes within a day.
     */
    suspend fun triage(id: String, choice: Triage, todayKey: String) {
        when (choice) {
            Triage.DROP -> delete(id)
            Triage.TODAY, Triage.LATER -> {
                val task = taskDao.byId(id) ?: return
                update(task.copy(inbox = false, plannedFor = if (choice == Triage.TODAY) todayKey else task.plannedFor))
            }
        }
        settled(id)
    }

    /** Puts tasks on (or, with null, takes them off) a day's Today list. */
    suspend fun plan(ids: List<String>, dayKey: String?) {
        ids.forEach { id ->
            val task = taskDao.byId(id) ?: return@forEach
            update(task.copy(plannedFor = dayKey, inbox = false))
        }
    }

    suspend fun setArea(id: String, area: String?) {
        val task = taskDao.byId(id) ?: return
        update(task.copy(area = area))
    }

    // -------------------------------------------------------------- mutation

    suspend fun update(task: TaskEntity) {
        taskDao.update(task.copy(updatedAt = System.currentTimeMillis()))
    }

    /**
     * Completing a recurring task creates its next instance from the rule
     * (spec 16), through the funnel like everything else.
     */
    suspend fun complete(id: String): String? {
        val now = System.currentTimeMillis()
        val task = taskDao.byId(id) ?: return null
        taskDao.setStatus(id, TaskStatus.COMPLETED, now, now)
        settled(id)
        if (task.status == TaskStatus.ACTIVE) learn(Feedback.Kind.COMPLETED, task.sourceType, task.sourceLabel)

        val rule = task.recurrenceRule
        if (!Recurrence.isValid(rule)) return null

        val nextDue = Recurrence.next(rule, task.dueAt ?: now) ?: return null
        val result = funnel.submit(
            TaskCandidate(
                title = task.title,
                // A recurring instance is not a fresh claim about a source
                // text - it is the user's own repetition of a task they already
                // accepted. It is submitted as MANUAL so that it skips the
                // evidence check and so that the unique index does not read it
                // as a duplicate of the instance just completed. The original
                // label and evidence are carried for provenance display.
                evidence = task.evidence,
                priority = task.priority,
                dueAtRaw = null,
                notes = task.notes,
                confidence = null,
                sourceType = SourceType.MANUAL,
                sourceRef = null,
                sourceLabel = task.sourceLabel,
                sourceApp = task.sourceApp,
                rawCaptureId = null,
                inferenceOrigin = "recurrence:$rule",
                sourceText = "",
                occurredAt = now,
                tags = task.tags,
                projectId = task.projectId,
                area = task.area,
                recurrenceRule = rule,
                parentTaskId = task.parentTaskId,
            ),
        )
        val newId = (result as? IntakeResult.Created)?.taskId
        if (newId != null) {
            taskDao.setDueAt(newId, nextDue, now)
            if (task.reminderAt != null && task.dueAt != null) {
                taskDao.setReminder(newId, nextDue - (task.dueAt - task.reminderAt), now)
            }
            logger.write(Stage.SYSTEM, LogLevel.INFO, "recurring task rolled forward", task.title)
        }
        return newId
    }

    suspend fun reopen(id: String) {
        val now = System.currentTimeMillis()
        taskDao.setStatus(id, TaskStatus.ACTIVE, null, now)
    }

    suspend fun archive(id: String) {
        taskDao.setStatus(id, TaskStatus.ARCHIVED, null, System.currentTimeMillis())
    }

    suspend fun unarchive(id: String) = reopen(id)

    /** Soft delete: recoverable until the user empties it (spec 16). */
    suspend fun delete(id: String) {
        val now = System.currentTimeMillis()
        learnTask(id) { if (it.status == TaskStatus.ACTIVE) Feedback.forDelete(it.createdAt, now) else null }
        taskDao.setStatus(id, TaskStatus.DELETED, null, now)
        settled(id)
    }

    suspend fun restore(id: String) = reopen(id)

    suspend fun bulkSetStatus(ids: List<String>, status: TaskStatus) {
        val now = System.currentTimeMillis()
        ids.forEach { id ->
            learnTask(id) {
                when {
                    it.status != TaskStatus.ACTIVE -> null
                    status == TaskStatus.COMPLETED -> Feedback.Kind.COMPLETED
                    status == TaskStatus.DELETED -> Feedback.forDelete(it.createdAt, now)
                    else -> null
                }
            }
        }
        taskDao.setStatusBulk(ids, status, if (status == TaskStatus.COMPLETED) now else null, now)
    }

    suspend fun bulkSetPriority(ids: List<String>, priority: Priority) {
        taskDao.setPriorityBulk(ids, priority.name, System.currentTimeMillis())
    }

    suspend fun setReminder(id: String, reminderAt: Long?) {
        taskDao.setReminder(id, reminderAt, System.currentTimeMillis())
    }

    suspend fun setDueAt(id: String, dueAt: Long?) {
        taskDao.setDueAt(id, dueAt, System.currentTimeMillis())
    }

    /**
     * Empties the soft-delete bin. `allForExport` deliberately excludes DELETED
     * rows, so this needs its own query - filtering that list for deleted tasks
     * would always have found nothing.
     */
    suspend fun purgeDeleted() {
        val deleted = taskDao.deletedIds()
        if (deleted.isNotEmpty()) taskDao.hardDelete(deleted)
    }

    // ------------------------------------------------------------ projects

    suspend fun createProject(name: String): String {
        val id = UUID.randomUUID().toString()
        projectDao.upsert(ProjectEntity(id = id, name = name.trim(), createdAt = System.currentTimeMillis()))
        return id
    }

    suspend fun deleteProject(id: String) = projectDao.delete(id)

    suspend fun createTag(name: String) {
        tagDao.insert(TagEntity(name.trim(), System.currentTimeMillis()))
    }

    // -------------------------------------------------------- review inbox

    /**
     * Spec 14.2: accepting a review item calls IntakeFunnel.submit() with
     * sourceType = REVIEW. It does NOT insert directly.
     */
    /**
     * Turns a review item into a task, optionally as corrected by the person.
     *
     * [edited] carries their title, due date and reminder when they changed
     * them before accepting; null accepts the item exactly as proposed.
     */
    suspend fun acceptReviewItem(id: String, edited: ReviewEdit? = null): IntakeResult? =
        settleReviewItem(id, edited, waitForYes = false)

    /**
     * Turns a maybe into a task (v1.43 rewrite of the accept path).
     *
     * [waitForYes] puts it under "To decide" instead of straight on the list:
     * used when the app, not the person, promotes a maybe that is above the
     * auto-create bar (see [promoteSureMaybes]).
     *
     * WHY THIS CHANGED. Up to 1.42 "Add" ran the maybe through the funnel's quote
     * check and confidence gate again. A maybe that was one because its quote
     * could not be found failed the check again and came back as a NEW maybe:
     * the same items, over and over, and never a task. The item was marked
     * accepted whatever happened. Now a REVIEW candidate is the person's own
     * yes (the funnel skips both checks for it), the item is only marked
     * accepted once a task exists, and a task the unique index already holds
     * is brought back rather than silently refused.
     */
    private suspend fun settleReviewItem(id: String, edited: ReviewEdit?, waitForYes: Boolean): IntakeResult? {
        val item = reviewItemDao.byId(id) ?: return null
        val dueAt = if (edited != null) edited.dueAt else item.dueAt
        // The due date is applied after creation (below), so the funnel never
        // sees it and cannot give the task its automatic reminder. It is
        // worked out here instead.
        val reminderAt = if (edited != null) edited.reminderAt else SmartReminder.forDue(dueAt, System.currentTimeMillis())
        // Dedup needs a source; an item kept without one gets its own.
        val sourceRef = item.sourceRef?.takeIf { it.isNotBlank() } ?: "review:${item.id}"
        val result = funnel.submit(
            TaskCandidate(
                title = edited?.title?.takeIf { it.isNotBlank() } ?: item.title,
                evidence = item.evidence,
                priority = item.priority,
                dueAtRaw = null,
                notes = item.notes,
                // The user has looked at the source text and said yes. That is
                // a stronger signal than any model confidence. A promotion
                // keeps the model's own figure.
                confidence = if (waitForYes) item.confidence else 1.0,
                sourceType = SourceType.REVIEW,
                sourceRef = sourceRef,
                sourceLabel = item.sourceLabel,
                sourceApp = item.sourceApp,
                rawCaptureId = item.rawCaptureId,
                inferenceOrigin = item.inferenceOrigin,
                sourceText = item.sourceText,
                occurredAt = item.occurredAt,
                reminderAt = reminderAt,
                area = item.area,
                inbox = waitForYes,
                silent = true,
            ),
        )
        val taskId = when (result) {
            is IntakeResult.Created -> result.taskId
            // Already there - accepted before, perhaps deleted since. The
            // person said yes, so it is put back on the list.
            // A promotion never brings back a task the person deleted.
            is IntakeResult.Duplicate -> taskDao.byKey(SourceType.REVIEW, sourceRef, result.titleKey)?.let { existing ->
                if (!waitForYes && (existing.status != TaskStatus.ACTIVE || existing.inbox)) {
                    update(existing.copy(status = TaskStatus.ACTIVE, completedAt = null, inbox = false))
                }
                existing.id
            }
            else -> null
        }
        if (taskId == null) {
            // Nothing was made (an empty or overlong title): the maybe stays
            // where it is, rather than vanishing as "accepted".
            logger.write(Stage.FUNNEL, LogLevel.WARN, "maybe not added: ${result.summary}", item.title)
            return result
        }
        dueAt?.let { taskDao.setDueAt(taskId, it, System.currentTimeMillis()) }
        reviewItemDao.setState(id, ReviewState.ACCEPTED)
        reviewItemDao.settleCopies(id, sourceRef, item.title)
        if (!waitForYes) learn(Feedback.Kind.KEPT, item.sourceType, item.sourceLabel)
        return result
    }

    /**
     * Maybes at or above the auto-create bar become tasks under "To decide"
     * (v1.43). Settings says a task this sure is created; until 1.43 a maybe
     * could carry "100% sure" and still wait, because its quote could not be
     * placed. Run when Today or the Inbox opens and by the daily maintenance.
     * Returns how many were promoted.
     */
    suspend fun promoteSureMaybes(autoCreateThreshold: Double): Int {
        var promoted = 0
        for (item in reviewItemDao.pendingAtLeast(autoCreateThreshold)) {
            val r = runCatching { settleReviewItem(item.id, null, waitForYes = true) }.getOrNull()
            if (r is IntakeResult.Created || r is IntakeResult.Duplicate) promoted++
        }
        if (promoted > 0) logger.write(Stage.FUNNEL, LogLevel.INFO, "promoted $promoted sure maybes to To decide", null)
        return promoted
    }

    suspend fun dismissReviewItem(id: String) {
        reviewItemDao.byId(id)?.takeIf { it.state == ReviewState.PENDING }?.let {
            learn(Feedback.Kind.DISMISSED, it.sourceType, it.sourceLabel)
        }
        reviewItemDao.setState(id, ReviewState.DISMISSED)
        logger.write(Stage.FUNNEL, LogLevel.INFO, "review item dismissed", id)
    }

    // -------------------------------------------------------------- context

    suspend fun rawCaptureFor(task: TaskEntity) = task.rawCaptureId?.let { rawCaptureDao.byId(it) }

    suspend fun allForExport(): List<TaskEntity> = taskDao.allForExport()

    suspend fun totalTasks(): Int = taskDao.total()
}

/** What the person changed on a review item before accepting it. */
data class ReviewEdit(val title: String, val dueAt: Long?, val reminderAt: Long?)
