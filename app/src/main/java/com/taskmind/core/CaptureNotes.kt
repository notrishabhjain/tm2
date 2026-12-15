package com.taskmind.core

/**
 * Why a message did not become a task, written on the capture itself (v1.41).
 *
 * The capture's state says that it ended; this says how, in the user's terms,
 * so the "Not yet tasks" screen can show each message with its reason and the
 * one action that recovers it. Stored in the capture's note column (which
 * also holds retry errors for captures that are still waiting).
 */
object CaptureNotes {

    /** The filter skipped it before any AI read it. */
    const val SKIPPED = "skipped: "

    /** The AI read it and found no task. */
    const val NO_TASK = "no task: "

    /** Already read once (the same message within seven days). */
    const val DUPLICATE = "duplicate: "

    /**
     * Filter rules whose messages are kept, so a skipped one can be read on
     * request. Only rules that can hide a real task; codes, bank and
     * delivery alerts, system notices and muted groups are not kept.
     */
    val KEPT_SKIPS = listOf("group message not addressed to you", "text shorter than")

    fun keepsSkip(rule: String): Boolean = KEPT_SKIPS.any { rule.startsWith(it) }

    fun skipped(rule: String): String = SKIPPED + rule

    fun noTask(why: String?): String = NO_TASK + (why?.trim()?.take(240)?.ifBlank { null } ?: "the AI found no task")

    enum class Kind { SKIPPED, NO_TASK, DUPLICATE, OTHER }

    fun kindOf(note: String?): Kind = when {
        note == null -> Kind.OTHER
        note.startsWith(SKIPPED) -> Kind.SKIPPED
        note.startsWith(NO_TASK) -> Kind.NO_TASK
        note.startsWith(DUPLICATE) -> Kind.DUPLICATE
        else -> Kind.OTHER
    }

    /** The reason without its prefix, in sentence case, for the screen. */
    fun reason(note: String?): String {
        val text = note ?: return ""
        val body = listOf(SKIPPED, NO_TASK, DUPLICATE).firstOrNull { text.startsWith(it) }?.let { text.removePrefix(it) } ?: text
        return when {
            body.startsWith("group message not addressed to you") -> "A group message that did not name you"
            body.startsWith("text shorter than") -> "Too short to read"
            else -> body.trim().replaceFirstChar { it.uppercase() }
        }
    }
}
