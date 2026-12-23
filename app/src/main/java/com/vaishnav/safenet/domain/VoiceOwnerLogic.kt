package com.vaishnav.safenet.domain

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Owner-voice speaker check (1.9.0). Enrollment records the trigger phrase
 * 3 times with AudioRecord; a simple on-device profile (pitch estimate,
 * energy, zero-crossing rate, spectral band energies, RMS contour) is
 * stored ONLY on this phone. During recognition the RMS contour from
 * SpeechRecognizer.onRmsChanged is compared with the enrolled contour.
 *
 * Honest label: this is a speaker *check* to ignore other voices around
 * the user, NOT bank-grade voice biometrics. Similar voices / recordings
 * can pass, and the owner's voice can be rejected when ill or in noise —
 * tap buttons and PIN always remain as fallback.
 */
object VoiceOwnerLogic {
    const val ENROLLMENT_SAMPLES = 3
    const val SIMILARITY_THRESHOLD = 0.75
    const val HONEST_LABEL =
        "Speaker check only — not bank-grade voice biometrics. Profile " +
            "stays on this phone, never uploaded. Tap/PIN fallback always works."

    /** Feature vector from 16-bit PCM mono samples. */
    fun extractFeatures(pcm: ShortArray, sampleRate: Int = 16000): List<Double> {
        if (pcm.isEmpty()) return emptyList()
        val n = pcm.size
        var energy = 0.0; var zcr = 0
        for (i in pcm.indices) {
            val v = pcm[i] / 32768.0; energy += v * v
            if (i > 0 && (pcm[i] >= 0) != (pcm[i - 1] >= 0)) zcr++
        }
        val rms = sqrt(energy / n)
        // Spectral band energies (Goertzel) 100..4000 Hz.
        val bands = listOf(150.0, 300.0, 600.0, 1200.0, 2400.0, 3600.0).map { f ->
            goertzel(pcm, sampleRate, f)
        }
        val bandSum = bands.sum().takeIf { it > 0 } ?: 1.0
        val pitch = estimatePitchHz(pcm, sampleRate)
        return listOf(ln(rms + 1e-6), zcr.toDouble() / n, ln(pitch + 1.0)) +
            bands.map { it / bandSum }
    }

    private fun goertzel(pcm: ShortArray, sampleRate: Int, freq: Double): Double {
        val k = (0.5 + pcm.size * freq / sampleRate).toInt().coerceAtLeast(1)
        val w = 2 * Math.PI * k / pcm.size
        val coeff = 2 * kotlin.math.cos(w)
        var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
        for (s in pcm) { s0 = s / 32768.0 + coeff * s1 - s2; s2 = s1; s1 = s0 }
        return s1 * s1 + s2 * s2 - coeff * s1 * s2
    }

    /** Autocorrelation pitch, 70–400 Hz; 0 when unvoiced. */
    fun estimatePitchHz(pcm: ShortArray, sampleRate: Int = 16000): Double {
        val minLag = sampleRate / 400; val maxLag = sampleRate / 70
        if (pcm.size <= maxLag) return 0.0
        var bestLag = 0; var best = 0.0
        for (lag in minLag..maxLag) {
            var sum = 0.0
            for (i in 0 until pcm.size - lag) sum +=
                (pcm[i] / 32768.0) * (pcm[i + lag] / 32768.0)
            if (sum > best) { best = sum; bestLag = lag }
        }
        return if (bestLag > 0 && best > 0.01) sampleRate.toDouble() / bestLag else 0.0
    }

    /** Normalized RMS contour (16 buckets) from PCM — comparable with the
     * recognizer's onRmsChanged contour shape. */
    fun rmsContourFromPcm(pcm: ShortArray, buckets: Int = 16): List<Double> {
        if (pcm.isEmpty()) return emptyList()
        val per = maxOf(1, pcm.size / buckets)
        val raw = (0 until buckets).map { b ->
            val start = b * per; val end = minOf(pcm.size, start + per)
            if (start >= end) 0.0 else {
                var e = 0.0; for (i in start until end) { val v = pcm[i] / 32768.0; e += v * v }
                sqrt(e / (end - start))
            }
        }
        return normalizeContour(raw)
    }

    fun normalizeContour(values: List<Double>): List<Double> {
        if (values.isEmpty()) return emptyList()
        val max = values.maxOrNull() ?: 0.0
        if (max <= 0.0) return values.map { 0.0 }
        return values.map { (it / max).coerceIn(0.0, 1.0) }
    }

    /** Resample any contour to [buckets] by nearest index. */
    fun resample(values: List<Double>, buckets: Int = 16): List<Double> {
        if (values.isEmpty()) return emptyList()
        return normalizeContour((0 until buckets).map { b ->
            values[(b * values.size / buckets).coerceIn(0, values.size - 1)]
        })
    }

    fun cosineSimilarity(a: List<Double>, b: List<Double>): Double {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0.0
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        if (na <= 0 || nb <= 0) return 0.0
        return (dot / (sqrt(na) * sqrt(nb))).coerceIn(-1.0, 1.0)
    }

    fun averageProfiles(profiles: List<List<Double>>): List<Double> {
        val valid = profiles.filter { it.isNotEmpty() }
        if (valid.isEmpty()) return emptyList()
        val size = valid.first().size
        return (0 until size).map { i -> valid.map { it.getOrElse(i) { 0.0 } }.average() }
    }

    enum class SpeakerDecision { NO_PROFILE, OWNER, OTHER_VOICE, UNCERTAIN }

    /**
     * Gate a recognized phrase. No profile = phrase alone decides (old
     * behaviour). With a profile, low similarity = other voice ignored.
     * Missing contour data = UNCERTAIN: caller shows low confidence and
     * does not fire wake takeover, but tap/PIN still work.
     */
    fun decide(
        enrolledContour: List<Double>,
        heardRmsDb: List<Double>,
        threshold: Double = SIMILARITY_THRESHOLD
    ): Pair<SpeakerDecision, Double> {
        if (enrolledContour.isEmpty()) return SpeakerDecision.NO_PROFILE to 0.0
        // onRmsChanged is dB-ish (roughly -2..10); shift to positive.
        val heard = resample(heardRmsDb.map { (it + 4.0).coerceAtLeast(0.0) })
        if (heard.isEmpty() || heard.all { it == 0.0 })
            return SpeakerDecision.UNCERTAIN to 0.0
        // Mean-centre: raw positive contours cosine-match almost anyone.
        fun centred(v: List<Double>): List<Double> {
            val m = v.average(); return v.map { it - m }
        }
        val sim = cosineSimilarity(centred(resample(enrolledContour)), centred(heard))
        return (if (sim >= threshold) SpeakerDecision.OWNER
                else SpeakerDecision.OTHER_VOICE) to sim
    }

    fun encode(values: List<Double>): String =
        values.joinToString(",") { "%.4f".format(it) }
    fun decode(s: String): List<Double> =
        s.split(",").mapNotNull { it.trim().toDoubleOrNull() }
}

/** Automated Iris reassurance timing (1.9.0): Iris self-monitors after the
 * guardian call is placed; no user command needed. */
object ReassuranceLogic {
    const val NO_ANSWER_WAIT_MS = 25_000L
    fun isDue(
        callPlacedAtMs: Long, nowMs: Long, acknowledged: Boolean,
        stoodDown: Boolean, alreadyShown: Boolean
    ): Boolean = callPlacedAtMs > 0 && !acknowledged && !stoodDown &&
        !alreadyShown && nowMs - callPlacedAtMs >= NO_ANSWER_WAIT_MS
}

/** WhatsApp auto-send eligibility: explicit consent + accessibility on +
 * a fresh pending alert. Anything else = prefilled manual fallback. */
object WhatsAppAutoLogic {
    const val PENDING_WINDOW_MS = 120_000L
    fun canAutoSend(consent: Boolean, accessibilityEnabled: Boolean,
                    pendingAtMs: Long, nowMs: Long): Boolean =
        consent && accessibilityEnabled && pendingAtMs > 0 &&
            nowMs - pendingAtMs in 0..PENDING_WINDOW_MS
    fun isWhatsAppPackage(pkg: String?): Boolean =
        pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"
    fun isSendLabel(label: String?): Boolean {
        val l = label?.trim()?.lowercase() ?: return false
        return l == "send" || l.startsWith("send ") || l == "भेजें"
    }
}

/** Interactive game-like tutorial steps (1.9.0). Each step is practiced,
 * not just read; practice never sends a real alert. */
data class TutorialStep(
    val id: String, val title: String, val instruction: String,
    val actionLabel: String
)
object TutorialLogic {
    val steps = listOf(
        TutorialStep("home", "Your Home",
            "This is Home: Iris status, safety score and live map. Tap the highlighted card to continue.", "Tap Home card"),
        TutorialStep("map", "Live + offline map",
            "Your map works free, no billing. Practice: tap Save offline map check.", "Check offline map"),
        TutorialStep("guardian_call", "Guardian Call (silent)",
            "Iris checks on you silently — no loud voice an attacker could hear. Practice answering.", "Practice: I am safe"),
        TutorialStep("triple_tap", "Triple-tap SOS",
            "Tap the target 3 times quickly, like the logo/hero in real use.", "Tap target 3 times"),
        TutorialStep("voice", "Your voice only",
            "Enroll your voice so Iris ignores other voices around you. Practice voice test.", "Practice voice"),
        TutorialStep("guardians", "Your circle",
            "Guardians get call, SMS, WhatsApp and location in priority order.", "See my circle"),
        TutorialStep("journey", "Safe Journey",
            "Set destination + time; Iris watches and escalates if you don't arrive.", "Practice journey check"),
        TutorialStep("discreet", "Discreet mode",
            "Default ON: text + vibration only. Iris never commands loudly in danger.", "Confirm discreet ON"),
        TutorialStep("reassurance", "Iris reassurance call",
            "If guardian doesn't pick up, Iris auto-starts: 'Ha behan, main yahan hoon…'", "Practice reassurance"),
        TutorialStep("offline", "Offline ready",
            "Save your area once; map + alerts queue work without internet.", "Finish tutorial")
    )
    fun progressLabel(index: Int): String = "${index + 1}/${steps.size}"
}
