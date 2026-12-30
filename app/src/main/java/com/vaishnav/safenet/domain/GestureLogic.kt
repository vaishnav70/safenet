package com.vaishnav.safenet.domain

import kotlin.math.sqrt

/**
 * Pure logic for SafeNet 2.0.0 core-freeze fixes:
 * - recognizer restart backoff (fewer restarts = fewer HyperOS beeps)
 * - custom gestures: volume-down pattern, shake pattern, handle config
 * Unit-tested on the JVM; Android layers only feed timestamps/samples.
 */
object RecognizerBackoff {
    /**
     * Delay before restarting SpeechRecognizer after a routine silence
     * error (NO_MATCH / SPEECH_TIMEOUT). The old 700 ms loop restarted
     * (and beeped on HyperOS) almost continuously with the screen off.
     * Now: first silence retries quickly (user may be mid-phrase), then
     * the gap grows to a calm 8 s. Any successful result resets count.
     */
    fun silenceDelayMs(consecutiveSilenceErrors: Int): Long = when {
        consecutiveSilenceErrors <= 1 -> 1_500L
        consecutiveSilenceErrors == 2 -> 3_000L
        consecutiveSilenceErrors == 3 -> 5_000L
        else -> 8_000L
    }

    /** Busy/network errors: slower, capped, never a tight beep loop. */
    fun errorDelayMs(consecutiveErrors: Int): Long =
        (2_000L * consecutiveErrors.coerceIn(1, 5)).coerceAtMost(10_000L)
}

/** Volume-down SOS pattern: double press, or one long press. */
object VolumeGestureLogic {
    const val DOUBLE_PRESS_WINDOW_MS = 700L
    const val LONG_PRESS_MS = 900L
    const val COOLDOWN_MS = 5_000L

    enum class Result { NONE, DOUBLE_PRESS, LONG_PRESS }
}

/**
 * Stateful volume-down detector. Feed key down/up timestamps.
 * A normal single press returns NONE (volume still lowers normally);
 * only the deliberate pattern fires, once per cooldown.
 */
class VolumeGestureDetector {
    private var lastDownAtMs = Long.MIN_VALUE
    private var downAtMs = Long.MIN_VALUE
    private var lastFiredAtMs = Long.MIN_VALUE

    fun onKeyDown(atMs: Long): VolumeGestureLogic.Result {
        if (lastFiredAtMs != Long.MIN_VALUE &&
            atMs - lastFiredAtMs < VolumeGestureLogic.COOLDOWN_MS
        ) return VolumeGestureLogic.Result.NONE
        val isDouble = lastDownAtMs != Long.MIN_VALUE &&
            atMs - lastDownAtMs in 80..VolumeGestureLogic.DOUBLE_PRESS_WINDOW_MS
        downAtMs = atMs
        lastDownAtMs = atMs
        if (isDouble) {
            lastFiredAtMs = atMs
            lastDownAtMs = Long.MIN_VALUE
            return VolumeGestureLogic.Result.DOUBLE_PRESS
        }
        return VolumeGestureLogic.Result.NONE
    }

    fun onKeyUp(atMs: Long): VolumeGestureLogic.Result {
        val held = if (downAtMs == Long.MIN_VALUE) 0L else atMs - downAtMs
        downAtMs = Long.MIN_VALUE
        if (held >= VolumeGestureLogic.LONG_PRESS_MS &&
            (lastFiredAtMs == Long.MIN_VALUE ||
                atMs - lastFiredAtMs >= VolumeGestureLogic.COOLDOWN_MS)
        ) {
            lastFiredAtMs = atMs
            lastDownAtMs = Long.MIN_VALUE
            return VolumeGestureLogic.Result.LONG_PRESS
        }
        return VolumeGestureLogic.Result.NONE
    }
}

/**
 * Shake SOS: several strong acceleration peaks in a short window.
 * Deliberately harder than walking/running: peak magnitude must exceed
 * [PEAK_G] g, with [PEAKS_NEEDED] peaks inside [WINDOW_MS].
 */
object ShakeLogic {
    const val PEAK_G = 2.6
    const val PEAKS_NEEDED = 4
    const val WINDOW_MS = 1_800L
    const val MIN_PEAK_GAP_MS = 180L
    const val COOLDOWN_MS = 8_000L

    fun magnitudeG(x: Float, y: Float, z: Float): Double {
        val ms2 = sqrt((x * x + y * y + z * z).toDouble())
        return ms2 / 9.81
    }
}

class ShakeDetector {
    private val peaks = mutableListOf<Long>()
    private var lastFiredAtMs = Long.MIN_VALUE
    private var aboveThreshold = false

    /** Returns true once when a deliberate shake pattern completes. */
    fun onSample(x: Float, y: Float, z: Float, atMs: Long): Boolean {
        if (lastFiredAtMs != Long.MIN_VALUE &&
            atMs - lastFiredAtMs < ShakeLogic.COOLDOWN_MS
        ) return false
        val g = ShakeLogic.magnitudeG(x, y, z)
        if (g < ShakeLogic.PEAK_G) {
            aboveThreshold = false
            return false
        }
        if (aboveThreshold) return false // same peak, not a new one
        aboveThreshold = true
        val last = peaks.lastOrNull()
        if (last != null && atMs - last < ShakeLogic.MIN_PEAK_GAP_MS) return false
        peaks.removeAll { atMs - it > ShakeLogic.WINDOW_MS }
        peaks += atMs
        if (peaks.size >= ShakeLogic.PEAKS_NEEDED) {
            peaks.clear()
            lastFiredAtMs = atMs
            return true
        }
        return false
    }

    fun reset() {
        peaks.clear()
        aboveThreshold = false
    }
}

/** Floating-handle placement choices (accessibility overlay). */
object HandleConfigLogic {
    val SIZES = listOf("small", "medium", "large")
    val SIDES = listOf("right", "left")
    val HEIGHTS = listOf("low", "middle", "high")

    fun normalizeSize(v: String?): String =
        v?.lowercase()?.takeIf { it in SIZES } ?: "medium"
    fun normalizeSide(v: String?): String =
        v?.lowercase()?.takeIf { it in SIDES } ?: "right"
    fun normalizeHeight(v: String?): String =
        v?.lowercase()?.takeIf { it in HEIGHTS } ?: "low"

    /** Handle text size in sp for the chosen size. */
    fun textSizeSp(size: String?): Float = when (normalizeSize(size)) {
        "small" -> 12f
        "large" -> 17f
        else -> 14f
    }

    /** Bottom offset in dp for the chosen height. */
    fun bottomOffsetDp(height: String?): Int = when (normalizeHeight(height)) {
        "middle" -> 320
        "high" -> 520
        else -> 120
    }
}
