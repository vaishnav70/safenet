package com.vaishnav.safenet.domain

/** 2.1.0 Journey-only listening; 2.5.0 truthful private notification. */
object WakeListeningLogic {
    fun wakeListeningAllowed(
        voiceConsent: Boolean,
        journeyActive: Boolean,
        alwaysListeningEnabled: Boolean
    ): Boolean = voiceConsent && (journeyActive || alwaysListeningEnabled)

    /** Neutral title; lock-screen public version reveals nothing. */
    fun notificationTitle(journeyActive: Boolean): String =
        if (journeyActive) "SafeNet · Journey active" else "SafeNet"

    /**
     * Truthful ongoing-notification text (unlocked shade). The lock
     * screen still shows only the neutral public version
     * (VISIBILITY_SECRET), so this honesty does not expose the user.
     * Never claims listening when it is off, never says secret/hidden.
     */
    fun notificationText(
        journeyActive: Boolean,
        listening: Boolean = false,
        takeoverActive: Boolean = false,
        fallCheckActive: Boolean = false
    ): String = when {
        takeoverActive ->
            "SafeNet active — contacting guardians. Tap to manage."
        fallCheckActive ->
            "Safe check active — tap to respond."
        journeyActive && listening ->
            "Journey active — listening for your safety phrase. Tap to manage."
        journeyActive ->
            "Journey active — location sharing with guardians. Tap to manage."
        listening ->
            "Monitoring active — listening for your safety phrase. Tap to manage."
        else ->
            "Monitoring active — wake listening starts with Safe Journey. Tap to manage."
    }
}
