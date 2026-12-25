package com.taskmind.ai

import com.taskmind.core.LlmJson
import com.taskmind.core.LlmJson.arr
import com.taskmind.core.LlmJson.bool
import com.taskmind.core.LlmJson.dbl
import com.taskmind.core.LlmJson.str
import com.taskmind.core.LlmJson.strList
import com.taskmind.core.Priority
import kotlinx.serialization.json.JsonObject

/**
 * The model's answers, read into tasks. Pure, so every shape an answer can
 * take is tested on the JVM.
 *
 * A message is answered with a list, "tasks" (v1.48), because one message can
 * ask for three things. The single-task shape used before - "isTask" with the
 * task's fields beside it - is still read: a prompt the user edited in
 * Settings keeps asking for it.
 */
object ExtractionReply {

    fun message(content: String, tokens: Int?): AiResult<MessageExtraction> {
        val obj = LlmJson.parseObject(content) ?: return notJson(content)
        val reasoning = obj.str("reasoning")
        obj.arr("tasks")?.let { list ->
            val tasks = list.mapNotNull { task(it as? JsonObject) }
            return AiResult.Ok(MessageExtraction(tasks, reasoning, tokens, doneList(obj)))
        }
        // v1.36.1: a reply in neither shape is not a "no". It is a bad reply,
        // retried and visible in the log, rather than a message dropped.
        if (!obj.containsKey("isTask")) {
            return AiResult.BadResponse("the reply had no tasks list: ${content.take(200)}")
        }
        val done = doneList(obj) + listOfNotNull(obj.ref("doneHint")?.let { DoneHint(it, obj.str("evidence")) })
        val one = if (obj.bool("isTask") == true) task(obj) else null
        return AiResult.Ok(MessageExtraction(listOfNotNull(one), reasoning, tokens, done))
    }

    fun transcript(content: String, tokens: Int?): AiResult<TranscriptExtraction> {
        val obj = LlmJson.parseObject(content) ?: return notJson(content)
        // As for a message: an answer with no list is not an answer. One that
        // says "null" for it means none.
        if (!obj.containsKey("tasks")) return AiResult.BadResponse("the reply had no tasks list: ${content.take(200)}")
        return AiResult.Ok(
            TranscriptExtraction(
                reasoning = obj.str("reasoning"),
                summary = obj.str("summary"),
                topics = obj.strList("topics"),
                tasks = obj.arr("tasks").orEmpty().mapNotNull { task(it as? JsonObject) },
                tokens = tokens,
                done = doneList(obj),
            ),
        )
    }

    fun verdicts(content: String): AiResult<List<Verdict>> {
        val obj = LlmJson.parseObject(content) ?: return AiResult.BadResponse("verify output was not JSON")
        return AiResult.Ok(
            obj.arr("verdicts").orEmpty().mapNotNull { element ->
                val v = element as? JsonObject ?: return@mapNotNull null
                val index = v.dbl("index")?.toInt() ?: return@mapNotNull null
                val due = v.str("dueDate")
                Verdict(
                    index = index,
                    verdict = v.str("verdict") ?: "keep",
                    title = v.str("title"),
                    dueDate = due?.takeUnless { it.trim().equals(NO_DATE, ignoreCase = true) },
                    reason = v.str("reason"),
                    owner = v.str("owner")?.lowercase()?.takeIf { it == "user" || it == "other" },
                    evidence = v.str("evidence"),
                    clearDueDate = due?.trim().equals(NO_DATE, ignoreCase = true),
                )
            },
        )
    }

    /** What the reviewer writes for "this task should have no date"; null means "leave it". */
    const val NO_DATE = "none"

    private fun notJson(content: String) = AiResult.BadResponse("model output was not JSON: ${content.take(200)}")

    /** A task with no title fails validation and is dropped, never rescued from the reasoning (spec 8.1). */
    private fun task(t: JsonObject?): ExtractedTask? {
        val title = t?.str("title") ?: return null
        return ExtractedTask(
            title = title,
            evidence = t.str("evidence"),
            priority = Priority.parse(t.str("priority")),
            dueDateRaw = t.str("dueDate")?.takeUnless { it.trim().equals(NO_DATE, ignoreCase = true) },
            notes = t.str("notes"),
            confidence = t.dbl("confidence"),
            assignedToMe = t.bool("assignedToMe") ?: true,
            promised = t.bool("promised") ?: false,
            updatesRef = t.ref("updates"),
            matterRef = t.ref("matter"),
            areaRef = t.ref("area"),
        )
    }

    private fun doneList(obj: JsonObject): List<DoneHint> = obj.arr("done").orEmpty().mapNotNull { element ->
        val d = element as? JsonObject ?: return@mapNotNull null
        DoneHint(d.ref("task") ?: return@mapNotNull null, d.str("evidence"))
    }

    /** A reference field, with the model's ways of saying "none" read as none. */
    private fun JsonObject.ref(key: String): String? =
        str(key)?.trim()?.takeUnless { it.isEmpty() || it.equals("null", true) || it.equals("none", true) }
}
