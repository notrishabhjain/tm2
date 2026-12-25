package com.taskmind.core

/**
 * "Did I miss anything?" (v1.50): the messages of the last day that were read
 * and not turned into a task, but look as if they might have been one.
 *
 * Most of what is set aside is set aside rightly, so the whole pile is no use
 * to anybody. This picks the few that ask, or answer to the user's name, or
 * come from somebody who matters, puts the likeliest first and stops at
 * [MAX]. Rules, not a model: the model has already had its say on them.
 *
 * Pure, so what it picks is tested on the JVM.
 */
object Missed {

    /** One message that ended without a task. */
    data class Message(
        val id: String,
        /** Who wrote it. */
        val sender: String,
        val group: String?,
        val text: String,
        val at: Long,
        /** The note on the capture: why there was no task (see [CaptureNotes]). */
        val note: String?,
        /** From a chat the user marked as priority. */
        val priority: Boolean = false,
        /** The title of a task that was found in it and then set aside. */
        val foundTitle: String? = null,
    )

    data class Pick(
        val message: Message,
        /** What it would be called on the list. */
        val title: String,
        /** The sender promises something, rather than asks: a task to wait on. */
        val waitingOn: Boolean,
        val dueAt: Long?,
        val score: Int,
    )

    const val MAX = 12

    /** How far back the list looks: since about this time yesterday. */
    const val WINDOW_MILLIS = 24L * 60 * 60 * 1000

    fun pick(messages: List<Message>, myNames: Collection<String>): List<Pick> =
        messages.mapNotNull { consider(it, myNames) }
            .sortedWith(compareByDescending<Pick> { it.score }.thenByDescending { it.message.at })
            .distinctBy { it.message.sender.lowercase() + "|" + Normalize.forHash(it.message.text) }
            .take(MAX)

    private fun consider(m: Message, myNames: Collection<String>): Pick? {
        val text = m.text.trim()
        val words = text.split(SPACES).count { w -> w.any(Char::isLetterOrDigit) }
        if (words < MIN_WORDS || CaptureNotes.isMachine(m.note)) return null
        // What was found is on the list already; there is nothing to add.
        if (m.foundTitle == null && m.note?.contains(ALREADY_THERE) == true) return null

        val mention = Mention.scan(text, myNames)
        // Aimed at somebody else by name: rightly left out.
        if (mention.namesSomeoneElse && !mention.mentionsMe) return null

        // Read as if it were one to one: whether it was aimed at the user is
        // the user's to say here, not the reason to hide it.
        val read = QuickRead.read(text, m.sender, myNames, isGroup = false, now = m.at)
        val asks = read?.kind == QuickRead.Kind.ASK || QuickRead.asksSomething(text) || ANYONE.containsMatchIn(text)
        val dueAt = read?.dueAt ?: if (asks) QuickAdd.parse(text, m.at).dueAt else null
        val promises = read?.kind == QuickRead.Kind.PROMISE
        val question = '?' in text && !text.contains("http")

        var score = 0
        if (m.foundTitle != null) score += 3
        if (asks) score += 3
        if (promises) score += 2
        if (question && !asks) score += 2
        if (mention.mentionsMe) score += 2
        if (m.priority) score += 2
        if (dueAt != null || QuickRead.soundsUrgent(text)) score += 1
        if (m.group == null) score += 1

        // Something in the message has to ask for it; a priority chat's small
        // talk is still small talk.
        if (m.foundTitle == null && !asks && !promises && !question) return null
        // A promise in a group is people talking to each other.
        if (promises && !asks && m.group != null && !mention.mentionsMe && m.foundTitle == null) return null
        if (score < if (m.group == null) MIN_DIRECT else MIN_GROUP) return null

        return Pick(
            message = m,
            title = m.foundTitle ?: read?.title ?: titleFrom(text, m.sender, question),
            waitingOn = promises && m.foundTitle == null,
            dueAt = dueAt,
            score = score,
        )
    }

    /** A title from the message's own words: the sentence that asks, or a reply to give. */
    fun titleFrom(text: String, sender: String, question: Boolean = '?' in text): String {
        val sentences = text.split(SENTENCE).map { it.trim() }.filter { it.isNotEmpty() }
        val best = sentences.firstOrNull { QuickRead.asksSomething(it) }
            ?: sentences.firstOrNull { question && it.endsWith("?") }
            ?: sentences.firstOrNull().orEmpty()
        val who = sender.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", true) && it.count(Char::isDigit) < 6 }
        val lead = if (question && !QuickRead.asksSomething(best)) "Reply" + (who?.let { " to $it" } ?: "") + ": " else ""
        val room = MAX_TITLE - lead.length
        val body = if (best.length <= room) best else best.take(room - 1).substringBeforeLast(' ').trimEnd(',', ';', ':', '-', ' ') + "…"
        return (lead + body).trim().ifBlank { "Follow up on this message" }.replaceFirstChar { it.uppercase() }
    }

    private const val MIN_WORDS = 3
    private const val MIN_DIRECT = 3
    private const val MIN_GROUP = 4
    private const val MAX_TITLE = 100
    private const val ALREADY_THERE = "already on your list"

    /** An ask of whoever is there: "can someone share the logs", "koi bhej do". */
    private val ANYONE = Regex("\\b(?:can|could|will|would) (?:some|any) ?(?:one|body)\\b", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")
    private val SENTENCE = Regex("(?<=[.!?।])\\s+|\\n+")
}
