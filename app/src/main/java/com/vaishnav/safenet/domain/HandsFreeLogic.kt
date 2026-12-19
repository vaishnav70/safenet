package com.vaishnav.safenet.domain

/**
 * Pure (Android-free) logic for SafeNet 1.2.0 hands-free triggers:
 * triple-tap detection (in-app + accessibility service) and the setup
 * checklist status shown on Home. Unit-tested on the JVM; the UI/service
 * layers only feed it timestamps / system-state booleans.
 */

// ------------------------------------------------------------- triple tap
/**
 * Triple-tap SOS trigger: three taps inside [WINDOW_MS] (first to third).
 * Used by the in-app triple-tap target and by the accessibility service
 * (which forwards tap timestamps); the detector itself knows nothing
 * about Android views or accessibility events.
 */
object TripleTapLogic {
    /** First-to-third tap window. Long enough for a scared user, short
     *  enough that ordinary tapping around the app does not fire. */
    const val WINDOW_MS = 1_500L

    /** Taps closer than this are switch/contact bounce, not intent. */
    const val MIN_GAP_MS = 50L

    /** After firing, ignore taps this long so a 4th/5th tap (or the same
     *  burst seen by both in-app and accessibility paths) cannot re-fire. */
    const val COOLDOWN_MS = 3_000L

    /** True when the last three timestamps form a triple tap. */
    fun isTripleTap(timestampsMs: List<Long>, windowMs: Long = WINDOW_MS): Boolean {
        if (timestampsMs.size < 3) return false
        val (a, b, c) = timestampsMs.takeLast(3)
        return a < b && b < c &&
            b - a >= MIN_GAP_MS && c - b >= MIN_GAP_MS &&
            c - a <= windowMs
    }
}

/**
 * Stateful triple-tap detector. Feed every tap timestamp (same clock);
 * [onTap] returns true exactly once per triple-tap burst.
 */
class TripleTapDetector(
    private val windowMs: Long = TripleTapLogic.WINDOW_MS,
    private val cooldownMs: Long = TripleTapLogic.COOLDOWN_MS
) {
    private val taps = mutableListOf<Long>()
    private var lastFiredAtMs: Long = Long.MIN_VALUE

    /** Taps currently counted toward a triple tap (for UI feedback). */
    val pendingTapCount: Int get() = taps.size

    fun reset() {
        taps.clear()
    }

    fun onTap(atMs: Long): Boolean {
        if (lastFiredAtMs != Long.MIN_VALUE && atMs - lastFiredAtMs < cooldownMs) {
            return false // same burst / double path: do not re-fire
        }
        val last = taps.lastOrNull()
        if (last != null) {
            if (atMs <= last) return false // out-of-order / duplicate clock tick
            if (atMs - last < TripleTapLogic.MIN_GAP_MS) return false // bounce
            if (atMs - taps.first() > windowMs) {
                // Window expired: this tap starts a fresh burst. Keep any
                // recent taps that could still complete a triple with it.
                taps.removeAll { atMs - it > windowMs }
            }
        }
        taps += atMs
        if (TripleTapLogic.isTripleTap(taps, windowMs)) {
            taps.clear()
            lastFiredAtMs = atMs
            return true
        }
        // Keep only taps that can still be part of a future triple.
        taps.removeAll { atMs - it > windowMs }
        return false
    }
}

// --------------------------------------------------------- setup checklist
enum class SetupItem(val title: String, val essential: Boolean) {
    GUARDIANS("Guardians in your circle", essential = true),
    PERMISSIONS("Location, microphone & notification permissions", essential = true),
    GUARDIAN_MODE("Guardian Mode monitoring running", essential = true),
    BATTERY_UNRESTRICTED("Battery use: Unrestricted", essential = true),
    FULL_SCREEN_ALERTS("Full-screen / lock-screen alerts allowed", essential = true),
    ACCESSIBILITY_TRIPLE_TAP("Accessibility triple-tap trigger", essential = false),
    DEFAULT_ASSISTANT("SafeNet as default assistant", essential = false),
    SMS_FALLBACK("Direct SMS fallback (permission + consent)", essential = false)
}

/**
 * System/app state the checklist is computed from. The UI fills this in
 * from Android APIs (permissions, PowerManager, NotificationManager,
 * accessibility settings, default-assistant role) and LocalStore consent
 * flags; this file only decides what "done" means.
 */
data class SetupState(
    val guardianCount: Int = 0,
    val locationPermission: Boolean = false,
    val microphonePermission: Boolean = false,
    val notificationPermission: Boolean = false,
    /** Voice-trigger and/or fall-detection consent turned on in-app. */
    val guardianModeConsent: Boolean = false,
    /** Visible monitoring foreground service actually running. */
    val monitoringRunning: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    /** canUseFullScreenIntent() / lock-screen notifications allowed. */
    val fullScreenAlertsAllowed: Boolean = false,
    val accessibilityServiceEnabled: Boolean = false,
    val defaultAssistant: Boolean = false,
    val smsPermission: Boolean = false,
    val smsFallbackConsent: Boolean = false
)

data class SetupChecklistItem(
    val item: SetupItem,
    val done: Boolean,
    /** One-line next step when not done; empty when done. */
    val actionHint: String
) {
    val essential: Boolean get() = item.essential
    val title: String get() = item.title
}

data class SetupChecklistStatus(
    val items: List<SetupChecklistItem>
) {
    val doneCount: Int get() = items.count { it.done }
    val totalCount: Int get() = items.size
    val percentDone: Int get() = if (totalCount == 0) 100 else doneCount * 100 / totalCount
    val essentialDoneCount: Int get() = items.count { it.essential && it.done }
    val essentialTotalCount: Int get() = items.count { it.essential }

    /** Hands-free protection is actually armed: every essential step done. */
    val allEssentialDone: Boolean get() = items.all { !it.essential || it.done }
    val allDone: Boolean get() = items.all { it.done }

    /** First essential gap, else first recommended gap, else null. */
    val nextItem: SetupChecklistItem?
        get() = items.firstOrNull { it.essential && !it.done }
            ?: items.firstOrNull { !it.done }
}

object SetupChecklistLogic {

    fun evaluate(state: SetupState): SetupChecklistStatus {
        val permissionsDone = state.locationPermission &&
            state.microphonePermission && state.notificationPermission
        // Consent alone is not protection: monitoring must be running.
        val guardianModeDone = state.guardianModeConsent && state.monitoringRunning
        // Direct SMS needs BOTH the Android permission and in-app consent
        // (same gate as GuardianContactLogic.smsMode).
        val smsDone = state.smsPermission && state.smsFallbackConsent

        fun item(item: SetupItem, done: Boolean, hint: String) =
            SetupChecklistItem(item, done, if (done) "" else hint)

        return SetupChecklistStatus(
            listOf(
                item(
                    SetupItem.GUARDIANS, state.guardianCount > 0,
                    "Add at least one guardian (Circle tab) so Iris has someone to alert."
                ),
                item(
                    SetupItem.PERMISSIONS, permissionsDone,
                    "Grant location, microphone and notification permissions."
                ),
                item(
                    SetupItem.GUARDIAN_MODE, guardianModeDone,
                    if (state.guardianModeConsent) {
                        "Consent is on — start Guardian Mode monitoring so it is armed."
                    } else {
                        "Turn on voice-trigger and/or fall consent, then start monitoring."
                    }
                ),
                item(
                    SetupItem.BATTERY_UNRESTRICTED, state.batteryUnrestricted,
                    "Settings → Apps → SafeNet → Battery → Unrestricted."
                ),
                item(
                    SetupItem.FULL_SCREEN_ALERTS, state.fullScreenAlertsAllowed,
                    "Allow full-screen notifications and lock-screen alerts for SafeNet."
                ),
                item(
                    SetupItem.ACCESSIBILITY_TRIPLE_TAP, state.accessibilityServiceEnabled,
                    "Optional: enable the SafeNet accessibility service for triple-tap SOS."
                ),
                item(
                    SetupItem.DEFAULT_ASSISTANT, state.defaultAssistant,
                    "Optional: set SafeNet as the default assistant app."
                ),
                item(
                    SetupItem.SMS_FALLBACK, smsDone,
                    "Optional: grant SMS permission and turn on SMS-fallback consent."
                )
            )
        )
    }
}
