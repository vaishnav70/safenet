package com.vaishnav.safenet.domain

/**
 * 2.5.0 reliability state (AI-team review): persisted escalation snapshot,
 * monitoring heartbeat health, and honest prepared/sent/acknowledged
 * accounting. Pure logic, unit-tested; storage lives in LocalStore.
 */
data class EscalationSnapshot(
    val incidentId: String,
    val nextGuardianIndex: Int,
    val nextEscalationAtMs: Long,
    val lastGuardianId: String,
    val lastAttemptAtMs: Long,
    val lastAttemptState: String,
    val acknowledged: Boolean,
    val stoodDown: Boolean,
    val updatedAtMs: Long
)

object ReliabilityLogic {
    // ---- persisted escalation snapshot (process-death recovery) ----
    // Pipe format; ids/states never contain '|'. Versioned prefix.
    fun encodeSnapshot(s: EscalationSnapshot): String = listOf(
        "v1", s.incidentId, s.nextGuardianIndex.toString(),
        s.nextEscalationAtMs.toString(), s.lastGuardianId,
        s.lastAttemptAtMs.toString(), s.lastAttemptState,
        if (s.acknowledged) "1" else "0",
        if (s.stoodDown) "1" else "0", s.updatedAtMs.toString()
    ).joinToString("|")

    fun decodeSnapshot(raw: String?): EscalationSnapshot? {
        val p = raw?.split("|") ?: return null
        if (p.size != 10 || p[0] != "v1" || p[1].isBlank()) return null
        return try {
            EscalationSnapshot(
                incidentId = p[1],
                nextGuardianIndex = p[2].toInt(),
                nextEscalationAtMs = p[3].toLong(),
                lastGuardianId = p[4],
                lastAttemptAtMs = p[5].toLong(),
                lastAttemptState = p[6],
                acknowledged = p[7] == "1",
                stoodDown = p[8] == "1",
                updatedAtMs = p[9].toLong()
            )
        } catch (e: Exception) { null }
    }

    fun snapshotResumeLine(s: EscalationSnapshot, guardianCount: Int): String = when {
        s.stoodDown -> "Escalation state restored: stood down."
        s.acknowledged -> "Escalation state restored: a guardian acknowledged."
        guardianCount > 0 && s.nextGuardianIndex in 0 until guardianCount ->
            "Escalation state restored after restart: next is guardian " +
                "${s.nextGuardianIndex + 1} of $guardianCount. " +
                if (s.nextEscalationAtMs > 0L)
                    "Automatic escalation is on."
                else "Tap Call next guardian if needed (manual default)."
        else -> "Escalation state restored after restart: chain complete or no guardians."
    }

    // ---- monitoring heartbeat / armed health ----
    /** Service writes a heartbeat this often while monitoring runs. */
    const val HEARTBEAT_INTERVAL_MS = 15_000L
    /** Older than this while monitoring is expected = likely killed. */
    const val HEARTBEAT_STALE_MS = 45_000L

    enum class ArmedHealth { OFF, HEALTHY, STALE, NEVER_SEEN }

    fun armedHealth(
        monitoringExpected: Boolean,
        heartbeatAtMs: Long,
        nowMs: Long
    ): ArmedHealth = when {
        !monitoringExpected -> ArmedHealth.OFF
        heartbeatAtMs <= 0L -> ArmedHealth.NEVER_SEEN
        nowMs - heartbeatAtMs <= HEARTBEAT_STALE_MS -> ArmedHealth.HEALTHY
        else -> ArmedHealth.STALE
    }

    fun armedHealthLine(
        monitoringExpected: Boolean,
        heartbeatAtMs: Long,
        armedAtMs: Long,
        nowMs: Long
    ): String = when (armedHealth(monitoringExpected, heartbeatAtMs, nowMs)) {
        ArmedHealth.OFF -> "Monitoring off."
        ArmedHealth.HEALTHY -> {
            val since = if (armedAtMs > 0L) " since ${clockLabel(armedAtMs)}" else ""
            "Monitoring healthy$since · heartbeat ${ageLabel(heartbeatAtMs, nowMs)}."
        }
        ArmedHealth.STALE ->
            "⚠ Monitoring may have been stopped by the phone " +
                "(last heartbeat ${ageLabel(heartbeatAtMs, nowMs)}). Tap to re-arm."
        ArmedHealth.NEVER_SEEN ->
            "⚠ Monitoring was requested but no heartbeat yet. Tap to re-arm."
    }

    fun needsRearm(monitoringExpected: Boolean, heartbeatAtMs: Long, nowMs: Long): Boolean =
        armedHealth(monitoringExpected, heartbeatAtMs, nowMs) in
            setOf(ArmedHealth.STALE, ArmedHealth.NEVER_SEEN)

    private fun ageLabel(atMs: Long, nowMs: Long): String {
        val sec = ((nowMs - atMs).coerceAtLeast(0L)) / 1_000L
        return if (sec < 60L) "${sec}s ago" else "${sec / 60L} min ago"
    }

    private fun clockLabel(atMs: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = atMs }
        return "%02d:%02d".format(
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE))
    }

    // ---- honest prepared / sent / acknowledged accounting ----
    /** States that only mean a message/call was prepared or opened. */
    val preparedStates = setOf(
        "queued", "provider_pending", "fallback_dial", "dial_opened",
        "whatsapp", "whatsapp_ready", "whatsapp_prepared",
        "whatsapp_opened", "whatsapp_auto_pending", "sms_intent_queued",
        "sms", "next"
    )
    /** Handed to the phone/network; delivery/read NOT confirmed. */
    val sentUnconfirmedStates = setOf("sms_sent", "whatsapp_sent", "call_placed")
    val failedStates = setOf(
        "sms_failed", "sms_invalid_number", "no_answer", "no_ack_30s",
        "whatsapp_skipped"
    )

    data class StatusCounts(
        val prepared: Int,
        val sentUnconfirmed: Int,
        val acknowledged: Int,
        val failedOrNoAck: Int
    )

    fun statusCounts(states: List<String>): StatusCounts = StatusCounts(
        prepared = states.count { it in preparedStates },
        sentUnconfirmed = states.count { it in sentUnconfirmedStates },
        acknowledged = states.count { it == "acknowledged" },
        failedOrNoAck = states.count { it in failedStates }
    )

    /** Separate counts; never merges prepared into sent or sent into ack. */
    fun statusSummary(states: List<String>): String {
        if (states.isEmpty()) return "No alert steps yet. Nothing sent, nothing acknowledged."
        val c = statusCounts(states)
        return "Prepared/opened (not sent): ${c.prepared} · " +
            "Sent/placed (delivery not confirmed): ${c.sentUnconfirmed} · " +
            "Acknowledged: ${c.acknowledged}" +
            if (c.failedOrNoAck > 0) " · Failed/no acknowledgement: ${c.failedOrNoAck}"
            else ""
    }
}
