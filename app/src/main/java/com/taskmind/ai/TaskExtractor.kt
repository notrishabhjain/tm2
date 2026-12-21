package com.taskmind.ai

import com.taskmind.core.LlmJson
import com.taskmind.core.LlmJson.bool
import com.taskmind.core.LlmJson.dbl
import com.taskmind.core.LlmJson.str
import com.taskmind.core.LlmJson.strList
import com.taskmind.core.Priority
import com.taskmind.core.PromptSet
import com.taskmind.core.Prompts
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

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
    /**
     * [userNames] defaults to empty so a caller that has none still compiles,
     * but the reviewer's main job - dropping a colleague's task - needs them.
     */
    suspend fun verify(
        source: String,
        candidates: List<ExtractedTask>,
        userNames: Set<String> = emptySet(),
    ): AiResult<List<Verdict>>
}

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

data class MessageExtraction(
    val isTask: Boolean,
    val reasoning: String?,
    val task: ExtractedTask?,
    val tokens: Int?,
    /** Set when the message says an open task has been taken care of. */
    val done: DoneHint? = null,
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
        )
        val result = llm.complete(
            config = config,
            systemPrompt = promptProvider().notificationSystem,
            userPrompt = user,
            // Room for the reasoning field and a full answer; 800 cut long ones off.
            maxTokens = 1400,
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

    private fun parseMessage(completion: LlmClient.Completion): AiResult<MessageExtraction> {
        val obj = LlmJson.parseObject(completion.content)
            ?: return AiResult.BadResponse("model output was not JSON: ${completion.content.take(200)}")

        // v1.36.1: a reply without the field is not a "no". A weaker model (a
        // backup, or a changed prompt) answering in its own shape used to be
        // read as "no task" and the message silently dropped; it is now a bad
        // reply, retried, and visible in the log.
        if (!obj.containsKey("isTask")) {
            return AiResult.BadResponse("the reply had no isTask field: ${completion.content.take(200)}")
        }
        val isTask = obj.bool("isTask") ?: false
        val reasoning = obj.str("reasoning")
        val done = obj.ref("doneHint")?.let { DoneHint(it, obj.str("evidence")) }
        if (!isTask) {
            return AiResult.Ok(MessageExtraction(false, reasoning, null, completion.totalTokens, done))
        }

        val title = obj.str("title")
            // A "task" with no title fails schema validation. Discard it -
            // do not try to salvage a title from the reasoning (spec 8.1).
            ?: return AiResult.Ok(MessageExtraction(false, reasoning ?: "no title returned", null, completion.totalTokens))

        val task = ExtractedTask(
            title = title,
            evidence = obj.str("evidence"),
            priority = Priority.parse(obj.str("priority")),
            dueDateRaw = obj.str("dueDate"),
            notes = obj.str("notes"),
            confidence = obj.dbl("confidence"),
            updatesRef = obj.ref("updates"),
            matterRef = obj.ref("matter"),
            areaRef = obj.ref("area"),
        )
        return AiResult.Ok(MessageExtraction(true, reasoning, task, completion.totalTokens))
    }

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

    private fun parseTranscript(completion: LlmClient.Completion): AiResult<TranscriptExtraction> {
        val obj = LlmJson.parseObject(completion.content)
            ?: return AiResult.BadResponse("model output was not JSON: ${completion.content.take(200)}")

        val tasks = ((obj["tasks"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { element ->
            val t = element as? JsonObject ?: return@mapNotNull null
            val title = t.str("title") ?: return@mapNotNull null
            ExtractedTask(
                title = title,
                evidence = t.str("evidence"),
                priority = Priority.parse(t.str("priority")),
                dueDateRaw = t.str("dueDate"),
                notes = t.str("notes"),
                confidence = t.dbl("confidence"),
                assignedToMe = t.bool("assignedToMe") ?: true,
                updatesRef = t.ref("updates"),
                matterRef = t.ref("matter"),
                areaRef = t.ref("area"),
            )
        }
        val done = ((obj["done"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { element ->
            val d = element as? JsonObject ?: return@mapNotNull null
            DoneHint(d.ref("task") ?: return@mapNotNull null, d.str("evidence"))
        }

        return AiResult.Ok(
            TranscriptExtraction(
                reasoning = obj.str("reasoning"),
                summary = obj.str("summary"),
                topics = obj.strList("topics"),
                tasks = tasks,
                tokens = completion.totalTokens,
                done = done,
            ),
        )
    }

    override suspend fun verify(
        source: String,
        candidates: List<ExtractedTask>,
        userNames: Set<String>,
    ): AiResult<List<Verdict>> {
        if (candidates.isEmpty()) return AiResult.Ok(emptyList())
        val config = configProvider()
        val rendered = candidates.map { c ->
            buildString {
                append("title=").append(c.title)
                append(" | owner=").append(if (c.assignedToMe) "user" else "other")
                append(" | evidence=").append(c.evidence ?: "null")
                append(" | dueDate=").append(c.dueDateRaw ?: "null")
            }
        }
        val user = Prompts.verifyUser(source, rendered, userNames)
        val result = llm.complete(
            config = config,
            systemPrompt = promptProvider().verifySystem,
            userPrompt = user,
            maxTokens = 900,
            trace = TraceContext(kind = RecordedCall.KIND_VERIFY),
        )
        return when (result) {
            is AiResult.Ok -> {
                val obj = LlmJson.parseObject(result.value.content)
                    ?: return AiResult.BadResponse("verify output was not JSON")
                val verdicts = ((obj["verdicts"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { element ->
                    val v = element.jsonObject
                    val idx = v.dbl("index")?.toInt() ?: return@mapNotNull null
                    Verdict(
                        index = idx,
                        verdict = v.str("verdict") ?: "keep",
                        title = v.str("title"),
                        dueDate = v.str("dueDate"),
                        reason = v.str("reason"),
                        owner = v.str("owner")?.lowercase()?.takeIf { it == "user" || it == "other" },
                    )
                }
                AiResult.Ok(verdicts)
            }
            is AiResult.HttpError -> result
            is AiResult.NetworkError -> result
            is AiResult.BadResponse -> result
        }
    }
}

/** A reference field, with the model's ways of saying "none" read as none. */
private fun JsonObject.ref(key: String): String? =
    str(key)?.trim()?.takeUnless { it.isEmpty() || it.equals("null", true) || it.equals("none", true) }
