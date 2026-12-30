package com.vaishnav.safenet.domain

/**
 * 2.3.0 policy/safety wording + pure decisions (AI-team review).
 * Everything here is demo-safe: it never claims delivery, rescue or
 * invisibility SafeNet cannot guarantee.
 */
object SafetyPolicyLogic {
    // Lock-screen public version: neutral, reveals nothing sensitive.
    const val PUBLIC_NOTIFICATION_TITLE = "SafeNet"
    const val PUBLIC_NOTIFICATION_TEXT = "Open SafeNet"

    const val MAP_ATTRIBUTION = "© OpenStreetMap contributors · OpenFreeMap · MapLibre"

    const val EMERGENCY_DISCLAIMER =
        "SafeNet helps you reach your guardians, but it cannot guarantee " +
            "that a call, message or location will be delivered, and it " +
            "does not replace emergency services. If you can, call 112."

    const val VOICE_CONSENT_TEXT =
        "Voice consent: with this ON, SafeNet listens for your trigger " +
            "phrase only during Safe Journey (or always, if you enable " +
            "that separately). The microphone indicator will show while " +
            "listening. Voice is a confidence signal only — it never " +
            "blocks SOS, and tap/PIN always work. Turn this OFF any " +
            "time to stop listening."

    const val GUARDIAN_CONSENT_TEXT =
        "I confirm this person knows I am adding them as a SafeNet " +
            "guardian and agrees to receive emergency calls/messages " +
            "and my location during an active journey or incident."

    const val PRACTICE_BANNER =
        "PRACTICE MODE — nothing is sent. No call, SMS, WhatsApp " +
            "message or alert leaves this phone during practice."

    const val WHATSAPP_WARNING =
        "Optional auto-send uses accessibility to tap WhatsApp's Send " +
            "button. WhatsApp has no official auto-send API; this can " +
            "break if WhatsApp changes its screen. The prepared " +
            "message (one tap by you) is the primary, reliable path."

    val PRIVACY_SUMMARY: List<String> = listOf(
        "Location: shared with your guardians only during an active " +
            "journey or incident. Stale locations are labelled with " +
            "their age — never shown as live.",
        "Microphone: listens for your trigger phrase only with your " +
            "voice consent, during Safe Journey (or always, only if " +
            "you enable that). Android's mic indicator always shows.",
        "Notifications: lock-screen notifications stay neutral " +
            "(\"SafeNet\") and reveal no incident details.",
        "Screenshots: sensitive screens are protected (FLAG_SECURE), " +
            "so they cannot be captured or shown in Recents previews.",
        "Guardians: added only with your confirmation that they " +
            "agreed to be contacted in an emergency.",
        "WhatsApp: a prepared message you send is primary. " +
            "Accessibility auto-send is optional, off by default.",
        "Your data: use Delete all data in More to erase guardians, " +
            "journeys, incidents, location, voice profile and " +
            "settings from this phone and sign out.",
        "SafeNet does not sell location data or use it for ads, " +
            "and does not replace calling 112."
    )

    /** Location older than this is marked STALE, never presented live. */
    const val STALE_AFTER_MS = 5 * 60_000L

    fun isStaleLocation(fixAtMs: Long, nowMs: Long): Boolean =
        fixAtMs <= 0L || nowMs - fixAtMs >= STALE_AFTER_MS

    /** Honest age label, e.g. "just now", "3 min ago", "2 h ago". */
    fun locationAgeLabel(fixAtMs: Long, nowMs: Long): String {
        if (fixAtMs <= 0L) return "time unknown"
        val ageMs = (nowMs - fixAtMs).coerceAtLeast(0L)
        val mins = ageMs / 60_000L
        return when {
            ageMs < 45_000L -> "just now"
            mins < 60L -> "$mins min ago"
            mins < 24 * 60L -> "${mins / 60} h ${mins % 60} min ago"
            else -> "${mins / (24 * 60)} d ago"
        }
    }

    /** Full freshness line used wherever a fix is shown. */
    fun locationFreshnessLabel(fixAtMs: Long, nowMs: Long): String =
        if (isStaleLocation(fixAtMs, nowMs))
            "⚠ STALE location · ${locationAgeLabel(fixAtMs, nowMs)} — not live"
        else "Location ${locationAgeLabel(fixAtMs, nowMs)}"

    fun canAddGuardian(name: String, phoneValid: Boolean, consentChecked: Boolean): Boolean =
        name.isNotBlank() && phoneValid && consentChecked

    /**
     * Factual reassurance status: only states what is known. Never
     * says a guardian is coming or that help is guaranteed.
     */
    fun reassuranceStatus(
        acknowledgedCount: Int,
        dispatchStepCount: Int,
        guardianCallPlaced: Boolean
    ): String = when {
        acknowledgedCount > 0 ->
            "Status: $acknowledgedCount guardian(s) acknowledged your " +
                "alert. Stay where people can see you if it is safe. " +
                "Call 112 if you can."
        guardianCallPlaced ->
            "Status: guardian call placed, no acknowledgement yet. " +
                "SafeNet keeps trying your circle. Call 112 if you can."
        dispatchStepCount > 0 ->
            "Status: $dispatchStepCount alert step(s) prepared/queued, " +
                "none acknowledged yet. Nothing is confirmed delivered. " +
                "Call 112 if you can."
        else ->
            "Status: no guardian acknowledgement yet. Call 112 if you can."
    }
}
