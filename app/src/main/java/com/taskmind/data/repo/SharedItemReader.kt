package com.taskmind.data.repo

import com.taskmind.ai.AiResult
import com.taskmind.ai.TraceContext
import com.taskmind.core.DateResolver
import com.taskmind.core.SharedItem
import com.taskmind.di.AppContainer

/**
 * Reads something shared into TaskMind - a job post, a social post, an
 * article - into one task (v1.47): one model call, then [SharedItem.finish]
 * to keep the links and file a job post under Job.
 *
 * With no key, no consent or no answer it falls back to [SharedItem.fallback]
 * and says so, so a share is never lost and never needs the network. It never
 * throws and never creates anything: the person sees the draft first.
 */
class SharedItemReader(private val container: AppContainer) {

    data class Result(val draft: SharedItem.Draft, val usedModel: Boolean, val note: String?)

    suspend fun read(text: String, areas: List<String>): Result {
        val now = System.currentTimeMillis()
        val settings = container.settingsRepository.current()
        val byRules = SharedItem.fallback(text, now, areas)
        val local = { why: String -> Result(byRules, usedModel = false, note = why) }

        if (!container.secretStore.hasLlmKey()) return local("No AI key is set, so this was read by simple rules. Check the details.")
        if (!settings.cloudConsent) return local("Cloud processing is off, so this was read by simple rules. Check the details.")
        val today = DateResolver.dayKey(now)
        container.settingsRepository.rollBudgetIfNeeded(today)

        container.settingsRepository.recordLlmCall(today, null)
        val result = runCatching {
            container.llmClient.complete(
                config = container.llmConfig(),
                systemPrompt = SharedItem.SYSTEM,
                userPrompt = SharedItem.userPrompt(text, now, areas),
                maxTokens = 900,
                trace = TraceContext(KIND_SHARED),
            )
        }.getOrNull() ?: return local("The AI could not be reached, so this was read by simple rules. Check the details.")
        val content = (result as? AiResult.Ok)?.value?.content
            ?: return local("The AI did not answer, so this was read by simple rules. Check the details.")
        val draft = SharedItem.parse(content, now, areas)
            ?: return local("The AI's answer could not be read, so this was read by simple rules. Check the details.")
        return Result(SharedItem.finish(draft, text, areas), usedModel = true, note = null)
    }

    companion object {
        /** How these calls are labelled in Model calls. */
        const val KIND_SHARED = "shared-item"
    }
}
