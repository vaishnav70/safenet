package com.vaishnav.safenet.domain

/**
 * 3.1.0 Universal Watch — one model for ANY watch/band, honest tiers:
 *  1. BLE Heart Rate Service (0x180D / 0x2A37): live BPM if the watch
 *     exposes the standard service (many bands do; some closed ones,
 *     incl. some Noise models, do not — then tier 2/3 apply).
 *  2. Health Connect fallback: watch app (NoiseFit etc.) syncs HR to
 *     Health Connect; SafeNet opens HC settings/permission and shows
 *     the last BPM it received. Delayed, not live — labelled as such.
 *  3. Notification mirroring: SafeNet notification appears on the
 *     watch if the watch app mirrors phone notifications.
 * Heart rate is a SUPPORTING signal only: exercise/illness/loose fit
 * raise it too. It never proves danger alone and never cancels SOS.
 */
object UniversalWatchLogic {
    const val HR_SERVICE_UUID = "0000180d-0000-1000-8000-00805f9b34fb"
    const val HR_MEASUREMENT_UUID = "00002a37-0000-1000-8000-00805f9b34fb"
    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    const val HONEST_LIMIT =
        "Universal Watch works with any watch/band in 3 tiers: (1) live " +
        "heart rate if your watch exposes standard Bluetooth heart-rate " +
        "(scan below — many do, some closed bands don't), (2) Health " +
        "Connect fallback if your watch app syncs there (delayed, not " +
        "live), (3) notification test mirrored to the watch. Heart " +
        "rate alone never proves danger — Iris combines it with motion."

    /** Parse BLE Heart Rate Measurement (0x2A37). Flags bit0: 0=uint8,
     *  1=uint16 little-endian BPM. Returns null on malformed/implausible. */
    fun parseHeartRateMeasurement(bytes: ByteArray?): Int? {
        if (bytes == null || bytes.size < 2) return null
        val flags = bytes[0].toInt() and 0xFF
        val bpm = if (flags and 0x01 == 0) {
            bytes[1].toInt() and 0xFF
        } else {
            if (bytes.size < 3) return null
            (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
        }
        return bpm.takeIf { it in 25..230 }
    }

    fun bpmLabel(bpm: Int?, source: String, ageSec: Long?): String {
        if (bpm == null || bpm <= 0) return "Heart rate: no reading yet."
        val age = when {
            ageSec == null -> ""
            ageSec < 10 -> " · live"
            ageSec < 120 -> " · ${ageSec}s old"
            else -> " · ${ageSec / 60} min old (not live)"
        }
        return "Heart rate: $bpm bpm ($source)$age"
    }

    /** Supporting-signal classification; never an emergency by itself. */
    fun bpmRiskPoints(bpm: Int): Int = when {
        bpm <= 0 -> 0
        bpm >= 160 -> 20
        bpm >= 140 -> 15
        bpm >= 125 -> 8
        bpm in 1..40 -> 15
        else -> 0
    }

    /** Spike vs recent baseline (e.g. resting 75 -> 135 quickly). */
    fun isSpike(recent: List<Int>, latest: Int): Boolean {
        val base = recent.filter { it in 40..110 }
        if (base.size < 3 || latest < 120) return false
        return latest - base.average() >= 40
    }

    /** Normalise BPM history to 0..1 graph points (40..180 bpm window). */
    fun graphPoints(history: List<Int>): List<Float> =
        history.takeLast(60).map { ((it - 40f) / 140f).coerceIn(0f, 1f) }

    fun encodeHistory(history: List<Int>): String =
        history.takeLast(60).joinToString(",")

    fun decodeHistory(csv: String?): List<Int> =
        csv?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it in 25..230 } ?: emptyList()
}

/**
 * Child Mode: same SafeNet engine, control with the PARENT.
 * Visible monitoring (never secret), guardians = parents first,
 * auto-escalation + silent rescue forced on, lower Iris thresholds.
 * Women Mode keeps control with her; Child Mode is parent-set.
 */
object ChildModeLogic {
    const val EXPLAINER =
        "Child Mode (parent control): monitoring stays VISIBLE to the " +
        "child, guardians should be parents first, auto guardian chain " +
        "and impact/struggle rescue are forced ON, and Iris alerts at " +
        "lower risk. Turn it off only as the parent (set a safe PIN in " +
        "More so the child cannot stand down an alert alone)."
    fun orangeThreshold(childMode: Boolean) = if (childMode) 35 else 45
    fun redThreshold(childMode: Boolean) = if (childMode) 60 else 70
}
