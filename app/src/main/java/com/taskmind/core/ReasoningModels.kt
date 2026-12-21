package com.taskmind.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Models that think before they answer, and how to tell them not to.
 *
 * Extraction is a classification job: thinking adds seconds and tokens and
 * buys nothing. Worse, a reasoning model given a small output limit can spend
 * all of it thinking and send back `"content": null`, which is how
 * "model output was not JSON: null" happens.
 *
 * So for the models known to take it, a request says "no thinking" up front.
 * The parameters are provider-specific and not every server accepts them, so
 * the client treats them as a request, not a requirement: if the provider says
 * it does not know the parameter, it asks again without it.
 */
object ReasoningModels {

    /** Thinking is switched off through the chat template (NVIDIA Nemotron 3, Qwen3). */
    private val TEMPLATE_SWITCH = Regex("nemotron|qwen3|qwq", RegexOption.IGNORE_CASE)

    /** Thinking is lowered through an effort setting (OpenAI's open-weight and o-series models). */
    private val EFFORT_SWITCH = Regex("gpt-oss|\\bo[1-9](?:-|\\b)", RegexOption.IGNORE_CASE)

    /** Anything that thinks first, including ones whose thinking cannot be switched off. */
    private val THINKS = Regex("nemotron|qwen3|qwq|gpt-oss|gpt-5|deepseek-r1|\\br1\\b|thinking|reason", RegexOption.IGNORE_CASE)

    fun thinks(model: String): Boolean = THINKS.containsMatchIn(model) || EFFORT_SWITCH.containsMatchIn(model)

    /** Extra top-level request fields that turn thinking off or down; empty for other models. */
    fun requestExtras(model: String): Map<String, JsonElement> = when {
        TEMPLATE_SWITCH.containsMatchIn(model) -> mapOf(
            "chat_template_kwargs" to JsonObject(mapOf("enable_thinking" to JsonPrimitive(false))),
        )
        EFFORT_SWITCH.containsMatchIn(model) -> mapOf("reasoning_effort" to JsonPrimitive("low"))
        else -> emptyMap()
    }

    /** Whether a provider's complaint is about one of [requestExtras]' fields (so ask again without them). */
    fun complainsAboutExtras(message: String): Boolean {
        val m = message.lowercase()
        return listOf("chat_template_kwargs", "enable_thinking", "reasoning_effort", "extra inputs", "extra_forbidden",
            "unknown parameter", "unrecognized request argument", "unsupported parameter", "not permitted", "additional properties")
            .any { m.contains(it) }
    }

    /** The output limit to ask for: a thinking model gets room even if thinking could not be turned off. */
    fun budget(model: String, requested: Int, thinkingOff: Boolean): Int =
        if (thinks(model) && !thinkingOff) maxOf(requested, THINKING_FLOOR) else requested

    /** The most one retry may ask for. */
    const val RETRY_CEILING = 8192

    private const val THINKING_FLOOR = 4096

    /** How the "no answer" message starts; the client looks for it to decide on one more try. */
    const val NO_ANSWER = "the model sent no answer"

    /** How the "answer was cut off" message starts; also earns one more try with room. */
    const val CUT_OFF = "the model's answer was cut off"

    /**
     * Whether [content] is a JSON answer the output limit cut short: the provider
     * says it stopped for length (or does not say), the reply starts as JSON and
     * does not parse. A long "reasoning" field ate the limit before the closing
     * brace - retried with room instead of failing as "not JSON".
     */
    fun cutOff(content: String, finishReason: String?): Boolean {
        val stopped = finishReason == null || finishReason == "length" || finishReason == "max_tokens"
        if (!stopped) return false
        val text = LlmJson.stripFences(content).trim()
        if (!text.startsWith("{")) return false
        return LlmJson.parseObject(content) == null
    }

    fun cutOffMessage(content: String, finishReason: String?): String =
        "$CUT_OFF at its output limit (finish: ${finishReason ?: "unknown"}): ${content.take(160)}"

    /** What to tell the user when the model sent no answer. */
    fun noAnswer(finishReason: String?, hadReasoning: Boolean): String {
        val why = when {
            finishReason == "length" && hadReasoning ->
                "it used its whole output limit thinking and never wrote the answer"
            finishReason == "length" -> "it hit its output limit before answering"
            hadReasoning -> "it only returned its thinking"
            else -> "the reply had an empty answer"
        }
        return "$NO_ANSWER ($why; finish: ${finishReason ?: "unknown"}). " +
            "Pick a non-reasoning model, or one that lets thinking be switched off"
    }
}
