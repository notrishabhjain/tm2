package com.taskmind.core

/**
 * The places a notification, the widget or a launcher shortcut may open.
 *
 * The main screen can be started by any app on the phone, so what it is asked
 * to open is checked against this list and anything else opens Today. Pure.
 */
object EntryRoute {

    private val EXACT = setOf("tasks", "status", "review", "new", "dump", "twin", "twin|plan", "twin|week", "missed")
    private val TASK = Regex("""(task/|twin\|nudge:)[A-Za-z0-9_-]{1,64}""")
    private const val DUMP = "dump|"
    private const val PERSON = "person/"
    private const val MAX = 300

    /** [route] when it is one of ours, otherwise null. */
    fun clean(route: String?): String? = route?.takeIf {
        it in EXACT ||
            TASK.matches(it) ||
            (it.length <= MAX && (it.startsWith(DUMP) || (it.startsWith(PERSON) && it.indexOf('/', PERSON.length) < 0)))
    }
}
