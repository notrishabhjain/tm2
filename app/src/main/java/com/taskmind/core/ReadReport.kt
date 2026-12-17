package com.taskmind.core

/**
 * What a manual "Read now" actually did, in words the user can trust.
 *
 * The button used to say "Reading them now" whether or not anything was sent
 * (a message waiting on a retry timer, a chat still "talking", a provider on
 * cooldown or a phone with no network were all skipped without a word). The
 * report is built from what the pass really did, so the button cannot claim
 * more than happened.
 */
data class ReadReport(
    /** Messages that were waiting when the button was pressed. */
    val queued: Int = 0,
    /** Messages the AI was actually asked about and answered. */
    val read: Int = 0,
    val tasks: Int = 0,
    val maybes: Int = 0,
    /** Read, and no task found. */
    val noTask: Int = 0,
    /** Still waiting after the pass. */
    val stillWaiting: Int = 0,
    /** No usable network, so nothing could be sent. */
    val offline: Boolean = false,
    /** Why something was not read, as the pass saw it (the provider's own words where it has them). */
    val problem: String? = null,
) {

    fun summary(): String = when {
        queued == 0 -> "Nothing is waiting - everything has been read."
        offline && read == 0 ->
            "No internet connection, so nothing could be sent. " +
                "$queued ${messages(queued)} will be read as soon as the phone is back online."
        read == 0 && problem != null ->
            "Could not read $stillWaiting ${messages(stillWaiting)}: ${tidy(problem)}"
        else -> buildString {
            append("Read $read ${messages(read)}")
            val found = foundText()
            if (found.isNotEmpty()) append(": ").append(found)
            if (stillWaiting > 0) {
                append(". $stillWaiting still waiting")
                if (problem != null) append(" - ").append(tidy(problem))
            }
        }
    }

    private fun foundText(): String {
        val parts = buildList {
            if (tasks > 0) add(if (tasks == 1) "1 task added" else "$tasks tasks added")
            if (maybes > 0) add(if (maybes == 1) "1 maybe to decide" else "$maybes maybes to decide")
            if (noTask > 0) add(if (noTask == 1) "1 had no task" else "$noTask had no task")
        }
        return parts.joinToString(", ")
    }

    private fun messages(n: Int) = if (n == 1) "message" else "messages"

    private fun tidy(text: String?): String {
        val one = text.orEmpty().replace(Regex("\\s+"), " ").trim()
        return if (one.length <= MAX_PROBLEM) one else one.take(MAX_PROBLEM - 3).trimEnd() + "..."
    }

    companion object {
        const val MAX_PROBLEM = 140
    }
}
