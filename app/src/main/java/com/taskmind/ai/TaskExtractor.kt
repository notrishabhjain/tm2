package com.taskmind.ai

import com.taskmind.core.Priority
import com.taskmind.core.PromptSet
import com.taskmind.core.Prompts

/**
 * Spec 24: extraction sits behind an interface so a local (on-device) engine
 * can be added in v2 without touching the intake funnel.
 */
interface TaskExtractor {

    val originLabel: String

    suspend fun extractFromMessage(input: MessageInput): AiResult<MessageExtraction>

    suspend fun extractFromTranscript(input: TranscriptInput): AiResult<TranscriptExtraction>

    /** One email: the same many-tasks answer a transcript gets. */
    suspend fun extractFromEmail(input: EmailInput): AiResult<TranscriptExtraction>

    /** Spec 14.5. A no-op implementation is a legitimate one. */
    suspend fun verify(input: VerifyInput): AiResult<List<Verdict>>
}

/** What the second check is given (v1.48: also when it was said, by whom, and what came before). */
data class VerifyInput(
    val source: String,
    val candidates: List<ExtractedTask>,
    /** The reviewer's main job - dropping a colleague's task - needs these. */
    val userNames: Set<String> = emptySet(),
    val occurredAt: Long = 0,
    val from: String? = null,
    val context: String = "",
    val rawCaptureId: String? = null,
)

data class MessageInput(
    val appLabel: String,
    val senderKey: String,
    val groupName: String?,
    val text: String,
    val occurredAt: Long,
    /** Carried so the model call can be traced back to the capture it came from. */
    val rawCaptureId: String? = null,
    val sourceLabel: String? = null,
    /** What the user is called in chats, so the model can tell whose task this is. */
    val userNames: Set<String> = emptySet(),
    /** The user's About me: role, key people, current work, what to ignore. */
    val aboutMe: String = "",
    /** The rendered chat context: earlier messages, open tasks, matters. */
    val context: String = "",
    /** The rules the user approved, rendered. */
    val rules: String = "",
    val areas: List<String> = emptyList(),
    /** The user wrote it, to [senderKey] (v1.50): read for what they promised. */
    val mine: Boolean = false,
)

data class TranscriptInput(
    val contactLabel: String,
    val transcript: String,
    val occurredAt: Long,
    val rawCaptureId: String? = null,
    val sourceLabel: String? = null,
    val aboutMe: String = "",
    /** The rendered context: open tasks with this person, matters. */
    val context: String = "",
    val rules: String = "",
    val areas: List<String> = emptyList(),
    /** What the user is called, so the model knows which side of the call is "me" (v1.38). */
    val userNames: Set<String> = emptySet(),
    /** "incoming" or "outgoing" when known (v1.38). */
    val direction: String? = null,
)

data class EmailInput(
    /** "Gmail", "Outlook" or "Email": how it reached the phone. */
    val channel: String,
    /** The capture text: From, To, Cc, Subject, then the body. */
    val text: String,
    val occurredAt: Long,
    val rawCaptureId: String? = null,
    val sourceLabel: String? = null,
    val userNames: Set<String> = emptySet(),
    val addresses: Set<String> = emptySet(),
    val aboutMe: String = "",
    val context: String = "",
    val rules: String = "",
    val areas: List<String> = emptyList(),
)

data class ExtractedTask(
    val title: String,
    val evidence: String?,
    val priority: Priority,
    val dueDateRaw: String?,
    val notes: String?,
    val confidence: Double?,
    val assignedToMe: Boolean = true,
    /** The user said they would do it, rather than only being asked (v1.50). */
    val promised: Boolean = false,
    /** "T2": the open task this is about, rather than a new one. */
    val updatesRef: String? = null,
    /** "M1", a new matter name, or null. */
    val matterRef: String? = null,
    /** The area as the model named it; checked against the user's list before use. */
    val areaRef: String? = null,
    /**
     * Why the second check thought this is not a task (v1.41). Such a task is
     * not created, but kept under Inbox, Dropped rather than thrown away.
     */
    val setAside: String? = null,
)

/** An open task the source says is done, with the words that say so. */
data class DoneHint(val ref: String, val evidence: String?)

/** What one message asks for: nothing, one thing, or several (v1.48). */
data class MessageExtraction(
    val tasks: List<ExtractedTask>,
    val reasoning: String?,
    val tokens: Int?,
    /** The open tasks the message says have been taken care of. */
    val done: List<DoneHint> = emptyList(),
)

data class TranscriptExtraction(
    val reasoning: String?,
    val summary: String?,
    val topics: List<String>,
    val tasks: List<ExtractedTask>,
    val tokens: Int?,
    val done: List<DoneHint> = emptyList(),
)

data class Verdict(
    val index: Int,
    val verdict: String,
    val title: String?,
    val dueDate: String?,
    val reason: String?,
    /** "user" or "other" when the reviewer corrects who does it (v1.38); null otherwise. */
    val owner: String? = null,
    /** The quote as the source really has it, when the candidate's was off (v1.48). */
    val evidence: String? = null,
    /** The candidate has a date the source does not support: it should have none (v1.48). */
    val clearDueDate: Boolean = false,
) {
    val isDrop get() = verdict.equals("drop", ignoreCase = true)
    val isFix get() = verdict.equals("fix", ignoreCase = true)
}

/**
 * The cloud implementation. v1 is cloud-only by decision (spec 2): local models
 * were the single largest source of complexity and are deferred behind this
 * interface.
 */
class CloudTaskExtractor(
    private val llm: LlmClient,
    private val configProvider: suspend () -> LlmClient.Config,
    /**
     * The system prompts to send. Reads through to the user's overrides, so an
     * edit in Settings -> Prompts takes effect on the very next capture with no
     * restart.
     */
    private val promptProvider: suspend () -> PromptSet = { PromptSet.DEFAULT },
) : TaskExtractor {

    override val originLabel: String get() = cachedOrigin

    private var cachedOrigin: String = "cloud"

    override suspend fun extractFromMessage(input: MessageInput): AiResult<MessageExtraction> {
        val config = configProvider()
        cachedOrigin = "cloud:${config.model}"
        val user = Prompts.notificationUser(
            occurredAtMillis = input.occurredAt,
            appLabel = input.appLabel,
            senderKey = input.senderKey,
            groupName = input.groupName,
            messageText = input.text,
            userNames = input.userNames,
            aboutMe = input.aboutMe,
            context = input.context,
            rules = input.rules,
            areas = input.areas,
            mine = input.mine,
        )
        val result = llm.complete(
            config = config,
            systemPrompt = promptProvider().notificationSystem,
            userPrompt = user,
            // Room for the reasoning field and a full answer; 800 cut long ones off.
            maxTokens = 2000,
            trace = TraceContext(
                kind = RecordedCall.KIND_MESSAGE,
                rawCaptureId = input.rawCaptureId,
                sourceLabel = input.sourceLabel ?: input.senderKey,
            ),
        )
        // Tasks made by the backup say so in their origin (v1.36.1), so a drop
        // in quality can be traced to the provider that answered.
        if (result is AiResult.Ok && result.value.fromBackup) cachedOrigin = "cloud:${config.backup?.model ?: "backup"} (backup)"
        return when (result) {
            is AiResult.Ok -> parseMessage(result.value)
            is AiResult.HttpError -> result
            is AiResult.NetworkError -> result
            is AiResult.BadResponse -> result
        }
    }

    private fun parseMessage(completion: LlmClient.Completion): AiResult<MessageExtraction> =
        ExtractionReply.message(completion.content, completion.totalTokens)

    override suspend fun extractFromTranscript(input: TranscriptInput): AiResult<TranscriptExtraction> {
        val config = configProvider()
        cachedOrigin = "cloud:${config.model}"
        val user = Prompts.callUser(
            input.occurredAt, input.contactLabel, input.transcript, input.aboutMe, input.context, input.rules, input.areas,
            userNames = input.userNames,
            direction = input.direction,
        )
        val result = llm.complete(
            config = config,
            systemPrompt = promptProvider().callSystem,
            userPrompt = user,
            maxTokens = 2400,
            trace = TraceContext(
                kind = RecordedCall.KIND_TRANSCRIPT,
                rawCaptureId = input.rawCaptureId,
                sourceLabel = input.sourceLabel ?: input.contactLabel,
            ),
        )
        return when (result) {
            is AiResult.Ok -> parseTranscript(result.value)
            is AiResult.HttpError -> result
            is AiResult.NetworkError -> result
            is AiResult.BadResponse -> result
        }
    }

    override suspend fun extractFromEmail(input: EmailInput): AiResult<TranscriptExtraction> {
        val config = configProvider()
        cachedOrigin = "cloud:${config.model}"
        val user = Prompts.emailUser(
            occurredAtMillis = input.occurredAt,
            channel = input.channel,
            email = input.text,
            userNames = input.userNames,
            addresses = input.addresses,
            aboutMe = input.aboutMe,
            context = input.context,
            rules = input.rules,
            areas = input.areas,
        )
        val result = llm.complete(
            config = config,
            systemPrompt = promptProvider().emailSystem,
            userPrompt = user,
            maxTokens = 1500,
            trace = TraceContext(
                kind = RecordedCall.KIND_EMAIL,
                rawCaptureId = input.rawCaptureId,
                sourceLabel = input.sourceLabel,
            ),
        )
        return when (result) {
            is AiResult.Ok -> parseTranscript(result.value)
            is AiResult.HttpError -> result
            is AiResult.NetworkError -> result
            is AiResult.BadResponse -> result
        }
    }

    private fun parseTranscript(completion: LlmClient.Completion): AiResult<TranscriptExtraction> =
        ExtractionReply.transcript(completion.content, completion.totalTokens)

    override suspend fun verify(input: VerifyInput): AiResult<List<Verdict>> {
        if (input.candidates.isEmpty()) return AiResult.Ok(emptyList())
        val config = configProvider()
        val rendered = input.candidates.map { c ->
            buildString {
                append("title=").append(c.title)
                append(" | owner=").append(if (c.assignedToMe) "user" else "other")
                append(" | evidence=").append(c.evidence ?: "null")
                append(" | dueDate=").append(c.dueDateRaw ?: "null")
                c.notes?.let { append(" | notes=").append(it) }
            }
        }
        val result = llm.complete(
            config = config,
            systemPrompt = promptProvider().verifySystem,
            userPrompt = Prompts.verifyUser(input.source, rendered, input.userNames, input.occurredAt, input.from, input.context),
            maxTokens = 600 + 200 * input.candidates.size.coerceIn(1, 8),
            trace = TraceContext(kind = RecordedCall.KIND_VERIFY, rawCaptureId = input.rawCaptureId),
        )
        return when (result) {
            is AiResult.Ok -> ExtractionReply.verdicts(result.value.content)
            is AiResult.HttpError -> result
            is AiResult.NetworkError -> result
            is AiResult.BadResponse -> result
        }
    }
}
