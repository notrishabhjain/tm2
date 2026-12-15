package com.taskmind.intake

import com.taskmind.core.SourceType
import com.taskmind.tagging.AutoTagger

/**
 * What a task notification says and which buttons it carries (v1.39).
 *
 * Kept apart from the Android code so the wording can be tested. The rule
 * behind it: a notification about a captured task should let the user settle
 * it there and then - put it on the list, say it is the other person's, or say
 * it is not a task at all - so the app never becomes one more list to go
 * through later.
 */
object AlertCopy {

    enum class Kind {
        /** A new task of the user's, waiting in the Inbox or already on the list. */
        NEW,

        /** From a priority person or group: on the list already, heads-up. */
        PRIORITY,

        /** The other person owes it; the user only chases. */
        WAITING,

        /** The model could not tell who does it. */
        UNCLEAR,
    }

    enum class Action(val label: String) {
        /** Takes it out of the Inbox onto the list. */
        ADD("Add to list"),

        /** Same as [ADD], worded for a promise someone made the user. */
        KEEP("Keep"),
        DONE("Done"),

        /** It is the other person's: becomes a Waiting on task. */
        THEIRS("Theirs"),

        /** It is the user's after all. */
        MINE("Mine"),

        /** Not a task: deleted, and counted against the sender's chat. */
        NOT_A_TASK("Not a task"),
    }

    fun kind(alert: TaskAlert): Kind = when {
        alert.unclearOwner -> Kind.UNCLEAR
        alert.waiting -> Kind.WAITING
        alert.priority -> Kind.PRIORITY
        else -> Kind.NEW
    }

    /** At most three buttons: Android shows no more. */
    fun actions(alert: TaskAlert): List<Action> = when (kind(alert)) {
        Kind.UNCLEAR -> listOf(Action.MINE, Action.THEIRS, Action.NOT_A_TASK)
        Kind.WAITING -> listOf(if (alert.inbox) Action.KEEP else Action.DONE, Action.MINE, Action.NOT_A_TASK)
        Kind.PRIORITY, Kind.NEW -> listOf(if (alert.inbox) Action.ADD else Action.DONE, Action.THEIRS, Action.NOT_A_TASK)
    }

    /**
     * The first line: what kind of thing this is and who it is about.
     * [due] is the due date already worded for people ("today 5:00 pm").
     */
    fun heading(alert: TaskAlert, due: String? = null): String = buildString {
        val who = alert.from
        when (kind(alert)) {
            Kind.UNCLEAR -> {
                append("Yours or theirs?")
                who?.let { append(" - ").append(it) }
            }
            Kind.WAITING -> {
                append("To chase")
                who?.let { append(" - ").append(it).append(" owes you") }
            }
            Kind.PRIORITY -> {
                append("Priority")
                who?.let { append(" - ").append(it) }
            }
            Kind.NEW -> {
                append("New task")
                who?.let { append(" from ").append(it) }
            }
        }
        due?.takeIf { it.isNotBlank() }?.let { append(" - due ").append(it.replaceFirstChar { c -> c.lowercase() }) }
    }

    /**
     * Who a capture came from, as a person would say it: "Priya", "Rahul in
     * Vendors". A call's label ("Call with Priya - 14:32") gives "Priya", not
     * "Call with Priya".
     */
    fun from(sourceType: SourceType, sourceLabel: String?): String? {
        if (sourceType == SourceType.MANUAL || sourceLabel.isNullOrBlank()) return null
        val parsed = AutoTagger.parseLabel(sourceType, sourceLabel)
        val person = parsed.person
        val group = parsed.group
        return when {
            person != null && group != null -> "$person in $group"
            person != null -> person
            group != null -> group
            else -> null
        }
    }

    /** Where it was heard, for the small line at the top: "WhatsApp", "Call", "Email". */
    fun source(sourceType: SourceType, sourceApp: String?): String? = when (sourceType) {
        SourceType.CALL -> "Call"
        SourceType.EMAIL -> "Email"
        SourceType.MANUAL -> null
        else -> when (sourceApp) {
            null -> null
            "com.whatsapp" -> "WhatsApp"
            "com.whatsapp.w4b" -> "WhatsApp Business"
            "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging" -> "Messages"
            "com.google.android.gm" -> "Gmail"
            "org.telegram.messenger" -> "Telegram"
            "com.slack" -> "Slack"
            "com.microsoft.teams" -> "Teams"
            else -> null
        }
    }

    /** The line under a reminder's title: when it is due, and who it is with. */
    fun reminderLine(due: String?, from: String?, source: String?, waiting: Boolean): String {
        val parts = mutableListOf<String>()
        due?.takeIf { it.isNotBlank() }?.let { parts += "Due " + it.replaceFirstChar { c -> c.lowercase() } }
        if (from != null) {
            parts += when {
                waiting -> "$from owes you"
                source != null -> "$from on $source"
                else -> from
            }
        }
        return parts.joinToString(" · ").ifEmpty { "Reminder" }
    }
}
