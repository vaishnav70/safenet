package com.vaishnav.safenet.domain

import com.vaishnav.safenet.data.DispatchRecord
import com.vaishnav.safenet.data.Incident
import com.vaishnav.safenet.data.LocationFix
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Inputs for the Iris safety score shown on Home (practical-demo ready). */
data class SafetyScoreInput(
    val guardianCount: Int,
    val locationPermission: Boolean,
    val micPermission: Boolean,
    val notificationPermission: Boolean,
    val guardianModeOn: Boolean,
    val locationAgeMinutes: Long?, // null = no fix yet
    val offlineTileCount: Int,
    val saveVerified: Boolean
)

data class SafetyScore(val score: Int, val label: String, val nextStep: String) {
    val oneLine: String get() = "Iris safety score $score/100 · $label"
}

/**
 * Transparent, deterministic score: guardians 25, permissions 20,
 * Guardian Mode 20, location freshness 15, offline map 10, saving 10.
 * It measures setup readiness only — it never claims the user is safe.
 */
object SafetyScoreLogic {
    fun compute(input: SafetyScoreInput): SafetyScore {
        var score = 0
        score += when {
            input.guardianCount >= 3 -> 25
            input.guardianCount == 2 -> 20
            input.guardianCount == 1 -> 12
            else -> 0
        }
        if (input.locationPermission) score += 8
        if (input.micPermission) score += 7
        if (input.notificationPermission) score += 5
        if (input.guardianModeOn) score += 20
        score += when {
            input.locationAgeMinutes == null -> 0
            input.locationAgeMinutes <= 2 -> 15
            input.locationAgeMinutes <= 15 -> 10
            input.locationAgeMinutes <= 60 -> 5
            else -> 2
        }
        if (input.offlineTileCount > 0) score += 10
        if (input.saveVerified) score += 10
        score = score.coerceIn(0, 100)
        val label = when {
            score >= 85 -> "Demo ready"
            score >= 65 -> "Strong setup"
            score >= 40 -> "Getting ready"
            else -> "Setup needed"
        }
        val nextStep = when {
            input.guardianCount == 0 -> "Add at least one guardian in Circle"
            !input.locationPermission -> "Allow location permission"
            !input.guardianModeOn -> "Turn on Guardian Mode in More"
            input.locationAgeMinutes == null -> "Open Home once for a GPS fix"
            input.offlineTileCount == 0 -> "Save offline map on Home"
            !input.micPermission -> "Allow microphone for voice help"
            !input.notificationPermission -> "Allow notifications"
            else -> "All key checks pass — try the Test Center in More"
        }
        return SafetyScore(score, label, nextStep)
    }
}

/** Guardian acknowledgement summary for timeline polish. */
object AckTimelineLogic {
    fun summary(records: List<DispatchRecord>): String {
        if (records.isEmpty()) return "No dispatch steps yet"
        val acked = records.filter { it.state == "acknowledged" }
            .map { it.guardianName }.distinct()
        val pending = records.filter {
            it.state != "acknowledged" && it.state != "done"
        }.map { it.guardianName }.distinct()
        return when {
            acked.isNotEmpty() && pending.isEmpty() ->
                "Acknowledged by ${acked.joinToString(", ")}"
            acked.isNotEmpty() ->
                "Acknowledged by ${acked.joinToString(", ")} · waiting on ${pending.joinToString(", ")}"
            pending.isNotEmpty() ->
                "Waiting for acknowledgement from ${pending.joinToString(", ")}"
            else -> "Dispatch finished"
        }
    }
}

/** Shareable evidence/incident summary (text only, no fake claims). */
object EvidenceExportLogic {
    fun summary(
        incident: Incident?,
        fix: LocationFix?,
        records: List<DispatchRecord>,
        userName: String
    ): String {
        val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
        val sb = StringBuilder()
        sb.appendLine("SafeNet incident summary")
        sb.appendLine("User: ${userName.ifBlank { "SafeNet user" }}")
        if (incident == null) {
            sb.appendLine("No incident recorded yet on this phone.")
        } else {
            sb.appendLine(
                "Incident: level ${incident.level}, status ${incident.status}, " +
                    "trigger ${incident.triggerType}"
            )
            sb.appendLine("Started: ${fmt.format(Date(incident.startedAtMs))}")
            incident.standDownReason?.takeIf { it.isNotBlank() }
                ?.let { sb.appendLine("Stand-down: $it") }
        }
        if (fix != null) {
            sb.appendLine(
                "Last location: %.5f, %.5f (accuracy %.0f m, %s)".format(
                    fix.lat, fix.lng, fix.accuracyMeters, fmt.format(Date(fix.atMs))
                )
            )
            sb.appendLine(
                "Map: https://www.google.com/maps?q=${fix.lat},${fix.lng}"
            )
        } else {
            sb.appendLine("Last location: not available")
        }
        if (records.isNotEmpty()) {
            sb.appendLine("Guardian dispatch:")
            records.sortedWith(compareBy({ it.priority }, { it.atMs })).forEach {
                sb.appendLine(
                    "- ${it.priority}. ${it.guardianName} · ${it.channel} · " +
                        "${it.state} · ${fmt.format(Date(it.updatedAtMs))}"
                )
            }
            sb.appendLine(AckTimelineLogic.summary(records))
        }
        sb.appendLine(
            "Note: automatic call/SMS is provider-pending until the " +
                "telephony provider is connected; dispatch above is the " +
                "queued/fallback record from this phone."
        )
        sb.append("SafeNet does not replace 112.")
        return sb.toString()
    }
}
