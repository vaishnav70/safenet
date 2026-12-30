package com.vaishnav.safenet.domain

/** 2.1.0: wake listening only during Safe Journey by default. */
object WakeListeningLogic {
    fun wakeListeningAllowed(
        voiceConsent: Boolean,
        journeyActive: Boolean,
        alwaysListeningEnabled: Boolean
    ): Boolean = voiceConsent && (journeyActive || alwaysListeningEnabled)

    /** Neutral ongoing-notification title: reveals nothing to onlookers. */
    fun notificationTitle(journeyActive: Boolean): String =
        if (journeyActive) "SafeNet · Journey active" else "SafeNet"

    fun notificationText(journeyActive: Boolean): String =
        if (journeyActive) "Journey active" else "SafeNet active"
}
