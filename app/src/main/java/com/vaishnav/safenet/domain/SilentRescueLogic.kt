package com.vaishnav.safenet.domain

import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 2.9.0 Silent Rescue Engine — pure logic for the scenario where the user
 * cannot speak at all (mouth covered, knocked down, phone in pocket/bag):
 *
 * 1. Hard impact (>3g, no free-fall needed — being hit or thrown down is
 *    not a textbook fall) followed by 20s of inactivity and no cancel
 *    -> automatic SOS chain.
 * 2. Struggle pattern: sustained erratic jerks -> Guardian Call check;
 *    silence there escalates through the existing takeover path.
 * 3. Duress PIN: a second PIN that LOOKS like it cancels the alert while
 *    the incident secretly stays active and guardians keep being contacted.
 * 4. Journey check-in miss: expected arrival + grace passes with no
 *    check-in -> alert, even if the phone never moved oddly.
 * 5. Honest armed status: say exactly what is armed and what is not.
 *
 * Heuristics, not medical/police detection. False positives are cancelled
 * by the countdown / "I am safe"; false negatives remain possible.
 */

enum class ImpactEvent { NONE, IMPACT_PENDING, CLEARED_BY_MOVEMENT }

/**
 * Impact + inactivity. Feed accelerometer samples (m/s^2).
 * IMPACT_PENDING fires once at the impact; the caller starts the 20s
 * cancel countdown. If the person clearly moves again (gets up, picks
 * the phone up and walks) CLEARED_BY_MOVEMENT fires so the caller can
 * cancel silently. If neither cancel nor movement happens, the caller's
 * countdown expiry is the SOS trigger — inactivity is proven by the
 * absence of movement samples, not assumed.
 */
class ImpactInactivityDetector(
    private val impactMinG: Double = 3.0,
    private val movementMinG: Double = 1.7,
    private val movementSustainMs: Long = 1_500,
    private val cooldownMs: Long = 60_000
) {
    private var impactAtMs: Long = -1
    private var movingSinceMs: Long = -1
    private var lastFiredAtMs: Long = -1

    val pending: Boolean get() = impactAtMs >= 0

    fun reset() { impactAtMs = -1; movingSinceMs = -1 }

    fun onSample(ax: Float, ay: Float, az: Float, atMs: Long): ImpactEvent {
        val g = sqrt((ax * ax + ay * ay + az * az).toDouble()) / 9.80665
        if (impactAtMs < 0) {
            if (lastFiredAtMs >= 0 && atMs - lastFiredAtMs < cooldownMs) {
                return ImpactEvent.NONE
            }
            if (g >= impactMinG) {
                impactAtMs = atMs
                movingSinceMs = -1
                lastFiredAtMs = atMs
                return ImpactEvent.IMPACT_PENDING
            }
            return ImpactEvent.NONE
        }
        // Pending: sustained strong movement = person is up / phone in use.
        // Brief jolts (being dragged, phone shifting) do not clear it.
        if (g >= movementMinG || g <= 0.45) {
            if (movingSinceMs < 0) movingSinceMs = atMs
            if (atMs - movingSinceMs >= movementSustainMs) {
                reset()
                return ImpactEvent.CLEARED_BY_MOVEMENT
            }
        } else {
            movingSinceMs = -1
        }
        return ImpactEvent.NONE
    }
}

/**
 * Struggle: many sharp direction/magnitude jerks sustained over seconds.
 * Distinct from shake-4x (deliberate, rhythmic, ~2s) and from walking
 * (periodic, lower jerk). Fires once, then cools down.
 */
class StruggleDetector(
    private val jerkMinG: Double = 0.85,
    private val jerksNeeded: Int = 10,
    private val windowMs: Long = 6_000,
    private val cooldownMs: Long = 90_000
) {
    private val jerkTimes = ArrayDeque<Long>()
    private var prevG: Double = -1.0
    private var lastFiredAtMs: Long = -1

    fun reset() { jerkTimes.clear(); prevG = -1.0 }

    fun onSample(ax: Float, ay: Float, az: Float, atMs: Long): Boolean {
        val g = sqrt((ax * ax + ay * ay + az * az).toDouble()) / 9.80665
        val prev = prevG
        prevG = g
        if (prev < 0) return false
        if (lastFiredAtMs >= 0 && atMs - lastFiredAtMs < cooldownMs) return false
        if (abs(g - prev) >= jerkMinG) {
            jerkTimes.addLast(atMs)
            while (jerkTimes.isNotEmpty() && atMs - jerkTimes.first() > windowMs) {
                jerkTimes.removeFirst()
            }
            if (jerkTimes.size >= jerksNeeded) {
                lastFiredAtMs = atMs
                jerkTimes.clear()
                return true
            }
        }
        return false
    }
}

enum class PinVerdict { SAFE, DURESS, WRONG, NOT_SET }

object DuressPinLogic {
    /** SHA-256 hex; PINs are never stored in plain text. */
    fun hash(pin: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(("safenet-pin:" + pin.trim()).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun isValidPin(pin: String): Boolean =
        pin.trim().length in 4..8 && pin.trim().all { it.isDigit() }

    /**
     * Duress is checked first: if the user (forced) enters the duress PIN,
     * the UI must behave exactly like a normal cancel while the alert
     * secretly continues. Safe and duress PINs must differ (enforced at
     * set time); if they somehow match, duress wins — safer.
     */
    fun verdict(entered: String, safeHash: String, duressHash: String): PinVerdict {
        if (safeHash.isBlank() && duressHash.isBlank()) return PinVerdict.NOT_SET
        val h = hash(entered)
        return when {
            duressHash.isNotBlank() && h == duressHash -> PinVerdict.DURESS
            safeHash.isNotBlank() && h == safeHash -> PinVerdict.SAFE
            else -> PinVerdict.WRONG
        }
    }

    /** What the screen shows after duress: identical to a real cancel. */
    const val FAKE_CANCELLED_TEXT = "Incident stood down. Glad you are safe."
}

object JourneyCheckInLogic {
    const val GRACE_MS = 5 * 60_000L

    /**
     * Missed check-in: expected arrival + grace has passed and the last
     * check-in (or journey start) is older than the expected arrival.
     * A check-in after expected arrival pushes the deadline out by the
     * grace window from that check-in, so "running late but okay" taps
     * keep the user in control.
     */
    fun missedCheckIn(
        startedAtMs: Long,
        expectedArrivalMs: Long,
        lastCheckInMs: Long,
        nowMs: Long
    ): Boolean {
        if (startedAtMs <= 0 || expectedArrivalMs <= 0) return false
        val deadline = maxOf(expectedArrivalMs, lastCheckInMs) + GRACE_MS
        return nowMs >= deadline && lastCheckInMs < expectedArrivalMs
    }

    fun minutesUntilAlert(
        expectedArrivalMs: Long, lastCheckInMs: Long, nowMs: Long
    ): Long {
        val deadline = maxOf(expectedArrivalMs, lastCheckInMs) + GRACE_MS
        return ((deadline - nowMs) / 60_000L).coerceAtLeast(0)
    }
}

object ArmedStatusLogic {
    /**
     * Honest armed line: never claim a protection that is off or whose
     * service heartbeat is stale. Returns (headline, detail).
     */
    fun line(
        monitoringExpected: Boolean,
        heartbeatFresh: Boolean,
        fallOn: Boolean,
        shakeOn: Boolean,
        silentRescueOn: Boolean,
        voiceOn: Boolean,
        journeyActive: Boolean,
        takeoverActive: Boolean
    ): Pair<String, String> {
        if (takeoverActive) {
            return "SOS ACTIVE" to
                "Guardians are being contacted in order. Location is sending."
        }
        if (!monitoringExpected) {
            return "Not armed" to
                "Monitoring is off. Only manual SOS (tile, widget, triple-tap) works. " +
                "Turn on Guardian Mode or start a Safe Journey for automatic protection."
        }
        if (!heartbeatFresh) {
            return "May NOT be armed" to
                "Monitoring was on but the service heartbeat is stale — the phone may " +
                "have killed it. Tap to re-arm. Do not rely on automatic alerts right now."
        }
        val armed = mutableListOf<String>()
        val notArmed = mutableListOf<String>()
        if (silentRescueOn) armed += "impact+stillness" else notArmed += "impact"
        if (fallOn) armed += "fall" else notArmed += "fall"
        if (shakeOn) armed += "shake 4x" else notArmed += "shake"
        if (voiceOn) armed += "voice (Journey)" else notArmed += "voice"
        if (journeyActive) armed += "journey check-in"
        val detail = buildString {
            append("Armed: ")
            append(if (armed.isEmpty()) "nothing automatic" else armed.joinToString(", "))
            append(".")
            if (notArmed.isNotEmpty()) {
                append(" Not armed: ${notArmed.joinToString(", ")}.")
            }
            append(" Manual SOS always works.")
        }
        return "Armed" to detail
    }
}
