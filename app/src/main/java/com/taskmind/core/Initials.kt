package com.taskmind.core

/**
 * The letters on a person's round badge, and which colour it gets (v1.39).
 *
 * A face for every name makes a list of people and their tasks scannable: you
 * find Priya by her orange "PS" before you read a word. The colour comes from
 * the name, so the same person has the same badge on every screen.
 */
object Initials {

    private val HONORIFICS = setOf("ji", "sir", "madam", "mam", "bhai", "bhaiya", "didi", "sahab", "saab", "mr", "mrs", "ms", "dr")

    /** "Priya Sharma" -> "PS", "Sharma Ji" -> "S", "+91 98765 43210" -> "#". */
    fun of(name: String): String {
        val words = name.trim()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() && it.lowercase() !in HONORIFICS }
        if (words.isEmpty()) return "?"
        if (words.all { w -> w.all { it.isDigit() } }) return "#"
        val letters = words.filter { w -> w.first().isLetter() }
        if (letters.isEmpty()) return "#"
        val first = letters.first().first().uppercaseChar()
        val last = if (letters.size > 1) letters.last().first().uppercaseChar().toString() else ""
        return "$first$last"
    }

    /** Which of [count] badge colours [name] gets; the same name always gets the same one. */
    fun tone(name: String, count: Int): Int {
        if (count <= 0) return 0
        val key = name.trim().lowercase()
        return Math.floorMod(key.hashCode(), count)
    }
}
