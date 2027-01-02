package com.vaishnav.safenet.domain

/**
 * 3.3.0 Safety Status (team synthesis: ChatGPT readiness hub +
 * Claude honest states). The Watch tab is named "Safety Status",
 * not "Watch Center / monitoring" — monitoring language reads as
 * surveillance to a coercive partner. Rules:
 *  - Readiness is a checklist, never a promise of protection.
 *  - Alert states are honest: Sending / Not sent yet / Delivered /
 *    Seen (viewed, not acting) / Not delivered / Stand-down
 *    requested / Closed / Closed unconfirmed. Never "help is on
 *    the way", "police notified", "safe / protected / rescued".
 *  - Watch disconnect is a warning, never an auto-emergency.
 *  - Low battery (phone or watch) warns early; it never alerts
 *    guardians by itself.
 *  - Stop sharing is one tap, silent, and always available; it
 *    stops status/location sharing, it does not cancel an SOS
 *    already sent and guardians are not notified of the stop.
 */
object SafetyStatusLogic {

    const val SCREEN_TITLE = "Safety Status"
    const val TAB_LABEL = "Safety"
    /** Secret lock-screen wording, both sides. */
    const val SECRET_NOTIFICATION_TITLE = "SafeNet"
    const val SECRET_NOTIFICATION_TEXT = "Open to view"
    const val GUARDIAN_GUIDANCE =
        "Don't go to the location alone. If you think someone is " +
            "in immediate danger, call emergency services (112)."

    // ---- readiness -------------------------------------------------

    data class ReadinessCheck(
        val label: String, val ok: Boolean, val detail: String
    )

    data class Readiness(
        val checks: List<ReadinessCheck>,
        val readyCount: Int,
        val headline: String
    )

    /**
     * @param guardianCount guardians in circle
     * @param monitoringArmed monitoring actually running (not just consent)
     * @param phoneBatteryPercent -1 when unknown
     * @param watchConnected BLE/watch link currently up
     * @param watchBatteryPercent -1 when the watch does not expose it
     * @param notificationsAllowed app notifications permitted
     * @param sharingStopped user tapped Stop sharing
     */
    fun readiness(
        guardianCount: Int,
        monitoringArmed: Boolean,
        phoneBatteryPercent: Int,
        watchConnected: Boolean,
        watchBatteryPercent: Int,
        notificationsAllowed: Boolean,
        sharingStopped: Boolean
    ): Readiness {
        val checks = listOf(
            ReadinessCheck(
                "Guardians in circle", guardianCount > 0,
                if (guardianCount > 0) "$guardianCount guardian(s) can be alerted"
                else "No guardians yet — add at least one in Circle"),
            ReadinessCheck(
                "Monitoring armed", monitoringArmed,
                if (monitoringArmed) "Iris monitoring is running"
                else "Monitoring is off — SOS still works manually"),
            ReadinessCheck(
                "Phone battery", phoneBatteryPercent !in 0..20,
                batteryDetail("Phone", phoneBatteryPercent)),
            ReadinessCheck(
                "Notifications", notificationsAllowed,
                if (notificationsAllowed) "SafeNet can show alerts"
                else "Notifications are blocked — alerts may not show"),
            ReadinessCheck(
                "Watch link", watchConnected,
                if (watchConnected) "Watch connected"
                else "No watch connected — phone alone still works"),
            ReadinessCheck(
                "Watch battery", watchBatteryPercent !in 0..20,
                batteryDetail("Watch", watchBatteryPercent)),
            ReadinessCheck(
                "Status sharing", !sharingStopped,
                if (sharingStopped)
                    "Sharing stopped by you — guardians see no status"
                else "Guardians see status only during an active alert")
        )
        val ready = checks.count { it.ok }
        // Watch checks are optional: phone-only can still be ready.
        val coreOk = checks.take(4).all { it.ok }
        val headline = when {
            guardianCount == 0 ->
                "Not ready: add a guardian first"
            coreOk && watchConnected ->
                "Ready: phone + watch checks pass"
            coreOk ->
                "Ready on phone alone (watch optional)"
            else ->
                "Some checks need attention — see below"
        }
        return Readiness(checks, ready, headline)
    }

    private fun batteryDetail(name: String, percent: Int): String = when {
        percent < 0 -> "$name battery unknown" +
            if (name == "Watch") " (watch does not expose it)" else ""
        percent <= 10 -> "$name battery critical: $percent% — charge now"
        percent <= 20 -> "$name battery low: $percent% — charge soon"
        else -> "$name battery $percent%"
    }

    // ---- battery warning -------------------------------------------

    enum class BatteryLevel { UNKNOWN, OK, LOW, CRITICAL }

    fun batteryLevel(percent: Int): BatteryLevel = when {
        percent < 0 -> BatteryLevel.UNKNOWN
        percent <= 10 -> BatteryLevel.CRITICAL
        percent <= 20 -> BatteryLevel.LOW
        else -> BatteryLevel.OK
    }

    /** Warn once per level drop; never warn for unknown/OK. */
    fun shouldWarnBattery(
        percent: Int, lastWarnedLevel: BatteryLevel
    ): Boolean {
        val level = batteryLevel(percent)
        return (level == BatteryLevel.LOW ||
            level == BatteryLevel.CRITICAL) &&
            level.ordinal > lastWarnedLevel.ordinal
    }

    fun batteryWarningText(name: String, percent: Int): String =
        if (batteryLevel(percent) == BatteryLevel.CRITICAL)
            "$name battery critical ($percent%). Charge now — " +
                "safety features stop when it dies."
        else "$name battery low ($percent%). Charge soon."

    // ---- watch disconnect alert ------------------------------------

    /**
     * Alert only on an unexpected drop: was connected, user did not
     * tap Disconnect, alerts enabled, and not within the cooldown
     * of the last disconnect alert (flapping links stay quiet).
     */
    fun shouldAlertDisconnect(
        wasConnected: Boolean,
        userInitiated: Boolean,
        alertsEnabled: Boolean,
        nowMs: Long,
        lastAlertAtMs: Long,
        cooldownMs: Long = 10 * 60_000L
    ): Boolean = wasConnected && !userInitiated && alertsEnabled &&
        (lastAlertAtMs <= 0 || nowMs - lastAlertAtMs >= cooldownMs)

    fun disconnectAlertText(watchName: String): String =
        (if (watchName.isBlank()) "Your watch" else watchName) +
            " disconnected. Phone safety still works; reconnect " +
            "the watch when you can. This is a warning, not an " +
            "emergency alert."

    // ---- honest alert states ---------------------------------------

    enum class HonestState(val label: String) {
        SENDING("Sending"),
        NOT_SENT_YET("Not sent yet"),
        DELIVERED("Delivered"),
        SEEN("Seen — viewed, not proof they are acting"),
        NOT_DELIVERED("Not delivered — call them now"),
        STAND_DOWN_REQUESTED("Stand-down requested"),
        CLOSED("Closed"),
        CLOSED_UNCONFIRMED("Closed unconfirmed")
    }

    /**
     * Map an internal dispatch/incident state to an honest label.
     * [ageMs] is how long the record has waited; a queued/sending
     * record older than 60s becomes Not delivered.
     */
    fun honestState(rawState: String, ageMs: Long = 0L): HonestState =
        when (rawState.lowercase()) {
            "acknowledged", "seen", "read" -> HonestState.SEEN
            "delivered" -> HonestState.DELIVERED
            "stood_down", "stand_down", "stand_down_requested" ->
                HonestState.STAND_DOWN_REQUESTED
            "closed" -> HonestState.CLOSED
            "closed_unconfirmed", "done" -> HonestState.CLOSED_UNCONFIRMED
            "sms_failed", "sms_invalid_number", "failed",
            "no_answer", "provider_pending", "next", "no_ack_30s" ->
                HonestState.NOT_DELIVERED
            "queued", "sms_intent_queued", "whatsapp_ready",
            "whatsapp_prepared", "whatsapp_opened", "dial_opened",
            "whatsapp_skipped" ->
                if (ageMs > 60_000L) HonestState.NOT_DELIVERED
                else HonestState.NOT_SENT_YET
            "sms_sent", "whatsapp_sent", "whatsapp_auto_pending",
            "call_placed", "sending", "whatsapp", "sms",
            "fallback_dial" ->
                // Handed to network/app only: delivery NOT confirmed,
                // so this is still Sending, never Delivered.
                if (ageMs > 60_000L) HonestState.NOT_DELIVERED
                else HonestState.SENDING
            else -> HonestState.NOT_SENT_YET
        }

    fun honestLabel(rawState: String, ageMs: Long = 0L): String =
        honestState(rawState, ageMs).label

    /** Words SafeNet must never claim in status UI. */
    val FORBIDDEN_CLAIMS = listOf(
        "help is on the way", "police notified", "you are safe",
        "you are protected", "rescued", "guaranteed"
    )

    fun containsForbiddenClaim(text: String): Boolean =
        FORBIDDEN_CLAIMS.any { text.lowercase().contains(it) }

    // ---- stop sharing / who can see --------------------------------

    /**
     * Who can see status right now. Between alerts: nobody.
     * During an alert: the guardians on that alert, unless the
     * user stopped sharing (then nobody, immediately).
     */
    fun whoCanSee(
        guardianNames: List<String>,
        alertActive: Boolean,
        sharingStopped: Boolean
    ): List<String> = when {
        sharingStopped -> emptyList()
        !alertActive -> emptyList()
        else -> guardianNames
    }

    fun whoCanSeeLine(
        guardianNames: List<String>,
        alertActive: Boolean,
        sharingStopped: Boolean
    ): String = when {
        sharingStopped ->
            "Who can see my status: nobody — sharing stopped by you"
        !alertActive ->
            "Who can see my status: nobody right now. Guardians " +
                "see status only during an active alert."
        guardianNames.isEmpty() ->
            "Who can see my status: alert active, but no guardians " +
                "in circle"
        else ->
            "Who can see my status: " +
                guardianNames.joinToString(", ") +
                " (active alert only)"
    }

    fun stopSharingLine(stopped: Boolean): String =
        if (stopped)
            "Sharing is stopped. Guardians are not notified. " +
                "An SOS already sent is not cancelled by this."
        else
            "Stop sharing stops status/location sharing at once, " +
                "silently. It does not cancel an SOS already sent."
}
