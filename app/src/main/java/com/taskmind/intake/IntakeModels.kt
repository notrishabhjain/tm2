package com.taskmind.intake

import com.taskmind.core.LogLevel
import com.taskmind.core.Priority
import com.taskmind.core.SourceType

/**
 * The single input type of the intake funnel. Every source - notification,
 * call, clipboard, manual entry, an accepted review item - builds one of these
 * and hands it to [IntakeFunnel.submit]. Nothing else may create a task.
 */
data class TaskCandidate(
    val title: String,
    val evidence: String?,
    val priority: Priority = Priority.MEDIUM,
    val dueAtRaw: String? = null,
    val notes: String? = null,
    val confidence: Double? = null,
    val sourceType: SourceType,
    val sourceRef: String?,
    val sourceLabel: String? = null,
    val sourceApp: String? = null,
    val rawCaptureId: String? = null,
    val inferenceOrigin: String? = null,
    /** The text the evidence is checked against. Empty for MANUAL. */
    val sourceText: String = "",
    /**
     * When the message arrived or the call took place. Relative dates resolve
     * against this, not against now (spec 14.1).
     */
    val occurredAt: Long,
    val tags: List<String> = emptyList(),
    val projectId: String? = null,
    val reminderAt: Long? = null,
    val recurrenceRule: String? = null,
    val parentTaskId: String? = null,
    /** Model reasoning, carried to the review inbox so the user can judge it. */
    val reasoning: String? = null,
    /** The area to file it under (Work, Home...), or null. */
    val area: String? = null,
    /** Lands in the Inbox rather than straight on the list. */
    val inbox: Boolean = false,
    /** The day (IST day key) it is planned for, or null. */
    val plannedFor: String? = null,
    /**
     * A first read made on the phone (see QuickRead): the task is created,
     * but its capture is NOT marked read - the model reads it seconds later,
     * and its answer confirms this task or takes it back. Never sent to the
     * review inbox: a first read that is not sure enough is simply left to
     * the model.
     */
    val provisional: Boolean = false,
    /**
     * From a person or group the user marked as a priority (v1.37). Created
     * whenever it clears the review bar - never left as a silent maybe - and
     * alerted at once.
     */
    val priorityChat: Boolean = false,
    /**
     * Something already decided this is probably not a task - the second
     * check, or the model taking back the phone's first read - and why
     * (v1.41). It is not created, but it is not thrown away either: it is
     * kept where the user can see it and put it back (Inbox, Dropped).
     */
    val setAside: String? = null,
    /**
     * No "new task" notification (v1.43): the person just added it themselves
     * from the maybes, or the app moved a sure maybe to "To decide".
     */
    val silent: Boolean = false,
)

/** What the funnel decided to persist. Mapped to the Room entity by the sink. */
data class NewTask(
    val id: String,
    val title: String,
    val titleKey: String,
    val notes: String?,
    val dueAt: Long?,
    val priority: Priority,
    val projectId: String?,
    val tags: List<String>,
    val recurrenceRule: String?,
    val reminderAt: Long?,
    val parentTaskId: String?,
    val sourceType: SourceType,
    val sourceRef: String?,
    val sourceLabel: String?,
    val sourceApp: String?,
    val evidence: String?,
    val confidence: Double?,
    val inferenceOrigin: String?,
    val rawCaptureId: String?,
    val createdAt: Long,
    val area: String? = null,
    val inbox: Boolean = false,
    val plannedFor: String? = null,
)

/** A candidate the funnel was not confident enough to create outright. */
data class ReviewProposal(
    val id: String,
    val title: String,
    val notes: String?,
    val dueAt: Long?,
    val priority: Priority,
    val evidence: String?,
    val confidence: Double?,
    val reasoning: String?,
    val sourceText: String,
    val sourceType: SourceType,
    val sourceRef: String?,
    val sourceLabel: String?,
    val sourceApp: String?,
    val rawCaptureId: String?,
    val inferenceOrigin: String?,
    val occurredAt: Long,
    val createdAt: Long,
    val area: String? = null,
    /** Carried to the task if it is kept (v1.50): whose promise it is. */
    val tags: List<String> = emptyList(),
    /**
     * Kept but not asked about (v1.41): stored already dismissed, so it waits
     * under Inbox, Dropped, where it can be put back, instead of vanishing.
     */
    val dismissed: Boolean = false,
)

sealed interface IntakeResult {
    val summary: String

    data class Created(val taskId: String, val title: String) : IntakeResult {
        override val summary get() = "created"
    }

    data class Duplicate(val titleKey: String) : IntakeResult {
        override val summary get() = "duplicate"
    }

    data class SentToReview(val reviewId: String, val confidence: Double?) : IntakeResult {
        override val summary get() = "review"
    }

    data class Discarded(val reason: String) : IntakeResult {
        override val summary get() = "discarded"
    }

    data class Invalid(val reason: String) : IntakeResult {
        override val summary get() = "invalid"
    }
}

/**
 * Spec 14.2 and 13. Every threshold here is settings-tunable with a reset to
 * these defaults.
 */
data class FunnelConfig(
    val autoCreateThreshold: Double = 0.75,
    val reviewThreshold: Double = 0.40,
    val notificationTolerance: Double = 0.90,
    val clipboardTolerance: Double = 0.85,
    val callTolerance: Double = 0.75,
) {
    fun toleranceFor(sourceType: SourceType): Double = when (sourceType) {
        SourceType.NOTIFICATION -> notificationTolerance
        SourceType.CLIPBOARD -> clipboardTolerance
        // Typed text, like a paste: quoted accurately or not at all.
        SourceType.EMAIL -> clipboardTolerance
        SourceType.CALL -> callTolerance
        // A review item inherits its original source's text; be no stricter
        // than the loosest, because the user has already eyeballed it.
        SourceType.REVIEW -> callTolerance
        SourceType.MANUAL -> 0.0
    }

    companion object {
        val DEFAULT = FunnelConfig()
    }
}

// ---------------------------------------------------------------------------
// Ports. The funnel depends only on these, which is what makes it a pure
// function testable on a JVM with no Android runtime - and there is no local
// machine on which to test it any other way (spec 3).
// ---------------------------------------------------------------------------

interface TaskSink {
    /**
     * Inserts with OnConflictStrategy.IGNORE against the unique index on
     * (sourceType, sourceRef, titleKey).
     *
     * @return true if a row was written, false if the database already had it.
     */
    suspend fun insertIfAbsent(task: NewTask): Boolean
}

interface ReviewSink {
    suspend fun propose(proposal: ReviewProposal)
}

interface CaptureMarker {
    /** Called only AFTER a candidate has been persisted (failure mode 5). */
    suspend fun markProcessed(rawCaptureId: String)
}

interface FunnelLog {
    suspend fun log(stage: String, level: LogLevel, message: String, detail: String? = null)
}

/** What a task-created alert says beyond the title (v1.37). */
data class TaskAlert(
    /** Who it came from, as the chat shows them: "Priya", "Rahul in Vendors". */
    val from: String? = null,
    val dueAt: Long? = null,
    /** Their words, for the expanded notification. */
    val evidence: String? = null,
    /** From a priority person or group: alerts at once, heads-up. */
    val priority: Boolean = false,
    /** Somebody else owes this; the user only chases it (v1.38). */
    val waiting: Boolean = false,
    /** Waiting in the Inbox for the user's yes (v1.39): the alert offers "Add to list". */
    val inbox: Boolean = false,
    /** The model could not tell who does it (v1.39): the alert asks "Yours or theirs?". */
    val unclearOwner: Boolean = false,
    /** Where it was heard: "WhatsApp", "Call", "Email" (v1.39). */
    val source: String? = null,
    /** When it was said, for the notification's time (v1.39). */
    val at: Long? = null,
)

interface TaskCreatedNotifier {
    /** Spec 17.3: the only automatic notification with sound. */
    suspend fun onTaskCreated(taskId: String, title: String, alert: TaskAlert = TaskAlert())

    /**
     * Something landed in the review inbox.
     *
     * Previously silent, which made the inbox useless: an item arrived and the
     * only way to find out was to open the app and look, in an app whose whole
     * purpose is to notice things so you do not have to.
     */
    suspend fun onReviewProposed(reviewId: String, title: String)
}

interface IdGenerator {
    fun newId(): String
}

interface Clock {
    fun now(): Long
}
