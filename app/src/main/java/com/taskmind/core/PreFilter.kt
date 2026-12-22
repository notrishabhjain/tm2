package com.taskmind.core

/**
 * Spec 10.3 - reject before any inference.
 *
 * Cheap, deterministic, free. It rejects the large majority of notifications
 * and is the main defence against a cloud-first design turning into a runaway
 * bill.
 *
 * Aimed at HIGH RECALL of real tasks: reject only on a matched rule, never on
 * general uncertainty. Every rejection names the rule that fired so a false
 * reject is diagnosable from the activity log alone.
 */
object PreFilter {

    const val MIN_TEXT_LENGTH = 8

    /** Everything the filter needs, with no Android types, so it is testable. */
    data class Input(
        val packageName: String,
        val senderKey: String,
        val text: String,
        val isGroupSummary: Boolean = false,
        /**
         * True when the text came from a single MessagingStyle entry with its
         * own sender, rather than from the notification's summary fields.
         */
        val hasResolvedMessage: Boolean = false,
        val isOngoing: Boolean = false,
        val isMediaStyle: Boolean = false,
        val isAllowListed: Boolean = true,
        val fingerprintSeen: Boolean = false,
        val ownPackageName: String = "com.taskmind",
        /** A group chat rather than a one-to-one conversation. */
        val isGroup: Boolean = false,
        /** What to do about groups. Ignored entirely when [isGroup] is false. */
        val groupPolicy: GroupPolicy = GroupPolicy.EVERYTHING,
        /** From [Mention]: is there positive reason to think this concerns the user. */
        val mention: Mention.Result = Mention.Result(false, false, false),
        /**
         * The phone's own rules read an ask or a promise in it (QuickRead,
         * group mention rule set aside) (v1.41). In a group, an ask that names
         * nobody - "please share the deck by 5" - may well be for the user,
         * and is passed on for the model to judge rather than skipped.
         */
        val looksLikeAsk: Boolean = false,
    )

    /**
     * How much of a group chat is worth reading.
     *
     * The rest of this filter rejects only what is definitely not a task. This
     * one rejects things that MIGHT be, and that is a deliberate exception:
     * in a work group most messages are two other people talking, and a task
     * created from one of those costs a deletion every time, every day. The
     * cost of the opposite mistake is bounded by the per-group override: a
     * group where everything really does concern the user is set back to
     * EVERYTHING and behaves exactly as it always has.
     */
    enum class GroupPolicy(val label: String, val explanation: String) {
        EVERYTHING(
            "Read every message",
            "How TaskMind behaved before. Accurate, and noisy in busy groups.",
        ),
        ADDRESSED_TO_ME(
            "Only when I'm involved",
            "Your name, an @mention of you, or a message to the whole group. " +
                "Colleagues asking each other for updates are skipped.",
        ),
        NEVER(
            "Ignore group chats",
            "One-to-one messages and calls are still read.",
        ),
        ;

        companion object {
            /** A stored name that no longer matches an entry falls back rather than crashing. */
            fun byName(name: String?): GroupPolicy? = entries.firstOrNull { it.name == name }
        }
    }

    sealed interface Verdict {
        data object Pass : Verdict
        data class Reject(val rule: String, val detail: String? = null) : Verdict
    }

    private val SYSTEM_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.miui.securitycenter",
        "com.miui.powerkeeper",
        "com.google.android.gms",
    )

    /**
     * A one-time code sent by a machine (v1.48): the number and the code word
     * sit in a machine's phrasing. A number and the word "code" anywhere in
     * the same message used to be enough, which threw away "please verify the
     * invoice 45012" and "share the promo code sheet for 2027".
     */
    private val OTP = Regex(
        "\\b(?:otp|one[- ]time (?:password|passcode|code|pin)|(?:verification|security|login|sign[- ]?in|authentication|confirmation) code)\\b" +
            "(?:\\s+(?:for|to)\\b[^.\\n]{0,40})?\\s*(?:is|hai|:|-|=)?\\s*\\d{4,8}\\b" +
            "|\\b\\d{4,8}\\s+(?:is|hai)\\s+(?:the|your|aapka|apka)?[^.\\n]{0,30}\\b(?:otp|code|passcode|password|pin)\\b" +
            "|\\b\\d{4,8}\\b[^\\n]{0,80}(?:do not share|don't share|never share|kisi ko na bat)" +
            "|(?:do not share|don't share|never share|kisi ko na bat)[^\\n]{0,80}\\b\\d{4,8}\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A bank's own alert (v1.48): money moved, and the masked account or the
     * balance that only a bank writes. "4,500 debited, please check why" from
     * a colleague has neither, and is read.
     */
    private val BANK_MOVED = Regex("\\b(?:debited|credited|withdrawn|spent)\\b", RegexOption.IGNORE_CASE)
    private val BANK_MARK = Regex(
        "(?:a/c|acct?|account|card)\\s*(?:no\\.?|number|ending(?: in)?)?\\s*[x*]+\\s*\\d{2,}|avl\\.? bal|available balance|upi ref|ref no",
        RegexOption.IGNORE_CASE,
    )

    /** A shop or courier saying where a parcel is, in its own set phrases. */
    private val DELIVERY = Regex(
        "\\b(?:your|the) (?:\\w+ )?(?:order|package|shipment|parcel)\\b[^.\\n]{0,40}" +
            "\\b(?:shipped|delivered|dispatched|out for delivery|placed|confirmed|arriving)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Somebody asking for something. A courier's "please" costs one request; a colleague's, unread, costs a task. */
    private val ASKS = Regex("\\b(?:please|pls|plz|kindly|can you|could you|check with|kar ?do|kr ?do|kar dena|bhej ?do)\\b", RegexOption.IGNORE_CASE)

    /** India's registered SMS headers: VM-HDFCBK, and since 2025 VM-HDFCBK-S. */
    private val DLT_HEADER = Regex("^[A-Z]{2}-[A-Z0-9]{3,9}(?:-[TSPG])?$")

    /** Whole names, not parts of one: "Infosys HR" and "Updates from Priya" are people. */
    private val AUTOMATED_SENDER = Regex(
        "\\b(?:no-?reply|do-?not-?reply)\\b|^(?:alerts?|info|updates?|notifications?)$",
        RegexOption.IGNORE_CASE,
    )

    /** "ok", "thanks", "haan ji": short, and never an ask. */
    private val SHORT_CHATTER = Regex(
        "^(?:ok(?:ay)?|k|hmm+|ha+n*|ji|yes|yep|no|nahi|noted|sure|thx|ty|thanks|hi|hey|hello|bye|gm|gn|done|nice|great|good|lol|haha+|sir|bhai|mam|maam|man|bro)(?:\\s+(?:ok(?:ay)?|ji|sir|bhai|mam|maam|bro|noted|sure|thanks|done))*[\\s.!?]*$",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Too short to be worth a request. Two short words can be an ask - "Call
     * me", "sign it" - so under [MIN_TEXT_LENGTH] only a single word or plain
     * chatter is skipped (v1.48).
     */
    fun tooShort(text: String): Boolean {
        val t = text.trim()
        if (t.length >= MIN_TEXT_LENGTH) return false
        if (SHORT_CHATTER.matches(t)) return true
        val words = t.split(Regex("\\s+")).filter { w -> w.any { it.isLetter() } }
        return words.size < 2 || t.length < 5
    }

    /**
     * Explicit advertising markers only.
     *
     * A Telegram post ("Transform your backyard with our cozy FIRE PITS ...
     * #ad InsideAd") reached the model on the device and cost a request. The
     * temptation is to add "buy now", "% off" and similar, but those appear in
     * genuine work messages - "unko 10% off de dena" is a real commitment - and
     * the filter's bias is to reject only on a rule it can name. Every pattern
     * here is something a colleague would not write to another person.
     */
    private val PROMOTIONAL = Regex(
        "#ad\\b|#sponsored|#promo\\b|#advertisement|sponsored (?:post|by)|promoted by|" +
            "to unsubscribe|unsubscribe (?:here|link)|reply stop|t&c apply|terms (?:&|and) conditions apply|limited time offer|" +
            "offer ends|sale ends|shop now",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The subset of rules that depend on nothing but the package name.
     *
     * Split out so the caller can apply them before it does the work of pulling
     * text out of the notification: an app nobody asked to watch should not
     * cost a text extraction or a log line.
     */
    fun evaluatePackage(
        packageName: String,
        isAllowListed: Boolean,
        ownPackageName: String = "com.taskmind",
    ): Verdict {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return Verdict.Reject("empty package")
        if (pkg == ownPackageName) return Verdict.Reject("own package")
        if (pkg in SYSTEM_PACKAGES || pkg.startsWith("com.android.") || pkg.startsWith("com.miui.")) {
            return Verdict.Reject("system package", pkg)
        }
        if (!isAllowListed) return Verdict.Reject("package not on allow-list", pkg)
        return Verdict.Pass
    }

    fun evaluate(input: Input): Verdict {
        val packageVerdict = evaluatePackage(
            packageName = input.packageName,
            isAllowListed = input.isAllowListed,
            ownPackageName = input.ownPackageName,
        )
        if (packageVerdict is Verdict.Reject) return packageVerdict

        // A group summary is normally the rolled-up "3 new messages" banner that
        // sits alongside the real per-conversation notifications, and taking it
        // would create one task per bundled message.
        //
        // But not always. On the device a plain "Please call Rahul tomorrow at
        // 4 PM" arrived ONLY as a summary, three times, and was thrown away
        // three times - precisely the kind of commitment this app exists to
        // catch. When the summary carries a single resolved MessagingStyle
        // entry it is not a roll-up: it names one sender and one message, and
        // it produces the same sourceRef as the individual notification would,
        // so the existing duplicate check absorbs whichever arrives second.
        if (input.isGroupSummary && !input.hasResolvedMessage) {
            return Verdict.Reject("group summary")
        }
        if (input.isOngoing) return Verdict.Reject("ongoing event")
        if (input.isMediaStyle) return Verdict.Reject("media notification")

        val text = input.text.trim()
        if (text.isEmpty()) return Verdict.Reject("empty text")
        if (tooShort(text)) return Verdict.Reject("text shorter than $MIN_TEXT_LENGTH chars")

        if (OTP.containsMatchIn(text)) return Verdict.Reject("otp/verification pattern")
        if (BANK_MOVED.containsMatchIn(text) && BANK_MARK.containsMatchIn(text)) {
            return Verdict.Reject("transactional pattern: bank alert", BANK_MARK.find(text)?.value)
        }
        DELIVERY.find(text)?.takeUnless { ASKS.containsMatchIn(text) }?.let { return Verdict.Reject("transactional pattern: delivery update", it.value) }
        if (PROMOTIONAL.containsMatchIn(text)) {
            val hit = PROMOTIONAL.find(text)?.value
            return Verdict.Reject("promotional content", hit)
        }

        val sender = input.senderKey.trim()
        if (sender.isNotEmpty()) {
            if (DLT_HEADER.matches(sender)) return Verdict.Reject("DLT sender header", sender)
            if (AUTOMATED_SENDER.containsMatchIn(sender)) return Verdict.Reject("automated sender name", sender)
        }

        if (input.fingerprintSeen) return Verdict.Reject("fingerprint seen within 7 days")

        val groupVerdict = evaluateGroup(input)
        if (groupVerdict is Verdict.Reject) return groupVerdict

        return Verdict.Pass
    }

    /**
     * Which policy actually applies to one conversation.
     *
     * Pure, and separated from [evaluate], because the interesting part is the
     * order of the exceptions rather than the rule itself:
     *
     *  - a one-to-one chat is never filtered by group rules
     *  - a group the user marked "always watch" beats everything
     *  - a group they marked "ignore" comes next
     *  - and if they have not told the app what they are called, the whole
     *    feature stands down. "Only when I'm involved" with no names to look
     *    for would reject every group message on the phone, silently. That is
     *    worse than the noise it was meant to fix.
     */
    fun resolveGroupPolicy(
        isGroup: Boolean,
        groupName: String?,
        chosen: GroupPolicy,
        ownNames: Set<String>,
        alwaysWatch: Set<String>,
        neverWatch: Set<String>,
    ): GroupPolicy {
        if (!isGroup) return GroupPolicy.EVERYTHING
        val name = groupName?.trim().orEmpty()
        if (name.isNotEmpty()) {
            if (alwaysWatch.any { it.equals(name, ignoreCase = true) }) return GroupPolicy.EVERYTHING
            if (neverWatch.any { it.equals(name, ignoreCase = true) }) return GroupPolicy.NEVER
        }
        if (chosen == GroupPolicy.ADDRESSED_TO_ME && ownNames.none { it.isNotBlank() }) {
            return GroupPolicy.EVERYTHING
        }
        return chosen
    }

    /**
     * The group rule, last, so a message it would have let through has already
     * been judged on everything else and the log line names the real reason.
     *
     * It runs only for group conversations. A one-to-one message is by
     * definition addressed to the user and is never touched here.
     */
    fun evaluateGroup(input: Input): Verdict {
        if (!input.isGroup) return Verdict.Pass
        return when (input.groupPolicy) {
            GroupPolicy.EVERYTHING -> Verdict.Pass
            GroupPolicy.NEVER -> Verdict.Reject("group chat ignored by policy")
            GroupPolicy.ADDRESSED_TO_ME ->
                if (input.mention.forMe || (input.looksLikeAsk && !input.mention.namesSomeoneElse)) {
                    Verdict.Pass
                } else {
                    Verdict.Reject(
                        "group message not addressed to you",
                        if (input.mention.namesSomeoneElse) "names someone else" else "no mention of you",
                    )
                }
        }
    }

    /**
     * Spec 10.3 default allow-list. The settings screen adds to this from the
     * set of packages that have actually posted a notification since install.
     */
    val DEFAULT_ALLOWED_PACKAGES: Set<String> = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        "org.telegram.messenger",
        "org.thoughtcrime.securesms",
        "com.miui.smsextra",
    )
}
