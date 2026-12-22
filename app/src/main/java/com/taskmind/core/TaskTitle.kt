package com.taskmind.core

/**
 * The heading a captured task is stored under.
 *
 * The phone is read at a glance, in a spare minute, so a heading has to be
 * short enough to take in without reading: a verb, the thing, the person.
 * The model is asked for exactly that; this is the safety net for when it
 * writes a sentence anyway. It never rewrites a heading the user typed, only
 * ones the app captured.
 *
 * Deterministic and pure. The PM workspace applies the same idea to its own
 * headings, so a task reads the same on both.
 */
object TaskTitle {

    /**
     * The longest heading kept whole (v1.47: 120, was 60). The model is asked
     * for 30 to 50 characters; a heading that runs longer is still shown in
     * full rather than ending in "…", which hid the very word that said what
     * the task was. Only a runaway sentence is cut, and then the whole text is
     * kept in the notes (see IntakeFunnel).
     */
    const val MAX = 120

    private val LABEL = Regex(
        "^(?:task|to-?do|to do|reminder|action(?: item)?|note)\\s*[:\\-\\u2013]\\s*",
        RegexOption.IGNORE_CASE,
    )

    private val POLITE_FRONT = Regex(
        "^(?:please|pls|plz+|kindly|can you|could you|would you|will you|don't forget to|dont forget to|" +
            "remember to)(?![\\p{L}\\p{N}])[\\s,]*",
        RegexOption.IGNORE_CASE,
    )

    private val TRAILING = Regex(
        "[\\s,;:.!?\\u0964\\-\\u2013]*(?:(?<![\\p{L}])(?:please|pls|plz|kindly))?[\\s,;:.!?\\u0964\\-\\u2013]*$",
        RegexOption.IGNORE_CASE,
    )

    /** The heading to store for a captured [raw] title. */
    fun tidy(raw: String): String {
        val plain = Normalize.tidyTitle(raw)
        var t = plain
        // A few passes: "Task: please send" needs both the label and the politeness off.
        repeat(3) {
            val before = t
            t = t.replace(LABEL, "").replace(POLITE_FRONT, "").trim()
            if (t == before) return@repeat
        }
        t = t.replace(TRAILING, "").trim()
        // Never end up with nothing, or with a stub: keep what was given.
        if (t.length < 3 || t.none { it.isLetterOrDigit() }) return clip(plain)
        return clip(t.replaceFirstChar { it.uppercase() })
    }

    /** Cut at a word, never in the middle of one. */
    fun clip(title: String): String = fit(title, MAX)

    /** [title], cut at a word when it is longer than [max]. */
    fun fit(title: String, max: Int): String {
        if (title.length <= max) return title
        val head = title.take(max - 1)
        val cut = head.substringBeforeLast(' ', missingDelimiterValue = head)
        return cut.trimEnd(',', ';', ':', '-', '(', ' ') + "…"
    }
}
