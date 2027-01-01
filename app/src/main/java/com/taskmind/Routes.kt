package com.taskmind

import android.net.Uri

object Routes {
    const val ONBOARDING = "onboarding"
    const val TASKS = "tasks"
    const val TASK_DETAIL = "task/{taskId}"
    const val REVIEW = "review"
    const val STATUS = "status"
    const val SETTINGS = "settings"
    const val SETTINGS_PAGE = "settings?page={page}"
    const val LOG = "log"
    const val CALLS = "calls"
    const val IMPORT = "import"
    const val PROMPTS = "prompts"
    const val MODEL_CALLS = "model_calls"
    const val HOW_IT_WORKS = "how_it_works"
    const val DIAGNOSTICS = "diagnostics"
    const val RECORDINGS = "recordings"
    const val TWIN = "twin?q={q}&start={start}"
    const val PERSON = "person/{name}"
    const val CHATS = "chats?chat={chat}&q={q}"

    /** Every task with search and filters, under More; the Tasks tab is [TASKS]. */
    const val LIST = "list"
    const val PEOPLE = "people"

    /** v1.55: the Waiting and More tabs; Confirm is [REVIEW]. */
    const val WAITING = "waiting"
    const val MORE = "more"

    /** v1.41: messages that did not become tasks, and why ("Skipped and dropped"). */
    const val NOT_YET = "not_yet"

    /** v1.50: the few of those that may have been tasks after all. */
    const val MISSED = "missed"

    fun person(name: String) = "person/" + android.net.Uri.encode(name)
    fun chats(chat: String? = null, query: String? = null): String = buildString {
        append("chats")
        val params = listOfNotNull(
            chat?.let { "chat=" + android.net.Uri.encode(it) },
            query?.let { "q=" + android.net.Uri.encode(it) },
        )
        if (params.isNotEmpty()) append('?').append(params.joinToString("&"))
    }

    fun taskDetail(id: String) = "task/$id"
    fun settingsPage(page: String) = "settings?page=$page"
    fun twin(question: String? = null, start: String? = null): String = buildString {
        append("twin")
        val params = listOfNotNull(
            question?.let { "q=" + android.net.Uri.encode(it) },
            start?.let { "start=" + android.net.Uri.encode(it) },
        )
        if (params.isNotEmpty()) append('?').append(params.joinToString("&"))
    }
}
