package com.vaishnav.safenet.domain

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 3.2.0 Watch Center — a separate tab (not buried in More) for the
 * universal-watch model. Honest capability tiers, decided by what the
 * connected watch ACTUALLY exposes over standard Bluetooth:
 *  Tier 1 LIVE VITALS: standard BLE heart rate (0x180D), blood
 *    pressure (0x1810) and/or pulse oximetry (0x1822) services.
 *  Tier 2 DELAYED SYNC: closed watch (many Noise models) whose app
 *    syncs to Health Connect — delayed, never labelled live.
 *  Tier 3 NOTIFICATION ONLY: watch mirrors phone notifications /
 *    calls; SafeNet can alert the wrist but cannot read sensors.
 *  Tier 0 PHONE ONLY: no watch — SafeNet core still complete.
 * Vitals are supporting signals only, never proof of danger and
 * never a reason to cancel/stand down an SOS.
 */
object WatchCenterLogic {
    const val BP_SERVICE_UUID = "00001810-0000-1000-8000-00805f9b34fb"
    const val BP_MEASUREMENT_UUID = "00002a35-0000-1000-8000-00805f9b34fb"
    const val PLX_SERVICE_UUID = "00001822-0000-1000-8000-00805f9b34fb"
    const val PLX_CONTINUOUS_UUID = "00002a5f-0000-1000-8000-00805f9b34fb"
    const val PLX_SPOT_UUID = "00002a5e-0000-1000-8000-00805f9b34fb"

    enum class Tier { PHONE_ONLY, NOTIFICATION_ONLY, DELAYED_SYNC, LIVE_VITALS }

    fun tier(connected: Boolean, liveServices: Set<String>,
             healthConnectSynced: Boolean, paired: Boolean): Tier = when {
        liveServices.isNotEmpty() -> Tier.LIVE_VITALS
        healthConnectSynced -> Tier.DELAYED_SYNC
        connected || paired -> Tier.NOTIFICATION_ONLY
        else -> Tier.PHONE_ONLY
    }

    fun tierLabel(tier: Tier, liveServices: Set<String>): String = when (tier) {
        Tier.LIVE_VITALS ->
            "Tier 1 · Live vitals from watch: " +
                liveServices.sorted().joinToString(", ") +
                ". Iris monitors heartbeat + motion together."
        Tier.DELAYED_SYNC ->
            "Tier 2 · Health Connect sync (delayed, not live). Your " +
                "watch app syncs there; SafeNet cannot read this watch " +
                "directly because it is a closed device."
        Tier.NOTIFICATION_ONLY ->
            "Tier 3 · Notification/call mirroring only. This watch " +
                "does not expose heart rate/BP/SpO2 to other apps, so " +
                "SafeNet can alert your wrist but cannot measure from " +
                "it. Enable SafeNet notifications in your watch app " +
                "(NoiseFit etc.) so alerts reach the watch."
        Tier.PHONE_ONLY ->
            "Tier 0 · Phone only. No watch connected — SafeNet core " +
                "safety still works fully on the phone."
    }

    /** IEEE-11073 SFLOAT (16-bit): 12-bit mantissa, 4-bit exponent. */
    fun parseSFloat(lo: Int, hi: Int): Double? {
        val raw = (lo and 0xFF) or ((hi and 0xFF) shl 8)
        if (raw == 0x07FF || raw == 0x0800 || raw == 0x07FE) return null
        var mantissa = raw and 0x0FFF
        if (mantissa >= 0x0800) mantissa -= 0x1000
        var exponent = (raw shr 12) and 0x0F
        if (exponent >= 0x08) exponent -= 0x10
        return mantissa * Math.pow(10.0, exponent.toDouble())
    }

    data class BloodPressure(val systolic: Int, val diastolic: Int,
                             val pulseBpm: Int?)

    /** BLE Blood Pressure Measurement (0x2A35). Flags bit0: kPa unit. */
    fun parseBloodPressure(bytes: ByteArray?): BloodPressure? {
        if (bytes == null || bytes.size < 7) return null
        val flags = bytes[0].toInt() and 0xFF
        fun sfloat(off: Int) = parseSFloat(
            bytes[off].toInt(), bytes[off + 1].toInt())
        var sys = sfloat(1) ?: return null
        var dia = sfloat(3) ?: return null
        if (flags and 0x01 != 0) { // kPa -> mmHg
            sys *= 7.50062; dia *= 7.50062
        }
        // Optional fields after MAP(5-6): timestamp(7) bit1, pulse bit2.
        var off = 7
        if (flags and 0x02 != 0) off += 7
        val pulse = if (flags and 0x04 != 0 && bytes.size >= off + 2)
            sfloat(off)?.toInt()?.takeIf { it in 25..230 } else null
        val s = sys.toInt(); val d = dia.toInt()
        if (s !in 50..260 || d !in 30..180 || s <= d) return null
        return BloodPressure(s, d, pulse)
    }

    data class PulseOx(val spo2Percent: Int, val pulseBpm: Int?)

    /** PLX Continuous (0x2A5F) / Spot-Check (0x2A5E): flags, then
     *  SpO2 SFLOAT + pulse SFLOAT (spot-check may carry timestamp
     *  first when flag bit0 set — handled by offset). */
    fun parsePulseOx(bytes: ByteArray?, spotCheck: Boolean): PulseOx? {
        if (bytes == null || bytes.size < 5) return null
        val flags = bytes[0].toInt() and 0xFF
        var off = 1
        if (spotCheck && flags and 0x01 != 0) off += 7 // timestamp
        if (bytes.size < off + 4) return null
        val spo2 = parseSFloat(bytes[off].toInt(),
            bytes[off + 1].toInt()) ?: return null
        val pulse = parseSFloat(bytes[off + 2].toInt(),
            bytes[off + 3].toInt())?.toInt()?.takeIf { it in 25..230 }
        val s = spo2.toInt()
        if (s !in 50..100) return null
        return PulseOx(s, pulse)
    }

    /** Phone motion label from accelerometer magnitude samples (m/s²).
     *  Watch motion is only readable if the watch exposes it; phone
     *  motion is the honest always-available source. */
    fun motionLabel(magnitudes: List<Float>): String {
        if (magnitudes.size < 4) return "Motion: measuring…"
        val mean = magnitudes.average()
        val variance = magnitudes.map { (it - mean) * (it - mean) }
            .average()
        val sd = sqrt(variance)
        val peak = magnitudes.maxOrNull() ?: 0f
        return when {
            peak > 29.4f -> "Motion: strong impact/jerk detected"
            sd > 3.5 -> "Motion: running / vigorous movement"
            sd > 1.2 -> "Motion: walking / moving"
            sd > 0.35 -> "Motion: light movement"
            else -> "Motion: still"
        }
    }

    fun motionIntensity(magnitudes: List<Float>): Float {
        if (magnitudes.isEmpty()) return 0f
        val mean = magnitudes.average()
        val sd = sqrt(magnitudes.map { (it - mean) * (it - mean) }
            .average())
        return (sd / 6.0).toFloat().coerceIn(0f, 1f)
    }

    data class QrWatchLink(
        val raw: String,
        val url: String?,
        val macAddress: String?,
        val deviceName: String?,
        val watchAppHint: String?,
        val actionLabel: String
    )

    private val MAC_REGEX = Regex(
        "(?i)\\b([0-9A-F]{2}[:-]){5}[0-9A-F]{2}\\b")
    private val URL_REGEX = Regex("(?i)https?://[^\\s\"'<>]+")

    /**
     * Parse a watch QR code. Watch QRs usually encode: a watch-app
     * download/pairing URL (NoiseFit etc.), a MAC address, or a
     * device name/serial. SafeNet opens the watch app link (so the
     * vendor app can pair + enable notifications) and/or connects
     * directly by MAC over BLE. It never claims the QR alone gives
     * sensor access on a closed watch.
     */
    fun parseQrWatch(rawInput: String?): QrWatchLink? {
        val raw = rawInput?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val url = URL_REGEX.find(raw)?.value?.trimEnd('.', ',', ')')
        val mac = MAC_REGEX.find(raw)?.value
            ?.replace('-', ':')?.uppercase()
        val lower = raw.lowercase()
        val appHint = when {
            "noise" in lower -> "NoiseFit"
            "colorfit" in lower -> "NoiseFit (ColorFit)"
            "boat" in lower || "crest" in lower -> "boAt Crest"
            "fire" in lower && "boltt" in lower -> "Fire-Boltt app"
            "fastrack" in lower || "reflex" in lower -> "Fastrack Reflex"
            "amazfit" in lower || "zepp" in lower -> "Zepp"
            "garmin" in lower -> "Garmin Connect"
            "fitbit" in lower -> "Fitbit"
            "samsung" in lower || "galaxy" in lower -> "Galaxy Wearable"
            else -> null
        }
        val name = listOf("name=", "device=", "model=")
            .firstNotNullOfOrNull { key ->
                val i = lower.indexOf(key)
                if (i < 0) null else raw.substring(i + key.length)
                    .takeWhile { it != '&' && it != ';' && it != ',' }
                    .trim().takeIf { it.isNotEmpty() }
            }
        val action = when {
            mac != null -> "Connect watch directly by Bluetooth ($mac)"
            url != null && appHint != null ->
                "Open $appHint link to pair + enable notifications, " +
                    "then scan in Watch Center"
            url != null -> "Open watch link, then scan in Watch Center"
            else -> "QR noted — scan watches below to connect"
        }
        return QrWatchLink(raw, url, mac, name, appHint, action)
    }

    fun vitalsLine(bpm: Int, bpSys: Int, bpDia: Int, spo2: Int): String {
        val parts = mutableListOf<String>()
        if (bpm > 0) parts += "♥ $bpm bpm"
        if (bpSys > 0 && bpDia > 0) parts += "BP $bpSys/$bpDia"
        if (spo2 > 0) parts += "SpO2 $spo2%"
        return if (parts.isEmpty())
            "No vitals yet — connect a watch that exposes them, or " +
                "use the delayed Health Connect tier."
        else parts.joinToString(" · ")
    }

    /** BP/SpO2 supporting points; capped, never alert alone. */
    fun vitalsRiskPoints(bpSys: Int, spo2: Int): Int {
        var p = 0
        if (bpSys >= 180) p += 10 else if (bpSys >= 160) p += 6
        if (spo2 in 1..89) p += 12 else if (spo2 in 90..93) p += 6
        return p.coerceAtMost(15)
    }

    fun isFresh(atMs: Long, nowMs: Long, maxAgeMs: Long = 300_000) =
        atMs > 0 && nowMs - atMs in 0..maxAgeMs

    fun ageLabel(atMs: Long, nowMs: Long): String {
        if (atMs <= 0) return "never"
        val sec = abs(nowMs - atMs) / 1000
        return when {
            sec < 10 -> "live"
            sec < 120 -> "${sec}s old"
            else -> "${sec / 60} min old (not live)"
        }
    }
}
