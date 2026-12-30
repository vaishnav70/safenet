package com.vaishnav.safenet.domain

/** 2.2.0 ChatGPT-suggestion safeguards: duplicate triggers, voice
 *  confidence (never SOS lockout), clear incident status. */
object TriggerLogic {
    const val DUPLICATE_WINDOW_MS = 60_000L

    fun shouldStart(active: Boolean, lastStartMs: Long, nowMs: Long): Boolean =
        !active && (lastStartMs <= 0L || nowMs - lastStartMs >= DUPLICATE_WINDOW_MS)

    /** Owner-voice match is a confidence signal only. Any recognised
     *  help phrase proceeds to a check/takeover; tap/PIN always work. */
    fun voiceMayProceed(decision: VoiceOwnerLogic.SpeakerDecision): Boolean = true

    fun statusLine(active: Boolean, acknowledged: Boolean): String = when {
        active && acknowledged -> "SOS ACTIVE · guardian acknowledged · location sending"
        active -> "SOS ACTIVE · contacting guardians · location sending"
        else -> "No active incident · SafeNet ready"
    }

    /** WhatsApp: prepared message primary; auto-send only with consent. */
    fun whatsAppMode(autoSendConsent: Boolean, accessibilityOn: Boolean): String =
        if (autoSendConsent && accessibilityOn) "optional_auto_send"
        else "prepared_message"
}
