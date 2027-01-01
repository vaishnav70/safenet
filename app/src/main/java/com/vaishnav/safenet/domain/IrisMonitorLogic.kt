package com.vaishnav.safenet.domain

/**
 * 3.0.0 Iris Monitor — control stays with the girl, but Iris watches the
 * signals in parallel so response starts faster than any single trigger:
 *
 * Signals (impact, fall, inactivity, struggle, route stop/deviation,
 * check-in miss, low battery, Watch Me) feed ONE risk score with bands:
 *  GREEN  — normal, keep monitoring silently.
 *  YELLOW — uneasy: Watch Me / check-in prompt, packet pre-filled.
 *  ORANGE — risk developing: alert ALL guardians in parallel (prepared
 *           packet), do not wait for a chain.
 *  RED    — emergency: immediate parallel dispatch + call chain + 112.
 *
 * Honest limits: score is a heuristic from phone signals, not proof of
 * an attack. Route deviation is only as good as the journey data the
 * user gave; battery/stop alone never reach orange. No signal here
 * claims "mouth covered" detection — that scenario is covered by
 * impact+stillness, struggle, check-in miss and Watch Me expiry.
 */
enum class RiskBand { GREEN, YELLOW, ORANGE, RED }

data class IrisSignals(
    val impactPending: Boolean = false,
    val fallSuspected: Boolean = false,
    val inactivitySec: Long = 0,
    val struggle: Boolean = false,
    val routeDeviation: Boolean = false,
    val unexpectedStopMin: Long = 0,
    val checkInOverdueMin: Long = 0,
    val batteryPct: Int = -1,
    val watchMeActive: Boolean = false,
    val takeoverActive: Boolean = false,
    /** 3.1.0 Universal Watch: fresh BPM (0 = none/stale). */
    val heartRateBpm: Int = 0,
    val heartRateSpike: Boolean = false,
    /** 3.1.0 Child Mode: parent control, lower thresholds. */
    val childMode: Boolean = false
)

data class RiskResult(
    val score: Int,
    val band: RiskBand,
    val reasons: List<String>,
    val action: String
)

object IrisMonitorLogic {
    fun evaluate(s: IrisSignals): RiskResult {
        var score = 0
        val reasons = mutableListOf<String>()
        if (s.takeoverActive) { score += 100; reasons += "SOS active" }
        if (s.impactPending) { score += 35; reasons += "hard impact" }
        if (s.fallSuspected) { score += 35; reasons += "possible fall" }
        if (s.struggle) { score += 40; reasons += "struggle-like movement" }
        if (s.inactivitySec >= 20) { score += 30; reasons += "no movement ${s.inactivitySec}s" }
        else if (s.inactivitySec >= 10) { score += 15; reasons += "still ${s.inactivitySec}s" }
        if (s.checkInOverdueMin >= 5) { score += 45; reasons += "check-in missed ${s.checkInOverdueMin} min" }
        else if (s.checkInOverdueMin > 0) { score += 20; reasons += "check-in overdue" }
        if (s.routeDeviation) { score += 25; reasons += "route deviation / overdue journey" }
        if (s.unexpectedStopMin >= 10) { score += 15; reasons += "unexpected stop ${s.unexpectedStopMin} min" }
        if (s.watchMeActive) { score += 10; reasons += "Watch Me on" }
        if (s.batteryPct in 0..15) { score += 10; reasons += "battery ${s.batteryPct}%" }
        // Heartbeat is supporting only: alone it can reach YELLOW,
        // never ORANGE. With impact/struggle it speeds escalation.
        val hrPoints = UniversalWatchLogic.bpmRiskPoints(s.heartRateBpm)
        if (hrPoints > 0) { score += hrPoints
            reasons += "heart rate ${s.heartRateBpm} bpm" }
        if (s.heartRateSpike) { score += 10; reasons += "heart-rate spike" }
        if (s.childMode) reasons += "Child Mode (parent control)"
        score = score.coerceIn(0, 100)
        val band = when {
            score >= ChildModeLogic.redThreshold(s.childMode) -> RiskBand.RED
            score >= ChildModeLogic.orangeThreshold(s.childMode) -> RiskBand.ORANGE
            score >= 20 -> RiskBand.YELLOW
            else -> RiskBand.GREEN
        }
        val action = when (band) {
            RiskBand.GREEN -> "Iris is monitoring silently."
            RiskBand.YELLOW -> "Iris is watching closely and will check in. " +
                "Incident packet is pre-filled, ready to send."
            RiskBand.ORANGE -> "Risk developing — Iris alerts ALL guardians " +
                "in parallel with the pre-filled packet, no waiting for a chain."
            RiskBand.RED -> "Emergency — parallel guardian dispatch + call " +
                "chain now. Call 112 if you can."
        }
        return RiskResult(score, band, reasons, action)
    }

    fun bandLine(r: RiskResult): String =
        "Iris risk: ${r.band.name} (${r.score}/100)" +
            if (r.reasons.isEmpty()) " — no risk signals." else
                " — " + r.reasons.joinToString(", ") + "."

    /**
     * Pre-filled incident packet: everything a guardian/responder needs,
     * ready BEFORE the emergency so sending is instant. Location is
     * labelled with age; never presented as live when stale.
     */
    fun incidentPacket(
        trigger: String, band: RiskBand, score: Int,
        lat: Double?, lng: Double?, fixAgeMin: Long?,
        batteryPct: Int, guardianNames: List<String>, timeText: String,
        heartRateBpm: Int = 0
    ): String = buildString {
        append("SafeNet ALERT (${band.name} risk $score/100) at $timeText. ")
        append("Trigger: $trigger. ")
        append("She may be unable to speak — please call her and go/call 112. ")
        if (lat != null && lng != null) {
            append("Location: https://maps.google.com/?q=$lat,$lng")
            if (fixAgeMin != null) append(" (fix $fixAgeMin min old)")
            append(". ")
        } else append("Location: not available yet, Iris is retrying. ")
        if (batteryPct >= 0) append("Phone battery: $batteryPct%. ")
        if (heartRateBpm > 0) append("Watch heart rate: $heartRateBpm bpm. ")
        if (guardianNames.isNotEmpty())
            append("Alerted in parallel: ${guardianNames.joinToString(", ")}. ")
        append("Sent by Iris, SafeNet's on-device agent.")
    }
}

object WatchMeLogic {
    /** Watch Me: "I feel uneasy, watch me for N minutes." Check-in by
     *  expiry or Iris escalates — control with her, monitoring with Iris. */
    fun active(untilMs: Long, nowMs: Long) = untilMs > nowMs
    fun expired(untilMs: Long, nowMs: Long) = untilMs in 1..nowMs
    fun minutesLeft(untilMs: Long, nowMs: Long) =
        ((untilMs - nowMs) / 60_000L).coerceAtLeast(0)
}
