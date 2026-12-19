package com.vaishnav.safenet.domain

/**
 * SafeNet incident levels.
 * L1 check-in, L2 silent SOS, L3 emergency, L4 critical.
 * Escalation is time + signal based and always gives the user a stand-down path.
 */
enum class IncidentLevel(val value: Int, val label: String, val status: String) {
    L1(1, "L1 · Check-in", "check"),
    L2(2, "L2 · Silent SOS", "silent_sos"),
    L3(3, "L3 · Emergency", "emergency"),
    L4(4, "L4 · Critical", "critical");

    fun next(): IncidentLevel = entries.getOrElse(ordinal + 1) { L4 }

    companion object {
        fun fromValue(v: Int): IncidentLevel = entries.firstOrNull { it.value == v } ?: L1
    }
}

object IncidentLogic {
    /** Guardian Call outcome decides the first level. Silence is treated as need. */
    fun levelForGuardianCall(answeredSafe: Boolean, saidHelp: Boolean, silent: Boolean): IncidentLevel? = when {
        answeredSafe -> null // "main theek hoon" -> no incident / stand down
        saidHelp -> IncidentLevel.L3
        silent -> IncidentLevel.L2
        else -> IncidentLevel.L1
    }

    /** Unacknowledged incidents escalate: L1 3min, L2 2min, L3 2min, then L4. */
    fun escalateIfUnacknowledged(level: IncidentLevel, minutesSinceStart: Long, acknowledged: Boolean): IncidentLevel {
        if (acknowledged) return level
        val threshold = when (level) {
            IncidentLevel.L1 -> 3L
            IncidentLevel.L2 -> 2L
            IncidentLevel.L3 -> 2L
            IncidentLevel.L4 -> Long.MAX_VALUE
        }
        return if (minutesSinceStart >= threshold) level.next() else level
    }

    /** Journey overdue: grace period first, then check-in, then silent SOS. */
    fun levelForOverdueJourney(minutesOverdue: Long): IncidentLevel? = when {
        minutesOverdue < 5 -> null
        minutesOverdue < 15 -> IncidentLevel.L1
        minutesOverdue < 30 -> IncidentLevel.L2
        else -> IncidentLevel.L3
    }

    fun isValidIndianMobile(raw: String): Boolean {
        val digits = raw.filter { it.isDigit() }.removePrefix("91").let {
            if (it.length == 11 && it.startsWith("0")) it.drop(1) else it
        }
        return digits.length == 10 && digits.first() in '6'..'9'
    }

    fun normalizeIndianMobile(raw: String): String {
        var digits = raw.filter { it.isDigit() }
        if (digits.length == 11 && digits.startsWith("0")) digits = digits.drop(1)
        if (digits.length == 10) digits = "91$digits"
        return "+$digits"
    }
}

// ---------------------------------------------------------- fall takeover
enum class FallCountdownDecision { WAIT, CANCELLED_SAFE, HELP_NOW, TAKEOVER }

/**
 * Pure decision for the suspected-fall countdown. A safe response always
 * wins, an explicit help request fires immediately, and expiry with no
 * safe response means Iris takes over automatically (L3). There is no
 * "do nothing" outcome once the countdown has started.
 */
object FallTakeoverLogic {
    const val COUNTDOWN_MS = 30_000L

    fun decide(
        nowMs: Long,
        deadlineMs: Long,
        safeResponse: Boolean,
        helpRequested: Boolean
    ): FallCountdownDecision = when {
        safeResponse -> FallCountdownDecision.CANCELLED_SAFE
        helpRequested -> FallCountdownDecision.HELP_NOW
        deadlineMs <= 0L -> FallCountdownDecision.WAIT // no countdown running
        nowMs >= deadlineMs -> FallCountdownDecision.TAKEOVER
        else -> FallCountdownDecision.WAIT
    }

    fun remainingSeconds(nowMs: Long, deadlineMs: Long): Long =
        if (deadlineMs <= nowMs) 0L else (deadlineMs - nowMs + 999L) / 1_000L

    /**
     * Countdown decision from a recognised voice answer. Safe / stand-down
     * always cancels (even after the deadline — the user just spoke), help
     * fires now, status/unknown changes nothing and the clock decides.
     */
    fun decideForVoiceAnswer(
        nowMs: Long,
        deadlineMs: Long,
        answer: VoiceAnswer
    ): FallCountdownDecision = when (answer) {
        VoiceAnswer.SAFE, VoiceAnswer.STAND_DOWN -> FallCountdownDecision.CANCELLED_SAFE
        VoiceAnswer.HELP -> FallCountdownDecision.HELP_NOW
        VoiceAnswer.STATUS, VoiceAnswer.UNKNOWN ->
            decide(nowMs, deadlineMs, safeResponse = false, helpRequested = false)
    }

    /** Incident level a countdown decision creates, or null for none. */
    fun levelForDecision(decision: FallCountdownDecision): IncidentLevel? = when (decision) {
        FallCountdownDecision.HELP_NOW, FallCountdownDecision.TAKEOVER -> IncidentLevel.L3
        FallCountdownDecision.WAIT, FallCountdownDecision.CANCELLED_SAFE -> null
    }

    /** A countdown missed while the process was dead still takes over,
     *  but a very stale one is dropped instead of firing hours later. */
    fun missedCountdownAction(nowMs: Long, deadlineMs: Long, maxLateMs: Long = 10 * 60_000L): FallCountdownDecision = when {
        deadlineMs <= 0L -> FallCountdownDecision.WAIT
        nowMs < deadlineMs -> FallCountdownDecision.WAIT // still running
        nowMs - deadlineMs <= maxLateMs -> FallCountdownDecision.TAKEOVER
        else -> FallCountdownDecision.CANCELLED_SAFE // too stale: clear, do not fire
    }
}

// ------------------------------------------------- guardian contact order
data class GuardianContact(
    val guardianId: String,
    val name: String,
    val phone: String,
    val priority: Int
)

enum class SmsMode { DIRECT, QUEUE_INTENT }

/**
 * Order + wording for Iris contacting ALL guardians during a takeover.
 * Pure so the priority sequence, SMS gate and message text are unit-tested
 * without Android telephony.
 */
object GuardianContactLogic {

    /**
     * Priority order (then name for stability), de-duplicated by phone
     * number so the same person added twice is not SMS-spammed; the
     * highest-priority entry wins. Guardians with a blank phone stay in
     * the sequence (dispatch is still requested/audited for them) but
     * their SMS step is recorded as an invalid number.
     */
    fun buildSequence(guardians: List<GuardianContact>): List<GuardianContact> {
        val sorted = guardians.sortedWith(compareBy({ it.priority }, { it.name.lowercase() }))
        val seenPhones = mutableSetOf<String>()
        return sorted.filter { g ->
            val key = g.phone.filter { it.isDigit() }.takeLast(10)
            if (key.isEmpty()) true else seenPhones.add(key)
        }
    }

    /**
     * Guardians still to contact in this cycle, in sequence order.
     * Acknowledgement stops everything: once any guardian has acknowledged,
     * the remaining sequence is empty even if some guardians were never
     * contacted — Iris does not keep alerting the circle after help is
     * confirmed on the way.
     */
    fun remainingSequence(
        sequence: List<GuardianContact>,
        contactedGuardianIds: Set<String>,
        acknowledged: Boolean
    ): List<GuardianContact> =
        if (acknowledged) emptyList()
        else sequence.filter { it.guardianId !in contactedGuardianIds }

    /** Next guardian to contact, or null when done / acknowledged. */
    fun nextGuardian(
        sequence: List<GuardianContact>,
        contactedGuardianIds: Set<String>,
        acknowledged: Boolean
    ): GuardianContact? = remainingSequence(sequence, contactedGuardianIds, acknowledged).firstOrNull()

    /**
     * Keep cycling through ALL guardians (priority order each cycle) until
     * someone acknowledges or [maxCycles] full cycles are exhausted.
     * No guardians, or an acknowledgement, always stops.
     */
    fun shouldContinueContacting(
        guardianCount: Int,
        acknowledged: Boolean,
        cycle: Int,
        maxCycles: Int
    ): Boolean = guardianCount > 0 && !acknowledged && cycle in 1..maxCycles

    /**
     * Direct SMS from this phone needs BOTH the Android SEND_SMS runtime
     * permission AND the in-app SMS-fallback consent toggle. Anything else
     * queues an sms: intent record for a one-tap send — never a silent send.
     */
    fun smsMode(sendSmsPermissionGranted: Boolean, smsFallbackConsent: Boolean): SmsMode =
        if (sendSmsPermissionGranted && smsFallbackConsent) SmsMode.DIRECT else SmsMode.QUEUE_INTENT

    fun locationLink(lat: Double, lng: Double): String =
        "https://maps.google.com/?q=" +
            String.format(java.util.Locale.US, "%.6f,%.6f", lat, lng)

    /**
     * SMS body sent (direct) or pre-filled (queued intent). Honest about
     * location freshness: a stale fix is labelled with its age, and no fix
     * says so instead of inventing a position.
     */
    fun smsMessage(
        userName: String,
        trigger: String,
        lat: Double?,
        lng: Double?,
        fixAgeSeconds: Long?,
        incidentId: String
    ): String {
        val who = userName.ifBlank { "A SafeNet user" }
        val location = when {
            lat != null && lng != null && fixAgeSeconds != null && fixAgeSeconds > 120 ->
                "Last known location (${fixAgeSeconds / 60} min old): ${locationLink(lat, lng)}"
            lat != null && lng != null -> "Live location: ${locationLink(lat, lng)}"
            else -> "Location not available yet; SafeNet is still trying to get a GPS fix."
        }
        return "SafeNet SOS: $who may need help ($trigger). Iris is contacting " +
            "all guardians. $location Please call $who now, and call 112 if " +
            "you cannot reach them. Incident ${incidentId.take(8)}."
    }

    fun timelineLocationSending(hasFix: Boolean, fixAgeSeconds: Long?): String = when {
        !hasFix -> "Iris is handling: location sending - waiting for first GPS fix."
        fixAgeSeconds != null && fixAgeSeconds > 120 ->
            "Iris is handling: location sending - last fix ${fixAgeSeconds / 60} min old, still updating."
        else -> "Iris is handling: location sending continuously to your circle."
    }

    /** sequenceNumber is 1-based in contacting order. */
    fun timelineContacting(sequenceNumber: Int, guardianName: String): String =
        "Iris is handling: location sending, contacting guardian $sequenceNumber ($guardianName)."

    fun dispatchRequestedMessage(
        sequenceNumber: Int,
        guardianName: String,
        smsMode: SmsMode,
        cycle: Int
    ): String {
        val smsPart = when (smsMode) {
            SmsMode.DIRECT -> "SMS sent directly from the user's phone"
            SmsMode.QUEUE_INTENT -> "SMS queued as a one-tap intent (direct-send consent/permission not given)"
        }
        val cyclePart = if (cycle > 1) " (repeat cycle $cycle, still no acknowledgement)" else ""
        return "dispatch_requested: guardian $sequenceNumber ($guardianName) - " +
            "Iris auto-call provider_pending (no call placed yet), $smsPart.$cyclePart"
    }
}

// ------------------------------------------------------------ voice answers
enum class VoiceAnswer { SAFE, HELP, STAND_DOWN, STATUS, UNKNOWN }

enum class WakeAction { IMMEDIATE_TAKEOVER, GUARDIAN_CALL_CHECK }

/**
 * Hands-free answers for Guardian Call / fall countdown / takeover.
 * Hindi (romanised + Devanagari) + English, matched fuzzily via
 * [FuzzyText] because recognisers spell "madad" / "bachao" / "theek"
 * differently every time. Order matters and is safety-first:
 * alert-directed stand-down ("cancel sos") before help (it contains
 * "sos"), negated help ("madad nahi chahiye") is safe, and help before
 * safe so "not safe" / "theek nahi hoon" / "ठीक नहीं हूँ" can never be
 * misread as a safe response.
 */
object VoiceAnswerLogic {
    // Phrases that name the alert itself: checked before help phrases.
    private val alertStandDownPhrases = listOf(
        "stand down", "stop alert", "cancel alert", "alert band",
        "stop sos", "cancel sos", "band karo", "अलर्ट बंद", "बंद करो"
    )
    private val negatedHelpPhrases = listOf(
        "madad nahi chahiye", "madad nahi", "help nahi chahiye",
        "no help needed", "मदद नहीं चाहिए", "मदद नहीं", "सहायता नहीं चाहिए"
    )
    private val helpPhrases = listOf(
        "not safe", "unsafe", "safe nahi", "theek nahi", "thik nahi",
        "madad", "bachao", "help me", "help", "emergency", "danger",
        "khatra", "sos",
        "ठीक नहीं", "सुरक्षित नहीं", "मदद", "बचाओ", "हेल्प", "सहायता", "खतरा"
    )
    private val standDownPhrases = listOf(
        "ruk jao", "रुक जाओ", "रोको"
    )
    private val safePhrases = listOf(
        "i am safe", "i m safe", "im safe", "main safe hoon", "safe hoon",
        "safe hun", "main theek hoon", "main theek hun", "main theek hu",
        "theek hoon", "theek hun", "main thik hoon", "main thik hun",
        "main thik hu", "thik hoon", "thik hun", "sab theek hai",
        "theek hai", "thik hai", "sab thik hai", "i am okay", "i am ok",
        "i am fine",
        "मैं ठीक हूँ", "मैं ठीक हूं", "ठीक हूँ", "ठीक हूं", "ठीक है",
        "मैं सुरक्षित हूँ", "सुरक्षित हूँ", "सब ठीक है"
    )
    // Status questions that themselves contain a help word: checked before
    // help phrases so "help kab aayegi" asks for status instead of
    // re-triggering help. A bare "madad" still classifies as HELP.
    private val earlyStatusPhrases = listOf(
        "help kab", "madad kab", "where is help", "मदद कब"
    )
    private val statusPhrases = listOf(
        "status", "kya ho raha", "what is happening", "what s happening",
        "guardian kahan", "क्या हो रहा", "स्टेटस"
    )
    // Strong cries that override a negated-help phrase in the same breath.
    private val strongHelpPhrases = listOf("bachao", "बचाओ", "emergency", "khatra", "खतरा")

    fun classify(recognised: String): VoiceAnswer {
        if (WakePhrase.normalize(recognised).isBlank()) return VoiceAnswer.UNKNOWN
        if (FuzzyText.anyPhraseMatches(recognised, alertStandDownPhrases)) {
            return VoiceAnswer.STAND_DOWN
        }
        if (FuzzyText.anyPhraseMatches(recognised, negatedHelpPhrases) &&
            !FuzzyText.anyPhraseMatches(recognised, strongHelpPhrases)
        ) return VoiceAnswer.SAFE
        if (FuzzyText.anyPhraseMatches(recognised, earlyStatusPhrases)) {
            return VoiceAnswer.STATUS
        }
        if (FuzzyText.anyPhraseMatches(recognised, helpPhrases)) return VoiceAnswer.HELP
        if (FuzzyText.anyPhraseMatches(recognised, standDownPhrases)) {
            return VoiceAnswer.STAND_DOWN
        }
        if (FuzzyText.anyPhraseMatches(recognised, safePhrases)) return VoiceAnswer.SAFE
        if (FuzzyText.anyPhraseMatches(recognised, statusPhrases)) return VoiceAnswer.STATUS
        return VoiceAnswer.UNKNOWN
    }

    /**
     * A wake phrase that itself asks for help ("SafeNet madad") goes
     * straight to takeover; a neutral phrase first gets a Guardian Call
     * check ("Are you safe?") with a silence fail-safe.
     */
    fun wakeAction(configuredPhrase: String): WakeAction =
        if (classify(configuredPhrase) == VoiceAnswer.HELP) {
            WakeAction.IMMEDIATE_TAKEOVER
        } else {
            WakeAction.GUARDIAN_CALL_CHECK
        }
}

// ------------------------------------------------------------- guardian mode
object GuardianModeLogic {
    /**
     * After reboot / app update, Guardian Mode restarts ONLY if the user
     * explicitly enabled it and at least one listening consent is still on,
     * or a takeover was in progress when the phone went down.
     */
    fun shouldRestartOnBoot(
        guardianModeEnabled: Boolean,
        fallDetectionConsent: Boolean,
        voiceTriggerConsent: Boolean,
        takeoverInProgress: Boolean
    ): Boolean =
        takeoverInProgress ||
            (guardianModeEnabled && (fallDetectionConsent || voiceTriggerConsent))
}
