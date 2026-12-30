package com.vaishnav.safenet

import com.vaishnav.safenet.domain.WakeListeningLogic
import org.junit.Assert.*
import org.junit.Test

class WakeListeningLogicTest {
    @Test fun guardianModeAloneDoesNotListen() {
        assertFalse(WakeListeningLogic.wakeListeningAllowed(true, journeyActive=false, alwaysListeningEnabled=false))
    }
    @Test fun journeyListens() {
        assertTrue(WakeListeningLogic.wakeListeningAllowed(true, journeyActive=true, alwaysListeningEnabled=false))
    }
    @Test fun alwaysSettingListensWithConsent() {
        assertTrue(WakeListeningLogic.wakeListeningAllowed(true, journeyActive=false, alwaysListeningEnabled=true))
        assertFalse(WakeListeningLogic.wakeListeningAllowed(false, journeyActive=true, alwaysListeningEnabled=true))
    }
    @Test fun truthfulPrivateNotificationWording() {
        // Unlocked shade text is truthful; lock-screen public version
        // (SafetyPolicyLogic) stays neutral and reveals nothing.
        assertEquals("SafeNet · Journey active", WakeListeningLogic.notificationTitle(true))
        assertTrue(WakeListeningLogic.notificationText(
            journeyActive = true, listening = true)
            .contains("listening for your safety phrase"))
        assertTrue(WakeListeningLogic.notificationText(
            journeyActive = true, listening = false)
            .contains("location sharing"))
        assertFalse(WakeListeningLogic.notificationText(
            journeyActive = false, listening = false)
            .contains("listening for", true))
        assertTrue(WakeListeningLogic.notificationText(
            journeyActive = false, takeoverActive = true)
            .contains("contacting guardians"))
        val all = WakeListeningLogic.notificationText(true, listening = true) +
            WakeListeningLogic.notificationText(false)
        assertFalse(all.contains("secret", true))
        assertFalse(all.contains("hidden", true))
        assertFalse(all.contains("invisible", true))
    }
}
