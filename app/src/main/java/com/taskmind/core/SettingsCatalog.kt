package com.taskmind.core

/**
 * What can be found by searching Settings (v1.55).
 *
 * [page] is the name of the settings page and [anchor] the block on it that a
 * result scrolls to. A test reads the settings screen and fails if an anchor
 * named here is not on it, or a block there is missing from here.
 */
object SettingsCatalog {

    data class Entry(val title: String, val page: String, val anchor: String, val words: String = "")

    val entries: List<Entry> = listOf(
        Entry("About you", "PROFILE", "about", "role work description draft from my chats"),
        Entry("What people call you", "PROFILE", "names", "your name nickname mention handle phone number"),

        Entry("Priority people and groups", "PEOPLE", "priority", "vip important boss urgent alert"),
        Entry("Group chats", "PEOPLE", "groups", "group messages only when involved mentioned"),
        Entry("Always read or never read a group", "PEOPLE", "group_rules", "block ignore mute watch"),
        Entry("Work and personal", "PEOPLE", "sorting", "people and chats profile classify sort"),

        Entry("Which apps to read", "MESSAGES", "apps", "whatsapp sms telegram notifications capture from messages"),
        Entry("Instant first read", "HOW_MANY", "how_many", "on the phone quick fast"),
        Entry("Email", "MESSAGES", "email", "mail gmail outlook mailbox imap app password"),

        Entry("Call capture", "CALLS", "calls", "recordings folder recent calls paste transcript short calls brief me"),
        Entry("Call transcription provider", "CALLS", "asr", "speech to text sarvam whisper language hindi key"),
        Entry("Transcribe calls on this phone", "CALLS", "offline_calls", "offline tinyasr download private"),

        Entry("WhatsApp history", "HISTORY", "history", "import backup chat export past messages"),
        Entry("Search by meaning", "HISTORY", "meaning", "model download ask twin find conversation"),

        Entry("How many tasks", "HOW_MANY", "how_many", "fewer balanced more strict confidence"),
        Entry("Rules", "HOW_MANY", "rules", "learned never tasks ideas"),
        Entry("Accuracy thresholds", "HOW_MANY", "accuracy", "create ask maybes second opinion reset confidence fine tuning"),

        Entry("Routines", "ROUTINES", "routines", "repeat recurring bills renewals refills"),
        Entry("Categories", "ROUTINES", "areas", "areas work personal tags file under"),

        Entry("Colour, text size and theme", "LOOK", "look", "dark light mode font spacing appearance accent"),

        Entry("Swipe on a task", "ALERTS", "swipe", "gesture left right delete snooze done"),
        Entry("Daily brief and reminders", "ALERTS", "brief", "notifications morning evening weekly review chase meetings calendar"),
        Entry("Home screen widget", "ALERTS", "widget", "scroll"),

        Entry("Lock the app", "PRIVACY", "lock", "fingerprint face screen lock screenshots security hide"),
        Entry("Permission to send text to AI", "PRIVACY", "consent", "privacy cloud consent"),
        Entry("Keeping and deleting", "DATA", "retention", "erase delete recordings how long days wipe fresh start"),
        Entry("Web access", "DATA", "web", "sync laptop supabase browser pm sign in"),
        Entry("Export and restore", "DATA", "data", "backup json file download import safety copy your data"),

        Entry("AI provider and key", "AI", "llm", "api key model base url groq gemini extraction test connection"),
        Entry("Backup AI provider", "AI", "backup_llm", "second fallback rate limit key"),

        Entry("App health and diagnostics", "HEALTH", "health", "not working self-test log model calls prompts recordings permissions autostart"),
        Entry("Updates", "HEALTH", "updates", "version upgrade check daily wifi"),
    )

    /** Entries matching every word typed; matches in the title come first. */
    fun search(query: String): List<Entry> {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return entries
            .filter { e -> words.all { "${e.title} ${e.words}".lowercase().contains(it) } }
            .sortedBy { e -> if (words.all { e.title.lowercase().contains(it) }) 0 else 1 }
    }
}
