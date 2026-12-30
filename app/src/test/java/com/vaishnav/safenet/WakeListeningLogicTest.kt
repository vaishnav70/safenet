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
    @Test fun neutralNotificationWording() {
        val all = WakeListeningLogic.notificationTitle(true) + WakeListeningLogic.notificationText(true) +
            WakeListeningLogic.notificationTitle(false) + WakeListeningLogic.notificationText(false)
        assertFalse(all.contains("listening", true))
        assertFalse(all.contains("guardian", true))
        assertFalse(all.contains("fall", true))
        assertEquals("SafeNet · Journey active", WakeListeningLogic.notificationTitle(true))
    }
}
