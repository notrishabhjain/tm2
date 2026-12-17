package com.taskmind.core

/**
 * What sort of thing a task is: a plain task, a commitment (a promise made or
 * received), a deliverable (a thing you hand over) or a follow-up (a chase).
 *
 * The same rules the PM workspace applies (`pm_classify_task` in its database),
 * so a task carries one label on the phone and on the web. Derived from the
 * words, never stored: it labels every task already on the phone, and a rule
 * change re-labels yesterday's tasks, with no database change.
 *
 * Order matters. A chase is a follow-up even when it names a document, and a
 * promise beats a document it mentions. Pure Kotlin, so it is unit-tested on a
 * plain JVM.
 */
object TaskKind {

    enum class Kind(val label: String) {
        TASK("task"),
        COMMITMENT("commitment"),
        DELIVERABLE("deliverable"),
        FOLLOWUP("follow-up"),
    }

    private val FOLLOWUP_START = Regex(
        "^\\s*(follow[ -]?up|chase|ping|nudge|remind(?! me\\b)|check in with|check with|circle back|" +
            "touch base|get back to|revert to|call back|reach out|waiting (on|for)|awaiting|escalate to|" +
            "status (check|update) (from|with)|any update (from|on))\\b",
    )

    private val FOLLOWUP_ANYWHERE = listOf(
        Regex(
            "\\b(follow[ -]?ups?|chase up|chasing|awaiting|yet to (hear|receive|get)|" +
                "no (response|reply|update) from|pending (from|with))\\b",
        ),
        Regex("\\b(follow ?up karna|yaad dila(na|o)|\\w+ se (puchna|poochna|pata karna))\\b"),
    )

    private val COMMITMENT = listOf(
        Regex(
            "\\b(promised|promise to|committed to|commitment|i owe|owes me|" +
                "i will (send|share|revert|get back|confirm|deliver|provide|submit|finish|complete)|" +
                "i'll (send|share|revert|get back|confirm|deliver|provide|submit|finish|complete)|" +
                "assured|agreed to|gave (my|a) word|told \\w+ (i|we) (would|will))\\b",
        ),
        Regex("\\b\\w+ (will|shall) (send|share|revert|confirm|provide|come back|get back|deliver|submit)\\b"),
        Regex(
            "\\b(bola|bol diya|kaha|degi|dega|denge|bhej degi|bhej dega|bhejegi|bhejega|promise kiya|" +
                "wada kiya|kar dunga|kar dungi|bhej dunga|bhej dungi|de dunga|de dungi|karke dunga|" +
                "karke dungi|kar dega|kar degi|kar denge|karke dega|karke degi)\\b",
        ),
    )

    /** Titles that start with an action on somebody else's work are plain tasks. */
    private val NOT_A_DELIVERABLE_START = Regex(
        "^\\s*(review|read|approve|check|go through|look at|test|fix|call|pay|book|buy|schedule|attend|" +
            "meet|reply|respond|discuss|talk to|ask|confirm|decide|align|sync with|catch up)\\b",
    )

    private val DELIVERABLE_NOUN = Regex(
        "\\b(brd|prd|frs|srs|spec|specs|specification|roadmap|proposal|deck|ppt|pptx|presentation|rfp|sow|" +
            "charter|business case|runbook|playbook|whitepaper|release notes|status pack|go-?live|sign-?off|" +
            "milestone|mvp|one-?pager|rca|post-?mortem|design doc|hld|lld|sop|test plan|release plan|" +
            "user stories|case study|approach note)\\b",
    )

    private val DOCUMENT_NOUN = Regex(
        "\\b(report|document|doc|docs|dashboard|demo|launch|release|slides|prototype|mock-?ups?|" +
            "wireframes?|minutes|user manual|training material|brief|summary|handbook|faq|newsletter|" +
            "architecture|api doc|status update|checklist|template|" +
            "(project|rollout|cutover|test|release|launch|migration) plan)\\b",
    )

    private val MAKE_VERB = Regex(
        "\\b(prepare|prep|draft|write|create|build|send|submit|deliver|publish|ship|finali[sz]e|" +
            "complete|present|share|design|produce|compile|put together|make)\\b",
    )

    /**
     * The label for a task. [waiting] is true when the next move is somebody
     * else's (the task is in the Waiting-on list, or tagged "waiting-on").
     */
    fun classify(title: String, notes: String? = null, waiting: Boolean = false): Kind {
        val t = title.lowercase()
        val all = (title + " " + notes.orEmpty()).lowercase()

        if (waiting) return Kind.FOLLOWUP
        if (FOLLOWUP_START.containsMatchIn(t) || FOLLOWUP_ANYWHERE.any { it.containsMatchIn(t) }) {
            return Kind.FOLLOWUP
        }
        if (COMMITMENT.any { it.containsMatchIn(all) }) return Kind.COMMITMENT
        if (!NOT_A_DELIVERABLE_START.containsMatchIn(t)) {
            if (DELIVERABLE_NOUN.containsMatchIn(t)) return Kind.DELIVERABLE
            if (DOCUMENT_NOUN.containsMatchIn(t) && MAKE_VERB.containsMatchIn(t)) return Kind.DELIVERABLE
        }
        return Kind.TASK
    }

    /** The tag worth showing on a row: nothing for a plain task, the label for the rest. */
    fun tagFor(title: String, notes: String? = null, waiting: Boolean = false): String? =
        classify(title, notes, waiting).takeIf { it != Kind.TASK }?.label
}
