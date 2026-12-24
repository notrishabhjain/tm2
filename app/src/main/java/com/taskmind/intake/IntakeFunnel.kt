package com.taskmind.intake

import com.taskmind.core.DateResolver
import com.taskmind.core.EvidenceMatcher
import com.taskmind.core.LogLevel
import com.taskmind.core.Normalize
import com.taskmind.core.SmartReminder
import com.taskmind.core.SourceType
import com.taskmind.core.Stage

/**
 * THE most important architectural rule in this codebase (spec 5, spec 7).
 *
 * [submit] is the only code in the app that creates a task. Manual entry,
 * notification capture, call extraction, clipboard import and review-accept all
 * converge here. In the prior implementation the call path bypassed the funnel
 * and wrote to a different table: calls were processed correctly for weeks and
 * produced zero visible tasks, because each path looked fine in isolation.
 *
 * Two things keep that from happening again:
 *  - the funnel owns the only [TaskSink] in the app, and
 *  - `ArchitectureTest` fails the build if any file other than this one calls a
 *    task-insert method.
 *
 * Steps, in order (spec 7):
 *   validate -> evidence check -> normalise -> confidence gate -> dedup ->
 *   persist -> mark capture -> notify -> log
 */
class IntakeFunnel(
    private val taskSink: TaskSink,
    private val reviewSink: ReviewSink,
    private val captureMarker: CaptureMarker,
    private val log: FunnelLog,
    private val notifier: TaskCreatedNotifier,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val configProvider: suspend () -> FunnelConfig,
) {

    suspend fun submit(candidate: TaskCandidate): IntakeResult {
        val config = configProvider()
        val result = runFunnel(candidate, config)

        // Step 8: log the outcome regardless of which branch was taken.
        val level = when (result) {
            is IntakeResult.Created -> LogLevel.INFO
            is IntakeResult.SentToReview -> LogLevel.INFO
            is IntakeResult.Duplicate -> LogLevel.DEBUG
            is IntakeResult.Discarded -> LogLevel.DEBUG
            is IntakeResult.Invalid -> LogLevel.WARN
        }
        log.log(
            stage = Stage.FUNNEL,
            level = level,
            message = "${candidate.sourceType} -> ${result.summary}",
            detail = describe(candidate, result),
        )
        return result
    }

    private suspend fun runFunnel(candidate: TaskCandidate, config: FunnelConfig): IntakeResult {
        // Set when the quote could not be located. Such a candidate is never
        // put straight on the list: it waits under "To decide", flagged (v1.43).
        var unverifiedEvidence = false
        // Typed by the person, or a maybe they said yes to (v1.43). Their yes
        // is the check: no quote matching, no confidence gate. Before 1.43 a
        // maybe whose quote could not be placed went through both again on
        // "Add" and came straight back as a new maybe - the same ones, over
        // and over, and never a task.
        val userConfirmed = candidate.sourceType == SourceType.MANUAL || candidate.sourceType == SourceType.REVIEW
        // ---- 1. Validate -------------------------------------------------
        val rawTitle = candidate.title.trim()
        if (rawTitle.isBlank()) {
            return IntakeResult.Invalid("title blank after trim")
        }
        if (rawTitle.length > MAX_TITLE_CHARS) {
            // Spec 7.1 truncates for display at 60 but stores the full title;
            // beyond 200 the model has produced prose, not a task.
            return IntakeResult.Invalid("title longer than $MAX_TITLE_CHARS chars")
        }
        val confidence = candidate.confidence
        if (confidence != null && (confidence.isNaN() || confidence < 0.0 || confidence > 1.0)) {
            return IntakeResult.Invalid("confidence out of range: $confidence")
        }
        if (candidate.sourceType != SourceType.MANUAL && candidate.sourceRef.isNullOrBlank()) {
            // Without a sourceRef the unique index cannot dedup this source.
            return IntakeResult.Invalid("sourceRef missing for ${candidate.sourceType}")
        }

        // ---- 2. Evidence check (spec 13) ---------------------------------
        if (!userConfirmed) {
            val tolerance = config.toleranceFor(candidate.sourceType)
            val match = EvidenceMatcher.match(candidate.evidence, candidate.sourceText, tolerance)
            if (!match.matched) {
                log.log(
                    stage = Stage.FUNNEL,
                    level = LogLevel.WARN,
                    message = "evidence check failed (${match.reason})",
                    detail = "title=$rawTitle\nevidence=${candidate.evidence}\nsource=${candidate.sourceText.take(600)}",
                )
                // Review, not silent deletion.
                //
                // The grounding rule exists so the app cannot invent a task
                // behind your back, and it still holds: an unverified quote
                // NEVER auto-creates. But dropping it outright meant a real
                // commitment could vanish with no trace the user would ever
                // see, which is the complaint that prompted this. A quote the
                // matcher could not place is exactly the case a human decides
                // in two seconds, so it goes to them, labelled.
                unverifiedEvidence = true
            }
        }

        // ---- 3. Normalise ------------------------------------------------
        // What you typed or approved by hand is left exactly as written; what the
        // app captured is kept short enough to read at a glance.
        val title = if (userConfirmed) Normalize.tidyTitle(rawTitle) else com.taskmind.core.TaskTitle.tidy(rawTitle)
        if (title.isBlank()) return IntakeResult.Invalid("title blank after normalisation")
        val titleKey = Normalize.titleKey(title)

        val resolved = DateResolver.resolve(candidate.dueAtRaw, candidate.occurredAt)
        // A heading cut short keeps its whole wording in the notes: nothing the
        // model wrote is lost to the "…".
        val fullTitle = rawTitle.trim().takeIf { !userConfirmed && title.endsWith("\u2026") && it.length > title.length }
        val notes = mergeNotes(
            listOfNotNull(fullTitle, candidate.notes?.takeIf { it.isNotBlank() }).joinToString("\n").ifBlank { null },
            resolved.noteSuffix,
        )

        // ---- 4. Confidence gate (spec 14.2) ------------------------------
        val now = clock.now()
        // Already judged probably-not-a-task upstream (v1.41): kept, not created.
        candidate.setAside?.let { why ->
            setAside(candidate, title, notes, resolved.dueAt, confidence, now, why)
            return IntakeResult.Discarded("set aside: $why")
        }
        var inbox = candidate.inbox
        var finalNotes = notes
        if (!userConfirmed) {
            // A missing or unparseable confidence is uncertain, never certain.
            val effective = confidence
            // A priority chat (v1.37): whatever the model called a task is
            // created if it is anywhere near the bar, and kept for review
            // otherwise - never left waiting as a quiet maybe or dropped.
            if (candidate.priorityChat && !unverifiedEvidence) {
                if (effective != null && effective < config.reviewThreshold) {
                    return toReview(candidate, title, notes, resolved.dueAt, effective, now, false)
                }
            } else when {
                effective == null -> return toReview(candidate, title, notes, resolved.dueAt, null, now, unverifiedEvidence)
                // Below the bar for asking, but kept where it can be found
                // (v1.41): a real task the model was unsure of must never
                // simply disappear.
                effective < config.reviewThreshold -> {
                    setAside(
                        candidate, title, notes, resolved.dueAt, effective, now,
                        "Not sure enough to ask you (${(effective * 100).toInt()}% sure).",
                    )
                    return IntakeResult.Discarded(
                        "confidence $effective below review threshold ${config.reviewThreshold} - set aside",
                    )
                }
                effective < config.autoCreateThreshold ->
                    return toReview(candidate, title, notes, resolved.dueAt, effective, now, unverifiedEvidence)
            }
            // Confident enough to create, but the quote could not be placed in
            // the source. Up to 1.42 that sent it to the maybes whatever its
            // confidence - "100% sure" maybes that never became tasks, which
            // is not what the threshold in Settings says. From 1.43 the
            // threshold decides: it is created, but waits under "To decide"
            // (never straight onto the list) with a note saying the words
            // could not be found, so a made-up task still meets a person first.
            if (unverifiedEvidence) {
                inbox = true
                finalNotes = mergeNotes(notes, UNVERIFIED_NOTE)
            }
        }

        // ---- 5 + 6. Dedup and persist ------------------------------------
        val task = NewTask(
            id = ids.newId(),
            title = title,
            titleKey = titleKey,
            notes = finalNotes,
            dueAt = resolved.dueAt,
            priority = candidate.priority,
            projectId = candidate.projectId,
            tags = candidate.tags,
            recurrenceRule = candidate.recurrenceRule,
            // A captured task is reminded automatically; a manual one gets
            // exactly what the person chose, including no reminder at all.
            reminderAt = candidate.reminderAt
                ?: if (candidate.sourceType == SourceType.MANUAL) null else SmartReminder.forDue(resolved.dueAt, now),
            parentTaskId = candidate.parentTaskId,
            sourceType = candidate.sourceType,
            sourceRef = candidate.sourceRef,
            sourceLabel = candidate.sourceLabel,
            sourceApp = candidate.sourceApp,
            evidence = candidate.evidence,
            confidence = candidate.confidence,
            inferenceOrigin = candidate.inferenceOrigin,
            rawCaptureId = candidate.rawCaptureId,
            createdAt = now,
            area = candidate.area,
            inbox = inbox,
            plannedFor = candidate.plannedFor,
        )

        val inserted = taskSink.insertIfAbsent(task)
        if (!inserted) {
            // The database refused it, which is the dedup mechanism working.
            // Log it; never surface it to the user.
            if (!candidate.provisional) markCapture(candidate)
            return IntakeResult.Duplicate(titleKey)
        }

        // Persist first, mark second (failure mode 5). A transient failure
        // between the two costs a re-run, not a lost capture. A first read
        // made on the phone leaves the capture for the model to read.
        if (!candidate.provisional) markCapture(candidate)

        // ---- 7. Notify ---------------------------------------------------
        if (!candidate.silent) notifier.onTaskCreated(
            task.id,
            task.title,
            TaskAlert(
                from = AlertCopy.from(candidate.sourceType, candidate.sourceLabel),
                dueAt = resolved.dueAt,
                evidence = candidate.evidence,
                priority = candidate.priorityChat,
                waiting = com.taskmind.core.WaitingOn.matches(candidate.title, candidate.tags),
                inbox = task.inbox,
                unclearOwner = com.taskmind.core.Ownership.isUnclear(candidate.notes),
                source = AlertCopy.source(candidate.sourceType, candidate.sourceApp),
                at = candidate.occurredAt,
            ),
        )

        return IntakeResult.Created(task.id, task.title)
    }

    /**
     * Keeps a candidate the app will not create or ask about, already
     * dismissed, so it waits under Inbox, Dropped (v1.41). No notification,
     * and the capture is left for the pipeline to close. A first read is
     * never kept this way: the model reads the same message seconds later.
     */
    private suspend fun setAside(
        candidate: TaskCandidate,
        title: String,
        notes: String?,
        dueAt: Long?,
        confidence: Double?,
        now: Long,
        why: String,
    ) {
        if (candidate.provisional) return
        runCatching {
            reviewSink.propose(
                ReviewProposal(
                    id = ids.newId(),
                    title = title,
                    notes = notes,
                    dueAt = dueAt,
                    priority = candidate.priority,
                    evidence = candidate.evidence,
                    confidence = confidence,
                    reasoning = listOfNotNull(why, candidate.reasoning).joinToString(" "),
                    sourceText = candidate.sourceText,
                    sourceType = candidate.sourceType,
                    sourceRef = candidate.sourceRef,
                    sourceLabel = candidate.sourceLabel,
                    sourceApp = candidate.sourceApp,
                    rawCaptureId = candidate.rawCaptureId,
                    inferenceOrigin = candidate.inferenceOrigin,
                    occurredAt = candidate.occurredAt,
                    createdAt = now,
                    area = candidate.area,
                    tags = candidate.tags,
                    dismissed = true,
                ),
            )
        }
    }

    private suspend fun toReview(
        candidate: TaskCandidate,
        title: String,
        notes: String?,
        dueAt: Long?,
        confidence: Double?,
        now: Long,
        unverified: Boolean = false,
    ): IntakeResult {
        // A first read that is not sure enough is the model's to decide, not
        // the user's: the model reads the same capture a few seconds later.
        if (candidate.provisional) return IntakeResult.Discarded("first read not sure enough - left to the model")
        val proposal = ReviewProposal(
            id = ids.newId(),
            title = title,
            notes = notes,
            dueAt = dueAt,
            priority = candidate.priority,
            evidence = candidate.evidence,
            confidence = confidence,
            reasoning = if (unverified) {
                // The reviewer needs to know the app could not find these words
                // in the original, because that is the one thing they can check
                // and the app cannot.
                listOfNotNull(
                    "The app could not find the quoted words in the original, so this needs your eyes.",
                    candidate.reasoning,
                ).joinToString(" ")
            } else {
                candidate.reasoning
            },
            sourceText = candidate.sourceText,
            sourceType = candidate.sourceType,
            sourceRef = candidate.sourceRef,
            sourceLabel = candidate.sourceLabel,
            sourceApp = candidate.sourceApp,
            rawCaptureId = candidate.rawCaptureId,
            inferenceOrigin = candidate.inferenceOrigin,
            occurredAt = candidate.occurredAt,
            createdAt = now,
            area = candidate.area,
            tags = candidate.tags,
        )
        reviewSink.propose(proposal)
        markCapture(candidate)
        notifier.onReviewProposed(proposal.id, title)
        return IntakeResult.SentToReview(proposal.id, confidence)
    }

    private suspend fun markCapture(candidate: TaskCandidate) {
        val id = candidate.rawCaptureId ?: return
        captureMarker.markProcessed(id)
    }

    private fun mergeNotes(notes: String?, suffix: String?): String? {
        val a = notes?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        val b = suffix?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            a == null && b == null -> null
            a == null -> b
            b == null -> a
            else -> "$a\n$b"
        }
    }

    private fun describe(candidate: TaskCandidate, result: IntakeResult): String = buildString {
        append("title=").append(candidate.title.take(120))
        append(" | source=").append(candidate.sourceLabel ?: candidate.sourceApp ?: "-")
        append(" | ref=").append(candidate.sourceRef ?: "-")
        append(" | confidence=").append(candidate.confidence?.toString() ?: "null")
        when (result) {
            is IntakeResult.Created -> append(" | taskId=").append(result.taskId)
            is IntakeResult.SentToReview -> append(" | reviewId=").append(result.reviewId)
            is IntakeResult.Duplicate -> append(" | titleKey=").append(result.titleKey)
            is IntakeResult.Discarded -> append(" | reason=").append(result.reason)
            is IntakeResult.Invalid -> append(" | reason=").append(result.reason)
        }
    }

    companion object {
        const val MAX_TITLE_CHARS = 200

        /** On a task created although its quote could not be found (v1.43). */
        const val UNVERIFIED_NOTE = "Check this one: the exact words it quotes were not found in the message."

        /** Spec 7.1: truncate at 60 for display, store the full title. */
        const val DISPLAY_TITLE_CHARS = 60
    }
}
