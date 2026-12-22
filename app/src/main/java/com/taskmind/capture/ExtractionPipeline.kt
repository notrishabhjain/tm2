package com.taskmind.capture

import com.taskmind.ai.AiResult
import com.taskmind.ai.errorText
import com.taskmind.ai.DoneHint
import com.taskmind.ai.EmailInput
import com.taskmind.ai.ExtractedTask
import com.taskmind.ai.MessageInput
import com.taskmind.ai.TaskExtractor
import com.taskmind.ai.TranscriptInput
import com.taskmind.ai.VerifyInput
import com.taskmind.core.Backoff
import com.taskmind.core.Areas
import com.taskmind.core.Burst
import com.taskmind.core.CaptureState
import com.taskmind.core.ChatContext
import com.taskmind.core.EvidenceMatcher
import com.taskmind.core.FirstReadMatch
import com.taskmind.core.DateResolver
import com.taskmind.core.EmailApps
import com.taskmind.core.EmailText
import com.taskmind.core.LogLevel
import com.taskmind.core.SourceRef
import com.taskmind.core.ProviderDiagnosis
import com.taskmind.core.SourceType
import com.taskmind.core.Stage
import com.taskmind.data.db.dao.FingerprintDao
import com.taskmind.data.db.dao.RawCaptureDao
import com.taskmind.data.db.entity.FingerprintEntity
import com.taskmind.data.db.entity.RawCaptureEntity
import com.taskmind.data.repo.ActivityLogger
import com.taskmind.data.repo.ChatMemory
import com.taskmind.core.RateLimit
import com.taskmind.data.settings.RuntimeStateStore
import com.taskmind.data.settings.SettingsRepository
import com.taskmind.intake.IntakeFunnel
import com.taskmind.intake.IntakeResult
import com.taskmind.intake.TaskCandidate
import com.taskmind.tagging.AutoTagger

/**
 * EXTRACT - the single most quality-critical stage (spec 5, 14).
 *
 * cheap pre-filter -> LLM (JSON mode) -> verify pass -> intake funnel.
 *
 * This class never touches the task table. It builds TaskCandidates and hands
 * them to IntakeFunnel.submit(), which is the only code that may create a task.
 */
class ExtractionPipeline(
    private val rawCaptureDao: RawCaptureDao,
    private val fingerprintDao: FingerprintDao,
    private val settingsRepository: SettingsRepository,
    private val runtimeStateStore: RuntimeStateStore,
    private val extractor: TaskExtractor,
    private val funnel: IntakeFunnel,
    private val logger: ActivityLogger,
    private val hasLlmKey: () -> Boolean,
    private val appLabelFor: (String?) -> String,
    /** The chat so far, open tasks and matters; null runs without context. */
    private val memory: ChatMemory? = null,
    /** The approved rules as prompt text; empty when there are none. */
    private val rules: () -> String = { "" },
    /** The user's email addresses, so the model can see whether a mail was sent to them. */
    private val emailAddresses: suspend () -> Set<String> = { emptySet() },
    /** The phone's first reads of messages, which the model's read confirms or withdraws. */
    private val firstReads: FirstReads? = null,
    /** When the main provider may next be asked after a rate limit; 0 when it is not resting. */
    private val mainRestingUntil: () -> Long = { 0L },
    /** "incoming" or "outgoing" for a call's capture, from the call log (v1.38); null when unknown. */
    private val callDirection: suspend (rawCaptureId: String) -> String? = { null },
    /** Keeps the model's summary of a call on its record, for linking later chats to it (v1.38). */
    private val saveCallSummary: suspend (rawCaptureId: String, summary: String) -> Unit = { _, _ -> },
) {

    sealed interface Outcome {
        data class Done(val created: Int, val review: Int, val dropped: Int, val updated: Int = 0) : Outcome
        data class Parked(val reason: String) : Outcome
        data class BudgetHeld(val reason: String) : Outcome
        data class Retry(val reason: String, val at: Long?) : Outcome
        data class Rejected(val reason: String) : Outcome
        data class Permanent(val reason: String) : Outcome
        /** Its chat is still talking; read the burst together at [at]. */
        data class Deferred(val at: Long) : Outcome
    }

    /**
     * [burst] false reads the capture on its own, now - for the self-tests,
     * which must not wait a quiet minute for a chat that does not exist.
     *
     * [waitForQuiet] false still reads the chat's burst together, but now: a
     * manual "Read now" must not be answered with "its chat is still talking,
     * come back later".
     */
    suspend fun process(capture: RawCaptureEntity, burst: Boolean = true, waitForQuiet: Boolean = true): Outcome {
        val rawText = capture.rawText
        if (rawText.isNullOrBlank()) {
            return Outcome.Parked("no text yet - awaiting transcription")
        }

        // Spec 8.4: with no key, captures are parked, never discarded. When a
        // key is added, the drain worker comes back for them oldest-first.
        if (!hasLlmKey()) {
            rawCaptureDao.setState(capture.id, CaptureState.PENDING_EXTRACTION)
            return Outcome.Parked("no LLM API key configured")
        }

        val settings = settingsRepository.current()
        val now = System.currentTimeMillis()

        // A rate limit already reported by the provider applies to this request
        // too. Discovering that again costs a request against the very quota
        // that is exhausted, so the gate is checked before anything is sent.
        val cooldown = runtimeStateStore.current().llmCooldown
        if (cooldown.activeAt(now)) {
            return Outcome.Parked(
                "provider rate limited - waiting ${formatDuration(cooldown.remainingMillis(now))}" +
                    if (cooldown.reason.isNotBlank()) " (${cooldown.reason})" else "",
            )
        }

        // No daily caps (v1.29). They used to park a capture until midnight
        // once a busy day had spent them - the opposite of what the user
        // wants from a second mind. Calls are still counted, for Health.
        val todayKey = DateResolver.dayKey(now)
        settingsRepository.rollBudgetIfNeeded(todayKey)

        // A chat that is still talking is read once it goes quiet, as one
        // burst (see Burst). Checked before the fingerprint, which is only
        // written when the message is actually read.
        val siblings = if (burst && capture.sourceType == SourceType.NOTIFICATION) burstOf(capture) else emptyList()
        if (burst && waitForQuiet && capture.sourceType == SourceType.NOTIFICATION) {
            val ready = Burst.readyAt((siblings + capture).map { line(it) })
            if (ready > now) {
                (siblings + capture).forEach {
                    rawCaptureDao.setRetry(it.id, CaptureState.PENDING_EXTRACTION, it.attemptCount, null, ready)
                }
                return Outcome.Deferred(ready)
            }
        }

        // Fingerprint check. Cheap pre-inference reject only; the unique index
        // on tasks is what actually prevents duplicates (spec 6.2).
        //
        // A fingerprint says "this message was read", so it must only outlive
        // a read. It is written before the AI is asked (so the check above
        // stays cheap), which means a request that fails - a rate limit, a
        // dropped connection, a model that sent nothing - would leave it
        // behind, and the retry would then be closed as "already read in the
        // last seven days" without the AI ever seeing the message. [claimed]
        // remembers what this call wrote so a read that did not happen can
        // take it back.
        val claimed = mutableListOf<String>()
        if (capture.sourceType == SourceType.NOTIFICATION) {
            val fingerprint = SourceRef.readKey(capture.sourceApp, capture.contextLabel, rawText, capture.sourceRef)
            val sevenDaysAgo = now - SEVEN_DAYS
            if (fingerprintDao.seenSince(fingerprint, sevenDaysAgo) > 0) {
                rawCaptureDao.setStateNote(capture.id, CaptureState.REJECTED, com.taskmind.core.CaptureNotes.DUPLICATE + "the same message was read in the last seven days")
                logger.write(Stage.PREFILTER, LogLevel.DEBUG, "fingerprint seen within 7 days", capture.sourceRef)
                firstReads?.let { port -> port.pending(listOf(capture.id)).forEach { port.withdraw(it, "the message was already read") } }
                return Outcome.Rejected("fingerprint seen within 7 days")
            }
            fingerprintDao.insert(FingerprintEntity(fingerprint, now))
            claimed += fingerprint
        }

        // The rest of the burst joins this message. A sibling already seen
        // (a re-delivered notification) is dropped rather than read twice.
        val joined = siblings.filter { s ->
            val fp = SourceRef.readKey(s.sourceApp, s.contextLabel, s.rawText, s.sourceRef)
            if (fingerprintDao.seenSince(fp, now - SEVEN_DAYS) > 0) {
                rawCaptureDao.setState(s.id, CaptureState.REJECTED)
                firstReads?.let { port -> port.pending(listOf(s.id)).forEach { port.withdraw(it, "the message was already read") } }
                false
            } else {
                fingerprintDao.insert(FingerprintEntity(fp, now))
                claimed += fp
                true
            }
        }
        val text = if (joined.isEmpty()) rawText else Burst.combine((joined + capture).map { line(it) })
        if (joined.isNotEmpty()) {
            logger.write(Stage.EXTRACT, LogLevel.DEBUG, "reading ${joined.size + 1} messages as one burst", capture.sourceRef)
        }

        val burstIds = joined.map { it.id } + capture.id
        val outcome = try {
            readCapture(capture, text, settings, now, todayKey, burstIds)
        } catch (t: Throwable) {
            releaseFingerprints(claimed)
            throw t
        }
        // Not read (a failure that will be retried, a pause, a rate limit):
        // the message has not been seen, so it may not count as seen.
        if (outcome is Outcome.Retry || outcome is Outcome.Parked || outcome is Outcome.BudgetHeld || outcome is Outcome.Permanent) {
            releaseFingerprints(claimed)
        }
        // The burst's other messages end where this one did: read, or set
        // aside. On a failure that will be retried they stay pending, and are
        // gathered again with it next time.
        if (joined.isNotEmpty()) {
            val finalState = rawCaptureDao.byId(capture.id)?.state
            if (finalState == CaptureState.DONE || finalState == CaptureState.REJECTED) {
                joined.forEach { rawCaptureDao.setState(it.id, finalState) }
            }
        }
        return outcome
    }

    private suspend fun releaseFingerprints(hashes: List<String>) {
        hashes.forEach { runCatching { fingerprintDao.deleteByHash(it) } }
    }

    private suspend fun readCapture(
        capture: RawCaptureEntity,
        text: String,
        settings: com.taskmind.data.settings.Settings,
        now: Long,
        todayKey: String,
        burstIds: List<String>,
    ): Outcome {
        val block = contextFor(capture, burstIds)
        return when (capture.sourceType) {
            SourceType.NOTIFICATION ->
                processMessage(capture, text, settings.verifyPass, settings.ownNames, now, todayKey, settings.aboutMe, block, burstIds)
            SourceType.CALL, SourceType.CLIPBOARD ->
                processTranscript(capture, text, settings.verifyPass, now, todayKey, settings.aboutMe, block)
            SourceType.EMAIL ->
                processEmail(capture, text, settings, now, todayKey, block)
            SourceType.MANUAL, SourceType.REVIEW -> {
                rawCaptureDao.setState(capture.id, CaptureState.DONE)
                Outcome.Done(0, 0, 0)
            }
        }
    }

    /** Other unread messages of the same chat, within the burst window. */
    private suspend fun burstOf(capture: RawCaptureEntity): List<RawCaptureEntity> {
        val app = capture.sourceApp ?: return emptyList()
        val chat = ChatContext.parseLabel(capture.contextLabel)
        return rawCaptureDao.pendingFromApp(
            app = app,
            state = CaptureState.PENDING_EXTRACTION,
            from = capture.occurredAt - Burst.WINDOW_MILLIS,
            to = capture.occurredAt + Burst.WINDOW_MILLIS,
            excludeId = capture.id,
            limit = Burst.MAX_LINES * 3,
        ).filter { !it.rawText.isNullOrBlank() && ChatContext.sameChat(chat, ChatContext.parseLabel(it.contextLabel)) }
            .takeLast(Burst.MAX_LINES - 1)
    }

    private fun line(c: RawCaptureEntity) =
        Burst.Line(c.occurredAt, ChatContext.parseLabel(c.contextLabel).sender, c.rawText.orEmpty())

    // ------------------------------------------------------------- messages

    private suspend fun processMessage(
        capture: RawCaptureEntity,
        text: String,
        verifyPass: Boolean,
        /** Passed down rather than re-read: the caller already has the settings. */
        userNames: Set<String>,
        now: Long,
        todayKey: String,
        aboutMe: String,
        block: ChatContext.Block,
        /** This capture and the rest of its burst: whose first reads this read settles. */
        burstIds: List<String>,
    ): Outcome {
        val context = parseContext(capture.contextLabel)
        val priority = com.taskmind.core.PriorityChats.matches(settingsRepository.current().priorityChats, context.sender, context.group)
        val input = MessageInput(
            appLabel = appLabelFor(capture.sourceApp),
            senderKey = context.sender,
            groupName = context.group,
            text = text,
            occurredAt = capture.occurredAt,
            rawCaptureId = capture.id,
            sourceLabel = capture.sourceLabel,
            userNames = userNames,
            aboutMe = aboutMe,
            context = ChatContext.render(block),
            rules = if (priority) com.taskmind.core.PriorityChats.withRule(rules()) else rules(),
            areas = settingsRepository.current().areas,
        )

        logger.write(
            Stage.EXTRACT,
            LogLevel.DEBUG,
            "LLM call for notification",
            "engine=${extractor.originLabel} sender=${context.sender}",
        )
        val result = extractor.extractFromMessage(input)
        settingsRepository.recordLlmCall(todayKey, capture.sourceApp)

        val extraction = when (result) {
            is AiResult.Ok -> result.value
            else -> return failure(capture, result, now)
        }

        logger.write(
            Stage.EXTRACT,
            LogLevel.INFO,
            "extraction: ${extraction.tasks.size} task(s)",
            "tokens=${extraction.tokens ?: "?"} reasoning=${extraction.reasoning?.take(300)}",
        )

        val marked = extraction.done.sumOf { markDone(capture, it, text, block, context.sender) }
        val reads = firstReads?.pending(burstIds).orEmpty()

        if (extraction.tasks.isEmpty()) {
            withdrawAll(reads, NO_TASK_FOUND)
            if (marked > 0) {
                rawCaptureDao.setState(capture.id, CaptureState.DONE)
            } else {
                // v1.41: with the model's reason, for the "Not yet tasks" screen.
                rawCaptureDao.setStateNote(capture.id, CaptureState.REJECTED, com.taskmind.core.CaptureNotes.noTask(extraction.reasoning))
            }
            return Outcome.Done(0, 0, if (marked > 0) 0 else 1, marked)
        }

        val (fresh, updated) = applyUpdates(capture, extraction.tasks, text, block, context.sender)
        if (fresh.isEmpty()) {
            withdrawAll(reads, "the AI read it as news about a task you already have")
            rawCaptureDao.setState(capture.id, CaptureState.DONE)
            return Outcome.Done(0, 0, 0, updated + marked)
        }
        val candidates = verifyAndCorrect(fresh, text, verifyPass, capture, todayKey, block, context.sender)
        val (remaining, confirmed) = reconcile(reads, candidates, text, capture, block)
        val outcome = submitAll(capture, remaining, text, context.label(capture.sourceLabel), block, priority)
        return outcome.withUpdated(updated + marked + confirmed, capture)
    }

    // ---------------------------------------------------------- first reads

    /**
     * Pairs the phone's first reads of this burst with what the model found
     * (see FirstReadMatch). A first read the model backs takes the model's
     * words - the user keeps the notification they already have - and the
     * rest are withdrawn. Only what no first read covered goes on to the
     * funnel, so an ask is never made twice. Returns what is left, and how
     * many first reads were confirmed.
     */
    private suspend fun reconcile(
        reads: List<FirstRead>,
        candidates: List<ExtractedTask>,
        source: String,
        capture: RawCaptureEntity,
        block: ChatContext.Block,
    ): Pair<List<ExtractedTask>, Int> {
        val port = firstReads
        if (port == null || reads.isEmpty()) return candidates to 0
        val settings = settingsRepository.current()
        val config = settings.funnelConfig()
        val found = candidates.mapIndexed { index, t ->
            FirstReadMatch.Found(
                index = index,
                evidence = t.evidence,
                // Only what the funnel itself would create can stand in for a
                // first read; a maybe goes to the review inbox as usual. From
                // 1.43 the funnel creates anything at or above the bar, quote
                // found or not, so the bar alone decides here too - rather than
                // withdrawing the phone's read only to create the same task again.
                confident = t.setAside == null && (t.confidence ?: 0.0) >= config.autoCreateThreshold,
            )
        }
        val plan = FirstReadMatch.plan(reads.map { FirstReadMatch.Read(it.taskId, it.evidence) }, found)
        for (read in reads) {
            val index = plan.confirm[read.taskId]
            if (index == null) {
                port.withdraw(read, "the AI did not find this task")
                continue
            }
            val t = candidates[index]
            port.confirm(
                read,
                FirstReadUpdate(
                    title = t.title,
                    evidence = t.evidence,
                    priority = t.priority,
                    dueAtRaw = t.dueDateRaw,
                    notes = t.notes,
                    confidence = t.confidence,
                    waitingOn = !t.assignedToMe,
                    matter = ChatContext.resolveMatter(t.matterRef, block),
                    area = Areas.normalize(t.areaRef, settings.areas),
                    origin = extractor.originLabel,
                    occurredAt = capture.occurredAt,
                ),
            )
        }
        val used = plan.confirm.values.toSet()
        return candidates.filterIndexed { index, _ -> index !in used } to plan.confirm.size
    }

    private suspend fun withdrawAll(reads: List<FirstRead>, reason: String) {
        val port = firstReads ?: return
        reads.forEach { port.withdraw(it, reason) }
    }

    // ---------------------------------------------------------- transcripts

    private suspend fun processTranscript(
        capture: RawCaptureEntity,
        transcript: String,
        verifyPass: Boolean,
        now: Long,
        todayKey: String,
        aboutMe: String,
        block: ChatContext.Block,
    ): Outcome {
        val label = capture.sourceLabel ?: capture.contextLabel ?: "Unknown caller"
        logger.write(Stage.EXTRACT, LogLevel.DEBUG, "LLM call for transcript", "engine=${extractor.originLabel} label=$label")

        val settingsNow = settingsRepository.current()
        val caller = AutoTagger.parseLabel(SourceType.CALL, label).person ?: label
        // A call with a priority person gets the same treatment as their chat (v1.38).
        val priority = capture.sourceType == SourceType.CALL &&
            settingsNow.priorityChats.any { com.taskmind.core.PersonMatch.same(it, caller) }
        val result = extractor.extractFromTranscript(
            TranscriptInput(
                contactLabel = label,
                transcript = transcript,
                occurredAt = capture.occurredAt,
                rawCaptureId = capture.id,
                sourceLabel = capture.sourceLabel,
                aboutMe = aboutMe,
                context = ChatContext.render(block),
                rules = if (priority) com.taskmind.core.PriorityChats.withRule(rules()) else rules(),
                areas = settingsNow.areas,
                userNames = settingsNow.ownNames,
                direction = if (capture.sourceType == SourceType.CALL) runCatching { callDirection(capture.id) }.getOrNull() else null,
            ),
        )
        settingsRepository.recordLlmCall(todayKey, capture.sourceApp)

        val extraction = when (result) {
            is AiResult.Ok -> result.value
            else -> return failure(capture, result, now)
        }

        logger.write(
            Stage.EXTRACT,
            LogLevel.INFO,
            "extraction found ${extraction.tasks.size} candidate(s)",
            "tokens=${extraction.tokens ?: "?"} summary=${extraction.summary?.take(300)}",
        )
        if (capture.sourceType == SourceType.CALL) {
            extraction.summary?.takeIf { it.isNotBlank() }?.let { s -> runCatching { saveCallSummary(capture.id, s.take(1200)) } }
        }

        val who = AutoTagger.parseLabel(SourceType.CALL, label).person ?: label
        val marked = extraction.done.sumOf { markDone(capture, it, transcript, block, who) }
        val (fresh, updated) = applyUpdates(capture, extraction.tasks, transcript, block, who)

        if (fresh.isEmpty()) {
            // Spec 14.4: an empty list is a correct and common answer.
            rawCaptureDao.setState(capture.id, CaptureState.DONE)
            return Outcome.Done(0, 0, 0, updated + marked)
        }

        val candidates = verifyAndCorrect(fresh, transcript, verifyPass, capture, todayKey, block, label)
        return submitAll(capture, candidates, transcript, label, block, priority).withUpdated(updated + marked, capture)
    }

    // --------------------------------------------------------------- email

    /**
     * One email, read like a short transcript: any number of asks and
     * promises, follow-ups to open tasks, and done hints - with the subject
     * kept in the notes so the task says which mail it came from.
     */
    private suspend fun processEmail(
        capture: RawCaptureEntity,
        text: String,
        settings: com.taskmind.data.settings.Settings,
        now: Long,
        todayKey: String,
        block: ChatContext.Block,
    ): Outcome {
        val meta = EmailText.parseContext(capture.contextLabel)
        val channel = EmailApps.label(capture.sourceApp) ?: "Email"
        logger.write(Stage.EXTRACT, LogLevel.DEBUG, "LLM call for email", "engine=${extractor.originLabel} from=${meta.sender}")
        val addresses = runCatching { emailAddresses() }.getOrDefault(emptySet())
        val result = extractor.extractFromEmail(
            EmailInput(
                channel = channel,
                text = text,
                occurredAt = capture.occurredAt,
                rawCaptureId = capture.id,
                sourceLabel = capture.sourceLabel,
                userNames = settings.ownNames,
                addresses = addresses,
                aboutMe = settings.aboutMe,
                context = ChatContext.render(block),
                rules = rules(),
                areas = settings.areas,
            ),
        )
        settingsRepository.recordLlmCall(todayKey, capture.sourceApp)

        val extraction = when (result) {
            is AiResult.Ok -> result.value
            else -> return failure(capture, result, now)
        }
        logger.write(
            Stage.EXTRACT,
            LogLevel.INFO,
            "email: ${extraction.tasks.size} candidate(s)",
            "tokens=${extraction.tokens ?: "?"} summary=${extraction.summary?.take(300)}",
        )

        val who = meta.sender
        val marked = extraction.done.sumOf { markDone(capture, it, text, block, who) }
        val (fresh, updated) = applyUpdates(capture, extraction.tasks, text, block, who)
        if (fresh.isEmpty()) {
            rawCaptureDao.setState(capture.id, CaptureState.DONE)
            return Outcome.Done(0, 0, 0, updated + marked)
        }
        val candidates = verifyAndCorrect(fresh, text, settings.verifyPass, capture, todayKey, block, meta.sender)
            .map { t -> if (t.notes.isNullOrBlank() && meta.subject != null) t.copy(notes = "Email: ${meta.subject}") else t }
        val label = capture.sourceLabel ?: "${meta.sender} - $channel"
        return submitAll(capture, candidates, text, label, block).withUpdated(updated + marked, capture)
    }

    // -------------------------------------------------------------- verify

    /**
     * Spec 14.5. A "fix" verdict may correct the title or the date; it does NOT
     * invalidate the evidence, because the evidence check in spec 13 runs
     * against the original source either way.
     */
    private suspend fun verifyAndCorrect(
        tasks: List<ExtractedTask>,
        source: String,
        verifyPass: Boolean,
        capture: RawCaptureEntity,
        todayKey: String,
        block: ChatContext.Block,
        /** Who sent it, so the reviewer can tell an ask from a promise. */
        from: String,
    ): List<ExtractedTask> {
        if (!verifyPass || tasks.isEmpty()) return tasks

        val settings = settingsRepository.current()
        val result = extractor.verify(
            VerifyInput(
                source = source,
                candidates = tasks,
                userNames = settings.ownNames,
                occurredAt = capture.occurredAt,
                from = from,
                context = ChatContext.render(block),
                rawCaptureId = capture.id,
            ),
        )
        settingsRepository.recordLlmCall(todayKey, capture.sourceApp)

        val verdicts = when (result) {
            is AiResult.Ok -> result.value
            else -> {
                // A failed verify pass must not lose the candidates; principle
                // 1 outranks the extra precision the second call would buy.
                logger.write(Stage.VERIFY, LogLevel.WARN, "verify pass failed, keeping candidates", result.errorText)
                return tasks
            }
        }

        val byIndex = verdicts.associateBy { it.index }
        val kept = tasks.mapIndexedNotNull { index, task ->
            val verdict = byIndex[index] ?: return@mapIndexedNotNull task
            when {
                verdict.isDrop -> {
                    logger.write(Stage.VERIFY, LogLevel.INFO, "verify set aside a candidate", "${task.title} - ${verdict.reason}")
                    // v1.41: kept where it can be found and put back, not lost.
                    task.copy(
                        setAside = "The second check thought this was not a task" +
                            (verdict.reason?.takeIf { it.isNotBlank() }?.let { ": ${it.trim().trimEnd('.')}." } ?: "."),
                    )
                }
                verdict.isFix -> task.copy(
                    title = verdict.title?.takeIf { it.isNotBlank() } ?: task.title,
                    dueDateRaw = if (verdict.clearDueDate) null else verdict.dueDate ?: task.dueDateRaw,
                    // A corrected quote is taken only when the source really
                    // holds it, so a review can repair one but not invent one.
                    evidence = verdict.evidence?.takeIf { grounded(it, source, capture.sourceType) } ?: task.evidence,
                    assignedToMe = verdict.owner?.let { it == "user" } ?: task.assignedToMe,
                )
                // v1.38: the reviewer may only have corrected who does it.
                verdict.owner != null -> task.copy(assignedToMe = verdict.owner == "user")
                else -> task
            }
        }
        logger.write(Stage.VERIFY, LogLevel.INFO, "verify kept ${kept.count { it.setAside == null }} of ${tasks.size}")
        return kept
    }

    // -------------------------------------------------------------- funnel

    private suspend fun submitAll(
        capture: RawCaptureEntity,
        tasks: List<ExtractedTask>,
        sourceText: String,
        label: String,
        block: ChatContext.Block = ChatContext.Block.EMPTY,
        /** From a priority person or group (v1.37): straight to the list, High or above. */
        priority: Boolean = false,
    ): Outcome {
        val areas = settingsRepository.current().areas
        var created = 0
        var review = 0
        var dropped = 0

        // Who the other side is, for the title of a task they owe (v1.38). In
        // a group the sender is not necessarily the one who owes it.
        val otherSide = AutoTagger.parseLabel(capture.sourceType, capture.sourceLabel)
            .takeIf { it.group == null }?.person
        for (task in tasks) {
            val tags = if (task.assignedToMe) emptyList() else listOf(WAITING_ON_TAG)
            val matter = ChatContext.resolveMatter(task.matterRef, block)
            val candidate = TaskCandidate(
                title = if (task.assignedToMe) task.title else com.taskmind.core.Ownership.waitingTitle(task.title, otherSide),
                evidence = task.evidence,
                priority = if (priority) com.taskmind.core.PriorityChats.bump(task.priority) else task.priority,
                dueAtRaw = task.dueDateRaw,
                notes = task.notes,
                confidence = task.confidence,
                sourceType = capture.sourceType,
                sourceRef = capture.sourceRef,
                sourceLabel = label,
                sourceApp = capture.sourceApp,
                rawCaptureId = capture.id,
                inferenceOrigin = extractor.originLabel,
                sourceText = sourceText,
                occurredAt = capture.occurredAt,
                tags = tags,
                projectId = (matter as? ChatContext.MatterChoice.Existing)?.id,
                area = Areas.normalize(task.areaRef, areas),
                // Inbox-first: a captured task waits for the user's yes before
                // it reaches their list - except from a priority chat (v1.37),
                // where waiting is the thing to avoid.
                inbox = !priority,
                priorityChat = priority,
                setAside = task.setAside,
            )
            when (val result = funnel.submit(candidate)) {
                is IntakeResult.Created -> {
                    created++
                    // A new matter is only made for a task that reached the
                    // list, so maybes the user drops leave no empty matters behind.
                    if (matter is ChatContext.MatterChoice.New) fileUnderNewMatter(result.taskId, matter)
                }
                is IntakeResult.SentToReview -> review++
                is IntakeResult.Duplicate -> dropped++
                is IntakeResult.Discarded -> dropped++
                is IntakeResult.Invalid -> dropped++
            }
        }

        // The funnel marks the capture DONE once something is persisted. If
        // everything was dropped, close it here so it is not retried forever,
        // saying why (v1.41): what was set aside waits under Inbox, Dropped.
        if (created == 0 && review == 0) {
            rawCaptureDao.setStateNote(
                capture.id,
                CaptureState.REJECTED,
                com.taskmind.core.CaptureNotes.noTask(
                    if (dropped > 0) "what it found was set aside (Inbox, Dropped) or is already on your list" else null,
                ),
            )
        }
        return Outcome.Done(created, review, dropped)
    }

    // ------------------------------------------------------------- context

    private suspend fun contextFor(capture: RawCaptureEntity, readingNow: List<String>): ChatContext.Block {
        val memory = memory ?: return ChatContext.Block.EMPTY
        // Context makes the answer better; its absence must never stop one.
        return runCatching { memory.contextFor(capture, readingNow) }
            .onFailure { logger.write(Stage.EXTRACT, LogLevel.WARN, "chat context unavailable", it.toString()) }
            .getOrDefault(ChatContext.Block.EMPTY)
    }

    /** Whether [evidence] can be found in [source], by the same rule the funnel applies to new tasks. */
    private suspend fun grounded(evidence: String?, source: String, sourceType: SourceType): Boolean {
        val tolerance = settingsRepository.current().funnelConfig().toleranceFor(sourceType)
        return EvidenceMatcher.match(evidence, source, tolerance).matched
    }

    /**
     * Follow-ups to open tasks are applied to those tasks; what is left is
     * new. An update the source cannot back up, or one the model is unsure
     * of, goes through the funnel as a new candidate instead - the funnel
     * then sends it to review or drops it, and its normal dedup applies.
     */
    private suspend fun applyUpdates(
        capture: RawCaptureEntity,
        tasks: List<ExtractedTask>,
        source: String,
        block: ChatContext.Block,
        who: String,
    ): Pair<List<ExtractedTask>, Int> {
        val memory = memory ?: return tasks to 0
        val config = settingsRepository.current().funnelConfig()
        var updated = 0
        val fresh = tasks.filter { task ->
            val id = ChatContext.resolveTask(task.updatesRef, block) ?: return@filter true
            val confident = (task.confidence ?: 0.0) >= config.reviewThreshold
            if (!confident || !grounded(task.evidence, source, capture.sourceType)) {
                logger.write(
                    Stage.FUNNEL,
                    LogLevel.INFO,
                    "follow-up not applied - ${if (!confident) "low confidence" else "quote not found"}",
                    "task=${task.title} evidence=${task.evidence}",
                )
                return@filter true
            }
            val due = task.dueDateRaw?.let { DateResolver.resolve(it, capture.occurredAt).dueAt }
            val projectId = (ChatContext.resolveMatter(task.matterRef, block) as? ChatContext.MatterChoice.Existing)?.id
            val changes = memory.applyUpdate(id, due, task.priority, who, task.evidence, capture.occurredAt, projectId)
            if (changes == null) {
                // The task was finished or deleted in the meantime: treat as new.
                return@filter true
            }
            updated++
            logger.write(
                Stage.FUNNEL,
                LogLevel.INFO,
                "${capture.sourceType} -> follow-up to an open task",
                "task=${task.title} changed=${changes.ifEmpty { listOf("nothing") }.joinToString()}",
            )
            false
        }
        return fresh to updated
    }

    /** Tags an open task "maybe done" when the source says so in words it really contains. */
    private suspend fun markDone(
        capture: RawCaptureEntity,
        hint: DoneHint,
        source: String,
        block: ChatContext.Block,
        who: String,
    ): Int {
        val memory = memory ?: return 0
        val id = ChatContext.resolveTask(hint.ref, block) ?: return 0
        if (!grounded(hint.evidence, source, capture.sourceType)) {
            logger.write(Stage.FUNNEL, LogLevel.INFO, "maybe-done not applied - quote not found", "evidence=${hint.evidence}")
            return 0
        }
        val changes = memory.markMaybeDone(id, who, hint.evidence, capture.occurredAt) ?: return 0
        logger.write(
            Stage.FUNNEL,
            LogLevel.INFO,
            "${capture.sourceType} -> an open task may be done",
            "ref=${hint.ref} evidence=${hint.evidence} changed=${changes.ifEmpty { listOf("nothing") }.joinToString()}",
        )
        return 1
    }

    private suspend fun fileUnderNewMatter(taskId: String, matter: ChatContext.MatterChoice.New) {
        val memory = memory ?: return
        runCatching {
            val projectId = memory.matterId(matter) ?: return
            memory.assignMatter(taskId, projectId)
            logger.write(Stage.FUNNEL, LogLevel.INFO, "filed under matter", matter.name)
        }.onFailure { logger.write(Stage.FUNNEL, LogLevel.WARN, "could not file under matter", it.toString()) }
    }

    /**
     * Adds follow-ups to a funnel outcome. A capture whose only effect was
     * to update an existing task is DONE, not REJECTED.
     */
    private suspend fun Outcome.withUpdated(updated: Int, capture: RawCaptureEntity): Outcome {
        if (updated == 0 || this !is Outcome.Done) return this
        if (created == 0 && review == 0) rawCaptureDao.setState(capture.id, CaptureState.DONE)
        return copy(updated = updated)
    }

    // -------------------------------------------------------- failure paths

    private suspend fun failure(capture: RawCaptureEntity, result: AiResult<*>, now: Long): Outcome {
        val error = result.errorText ?: "unknown error"
        val modelName = extractor.originLabel.substringAfter("cloud:", extractor.originLabel)

        // Spec 9: 400 and 401 are configuration errors. Retrying them against a
        // wrong base URL forever costs money and hides the real problem, so
        // they surface on the status screen instead.
        // A rate limit belongs to the provider, not to this capture. Every
        // other queued capture would get the same answer, so the whole provider
        // goes quiet until the reset and no attempt is charged to anyone.
        if (result is AiResult.HttpError && result.rateLimited) {
            val waitMillis = RateLimit.cooldownMillis(result.retryAfter, error)
            val until = now + waitMillis
            val daily = RateLimit.isDailyLimit(error)
            runtimeStateStore.startLlmCooldown(
                until = until,
                reason = if (daily) "daily request limit reached" else "rate limited",
            )
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.PENDING_EXTRACTION,
                attemptCount = capture.attemptCount,
                error = error,
                nextAttemptAt = until,
            )
            logger.write(
                Stage.BUDGET,
                LogLevel.WARN,
                "provider rate limited - pausing for ${formatDuration(waitMillis)}",
                if (daily) {
                    "$error\n\nThis is a per-day limit, so it resets on the provider's " +
                        "schedule rather than in a few minutes. Nothing is lost: every capture " +
                        "waits and is processed once the quota resets."
                } else {
                    error
                },
            )
            return Outcome.BudgetHeld("provider rate limited")
        }

        // v1.36.1: the main provider is resting after a rate limit, so this
        // answer came from the backup, and it was not usable. Retrying it on
        // the backup would only spend attempts until the capture is given up
        // on; wait for the main provider instead, without charging an attempt.
        val resting = mainRestingUntil()
        if (resting > now && (result is AiResult.BadResponse || result is AiResult.NetworkError || result is AiResult.HttpError)) {
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.PENDING_EXTRACTION,
                attemptCount = capture.attemptCount,
                error = "backup's answer was not usable: $error",
                nextAttemptAt = resting + 30_000,
            )
            logger.write(
                Stage.EXTRACT,
                LogLevel.WARN,
                "backup provider's answer was not usable - waiting ${formatDuration(resting - now)} for the main provider",
                error,
            )
            return Outcome.Parked("waiting for the main provider")
        }

        // A request that never reached the provider - no signal, a dropped
        // connection, a timeout - says nothing about this capture. Charging it
        // an attempt walked a message up the 30 s, 2 m, 10 m, 1 h, 6 h ladder
        // on one bad stretch of mobile data, and left it unread for hours after
        // the signal came back. It is tried again every couple of minutes, free.
        if (result is AiResult.NetworkError) {
            val at = now + Backoff.NETWORK_RETRY_MILLIS
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.PENDING_EXTRACTION,
                attemptCount = capture.attemptCount,
                error = error,
                nextAttemptAt = at,
            )
            logger.write(
                Stage.EXTRACT,
                LogLevel.WARN,
                "no connection to the provider - trying again in ${formatDuration(Backoff.NETWORK_RETRY_MILLIS)}",
                error,
            )
            return Outcome.Retry(error, at)
        }

        val configurationError = result is AiResult.HttpError && result.configuration
        if (configurationError) {
            // BLOCKED_CONFIG, not PENDING_EXTRACTION.
            //
            // This used to park in PENDING_EXTRACTION with nextAttemptAt = null,
            // with the reasoning that the next drain should pick it up the
            // moment the configuration was fixed. But the work queue treats a
            // null next-attempt as "due now", so every drain re-sent every
            // parked capture as a live request. On the device that spent all
            // 250 of a day's requests on a model that could never answer.
            //
            // These wait for the configuration to actually change - see
            // releaseBlockedIfConfigChanged - or for the user to ask.
            //
            // attemptCount is still not incremented: a wrong model name is not
            // a failed attempt against a working setup, and counting it as one
            // would burn the five-attempt budget before the setup ever worked.
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.BLOCKED_CONFIG,
                attemptCount = capture.attemptCount,
                error = error,
                nextAttemptAt = null,
            )
            runtimeStateStore.setBlockedConfigFingerprint(configFingerprint(settingsRepository.current()))
            val status = (result as? AiResult.HttpError)?.code ?: 0
            val diagnosis = ProviderDiagnosis.diagnose(modelName, status, error)
            logger.write(
                Stage.EXTRACT,
                LogLevel.ERROR,
                "provider configuration error",
                if (diagnosis != null) "$error\n\n$diagnosis" else error,
            )
            return Outcome.Parked(diagnosis ?: error)
        }

        val attempts = capture.attemptCount + 1
        val nextAt = Backoff.nextAttemptAt(attempts, now)
        return if (nextAt == null) {
            rawCaptureDao.setRetry(capture.id, CaptureState.FAILED_PERMANENT, attempts, error, null)
            logger.write(Stage.EXTRACT, LogLevel.ERROR, "extraction failed permanently after $attempts attempts", error)
            Outcome.Permanent(error)
        } else {
            rawCaptureDao.setRetry(capture.id, CaptureState.PENDING_EXTRACTION, attempts, error, nextAt)
            logger.write(Stage.EXTRACT, LogLevel.WARN, "extraction failed, retrying (attempt $attempts)", error)
            Outcome.Retry(error, nextAt)
        }
    }

    /**
     * Puts back messages that were closed as "already read" without ever being
     * read: before 1.46.2 a failed first read left its fingerprint behind and
     * the retry was closed against it. A closed duplicate with no read twin
     * is one of those; a real duplicate (the same message, delivered twice)
     * has the twin and stays closed. Returns how many were put back.
     */
    suspend fun reviveUnreadDuplicates(): Int {
        val since = System.currentTimeMillis() - 3L * 24 * 60 * 60 * 1000
        var revived = 0
        for (c in rawCaptureDao.recentDuplicates(since, 60)) {
            val text = c.rawText?.takeIf { it.isNotBlank() } ?: continue
            if (rawCaptureDao.countReadTwins(c.id, c.sourceApp, c.contextLabel, text) > 0) continue
            runCatching {
                fingerprintDao.deleteByHash(SourceRef.readKey(c.sourceApp, c.contextLabel, text, c.sourceRef))
            }
            rawCaptureDao.requeue(c.id)
            revived++
        }
        if (revived > 0) {
            logger.write(
                Stage.EXTRACT,
                LogLevel.INFO,
                "put back $revived message(s) that were closed as already read without being read",
            )
        }
        return revived
    }

    /**
     * Lets captures blocked by a bad provider configuration try again once that
     * configuration changes.
     *
     * Called before each drain. The fingerprint is the base URL and model the
     * captures were blocked against; when the live pair differs, the user has
     * changed something and the backlog is worth another request. Without this
     * the captures would sit in BLOCKED_CONFIG forever after a fix.
     */
    suspend fun releaseBlockedIfConfigChanged(): Int {
        val blocked = rawCaptureDao.countByState(CaptureState.BLOCKED_CONFIG)
        if (blocked == 0) return 0
        val fingerprint = configFingerprint(settingsRepository.current())
        if (fingerprint == runtimeStateStore.current().blockedConfigFingerprint) return 0
        rawCaptureDao.releaseState(CaptureState.BLOCKED_CONFIG, CaptureState.PENDING_EXTRACTION)
        logger.write(
            Stage.EXTRACT,
            LogLevel.INFO,
            "provider settings changed - retrying $blocked blocked capture(s)",
        )
        return blocked
    }

    /**
     * Unconditional release, for when the user says to try now.
     *
     * Distinct from [releaseBlockedIfConfigChanged] because the user may have
     * fixed something this app cannot see - enabling the model in the
     * provider's console changes nothing on the device, so the fingerprint is
     * unchanged and the automatic release would correctly decline.
     */
    suspend fun retryBlockedNow(): Int {
        val blocked = rawCaptureDao.countByState(CaptureState.BLOCKED_CONFIG)
        if (blocked == 0) return 0
        rawCaptureDao.releaseState(CaptureState.BLOCKED_CONFIG, CaptureState.PENDING_EXTRACTION)
        logger.write(Stage.EXTRACT, LogLevel.INFO, "retrying $blocked blocked capture(s) at your request")
        return blocked
    }

    /** What the user has to change for a blocked capture to be worth retrying. */
    private fun configFingerprint(settings: com.taskmind.data.settings.Settings): String =
        "${settings.llmBaseUrl.trim().trimEnd('/')}|${settings.llmModel.trim()}"

    private fun formatDuration(millis: Long): String {
        val totalMinutes = millis / 60_000
        return when {
            totalMinutes < 1 -> "${(millis / 1000).coerceAtLeast(1)}s"
            totalMinutes < 60 -> "${totalMinutes}m"
            else -> "${totalMinutes / 60}h ${totalMinutes % 60}m"
        }
    }

    private data class Context(val sender: String, val group: String?) {
        fun label(fallback: String?): String = fallback ?: buildString {
            append(sender.ifBlank { "Unknown" })
            group?.let { append(" in ").append(it) }
        }
    }

    private fun parseContext(raw: String?): Context {
        if (raw.isNullOrBlank()) return Context("Unknown", null)
        var sender = ""
        var group: String? = null
        for (part in raw.split('|')) {
            when {
                part.startsWith("sender=") -> sender = part.removePrefix("sender=")
                part.startsWith("group=") -> group = part.removePrefix("group=")
            }
        }
        if (sender.isBlank() && !raw.contains('=')) sender = raw
        return Context(sender.ifBlank { "Unknown" }, group)
    }

    companion object {
        /** Spec 14.4: the other party's commitments are kept so the user can chase them. */
        const val WAITING_ON_TAG = "waiting-on"

        /** Why a first read is taken back when the model sees no task at all. */
        const val NO_TASK_FOUND = "the AI found no task in the message"
        private const val SEVEN_DAYS = 7L * 24 * 60 * 60 * 1000
    }
}
