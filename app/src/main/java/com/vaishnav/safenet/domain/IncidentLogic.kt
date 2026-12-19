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
