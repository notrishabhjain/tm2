package com.taskmind.core

/**
 * Whether two names from different places mean the same person (v1.38).
 *
 * A call is labelled from the phone book ("Priya Sharma"), WhatsApp shows
 * whatever the contact or the profile says ("Priya", "Priya Sharma Ji"), and
 * an unsaved number turns up as "+91 98765 43210" in one place and
 * "09876543210" in another. Exact matching kept a call and a chat with the
 * same person apart, so a call never saw the task the chat had made.
 *
 * The rules are deliberately narrow: same digits, same words once honorifics
 * are set aside, or one name being exactly the other's first name. Two
 * different Priyas both saved as "Priya" still match - but so they would in
 * the user's own phone book.
 */
object PersonMatch {

    private val HONORIFICS = setOf("ji", "sir", "madam", "mam", "maam", "bhai", "bhaiya", "didi", "sahab", "saab", "mr", "mrs", "ms", "dr")

    fun same(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        val da = digits(a)
        val db = digits(b)
        if (da != null || db != null) return da != null && da == db
        val wa = words(a)
        val wb = words(b)
        if (wa.isEmpty() || wb.isEmpty()) return false
        if (wa == wb) return true
        // "Priya" and "Priya Sharma": one is just the other's first name.
        return (wa.size == 1 && wb.first() == wa.first()) || (wb.size == 1 && wa.first() == wb.first())
    }

    /** The last ten digits of a phone-number-like name, or null for a real name. */
    fun digits(s: String): String? {
        val d = s.filter { it.isDigit() }
        val letters = s.count { it.isLetter() }
        return if (d.length >= 10 && letters == 0) d.takeLast(10) else null
    }

    private fun words(s: String): List<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.isNotEmpty() && it !in HONORIFICS }

    fun firstName(s: String): String = words(s).firstOrNull()?.replaceFirstChar { it.uppercase() } ?: s.trim()
}

/** Who a task belongs to, said in its title (v1.38). */
object Ownership {

    /** What the call prompt writes in notes when it cannot tell who does it. */
    const val UNCLEAR = "unclear who does this"

    fun isUnclear(notes: String?): Boolean = notes?.contains(UNCLEAR, ignoreCase = true) == true

    /** Notes with the "unclear" marker taken out, once the user has said whose it is (v1.39). */
    fun settledNotes(notes: String?): String? =
        notes?.replace(Regex("(?i)[\\s.;,-]*" + Regex.escape(UNCLEAR) + "[.;,]?"), "")?.trim()?.ifBlank { null }

    /**
     * The user said a task is theirs after all (v1.39): "Priya to send the
     * quote" goes back to "Send the quote", and "Waiting: send the dump" to
     * "Send the dump". Anything else is left alone.
     */
    fun mineTitle(title: String, person: String?): String {
        val t = title.trim()
        if (t.startsWith("Waiting:", ignoreCase = true)) {
            return t.substringAfter(':').trim().replaceFirstChar { it.uppercase() }.ifBlank { t }
        }
        val name = person?.takeIf { it.isNotBlank() && PersonMatch.digits(it) == null }?.let(PersonMatch::firstName) ?: return t
        val prefix = "$name to "
        return if (t.startsWith(prefix, ignoreCase = true)) {
            t.substring(prefix.length).trim().replaceFirstChar { it.uppercase() }.ifBlank { t }
        } else {
            t
        }
    }

    /**
     * A task the OTHER person will do reads as theirs: "Priya to send revised
     * quote", not "Send revised quote", which reads as the user's own job.
     * Left alone when the title already names them, or already reads as
     * chasing ("Follow up with Priya on the quote", "Check if the PO came").
     */
    fun waitingTitle(title: String, person: String?): String {
        if (WaitingOn.matches(title)) return title
        val name = person?.takeIf { it.isNotBlank() && PersonMatch.digits(it) == null }?.let(PersonMatch::firstName)
            ?: return if (title.startsWith("Waiting", ignoreCase = true)) title else "Waiting: $title"
        if (title.contains(name, ignoreCase = true)) return title
        return "$name to " + title.replaceFirstChar { it.lowercase() }
    }
}
