package com.vaishnav.safenet

import com.vaishnav.safenet.domain.SafetyStatusLogic
import org.junit.Assert.*
import org.junit.Test

class SafetyStatusLogicTest {

    @Test fun readinessPhoneOnlyCanBeReady() {
        val r = SafetyStatusLogic.readiness(
            guardianCount = 2, monitoringArmed = true,
            phoneBatteryPercent = 80, watchConnected = false,
            watchBatteryPercent = -1, notificationsAllowed = true,
            sharingStopped = false)
        assertTrue(r.headline.contains("phone alone"))
        assertEquals(7, r.checks.size)
        val noGuardian = SafetyStatusLogic.readiness(
            0, true, 80, true, 90, true, false)
        assertTrue(noGuardian.headline.contains("add a guardian"))
        val lowBatt = SafetyStatusLogic.readiness(
            1, true, 15, true, 8, true, false)
        assertTrue(lowBatt.checks.any {
            it.label == "Phone battery" && !it.ok })
        assertTrue(lowBatt.checks.any {
            it.detail.contains("critical") })
    }

    @Test fun batteryWarningOncePerLevelDrop() {
        assertEquals(SafetyStatusLogic.BatteryLevel.UNKNOWN,
            SafetyStatusLogic.batteryLevel(-1))
        assertFalse(SafetyStatusLogic.shouldWarnBattery(
            50, SafetyStatusLogic.BatteryLevel.UNKNOWN))
        assertTrue(SafetyStatusLogic.shouldWarnBattery(
            18, SafetyStatusLogic.BatteryLevel.OK))
        assertFalse(SafetyStatusLogic.shouldWarnBattery(
            15, SafetyStatusLogic.BatteryLevel.LOW))
        assertTrue(SafetyStatusLogic.shouldWarnBattery(
            9, SafetyStatusLogic.BatteryLevel.LOW))
        assertTrue(SafetyStatusLogic.batteryWarningText("Watch", 9)
            .contains("critical"))
    }

    @Test fun disconnectAlertRules() {
        val now = 1_000_000_000L
        assertTrue(SafetyStatusLogic.shouldAlertDisconnect(
            true, false, true, now, 0L))
        // user tapped Disconnect -> no alert
        assertFalse(SafetyStatusLogic.shouldAlertDisconnect(
            true, true, true, now, 0L))
        // alerts off -> no alert
        assertFalse(SafetyStatusLogic.shouldAlertDisconnect(
            true, false, false, now, 0L))
        // never connected -> no alert
        assertFalse(SafetyStatusLogic.shouldAlertDisconnect(
            false, false, true, now, 0L))
        // cooldown: flapping link stays quiet
        assertFalse(SafetyStatusLogic.shouldAlertDisconnect(
            true, false, true, now, now - 60_000L))
        assertTrue(SafetyStatusLogic.disconnectAlertText("Noise")
            .contains("not an emergency"))
    }

    @Test fun honestStatesNeverOverclaim() {
        assertEquals(SafetyStatusLogic.HonestState.SEEN,
            SafetyStatusLogic.honestState("acknowledged"))
        assertTrue(SafetyStatusLogic.honestLabel("acknowledged")
            .contains("not proof"))
        // handed to network != delivered
        assertEquals(SafetyStatusLogic.HonestState.SENDING,
            SafetyStatusLogic.honestState("sms_sent", 5_000L))
        assertEquals(SafetyStatusLogic.HonestState.NOT_DELIVERED,
            SafetyStatusLogic.honestState("sms_sent", 61_000L))
        assertEquals(SafetyStatusLogic.HonestState.NOT_SENT_YET,
            SafetyStatusLogic.honestState("whatsapp_prepared"))
        assertEquals(SafetyStatusLogic.HonestState.NOT_DELIVERED,
            SafetyStatusLogic.honestState("provider_pending"))
        assertEquals(SafetyStatusLogic.HonestState.STAND_DOWN_REQUESTED,
            SafetyStatusLogic.honestState("stood_down"))
        assertEquals(SafetyStatusLogic.HonestState.CLOSED_UNCONFIRMED,
            SafetyStatusLogic.honestState("done"))
        // no honest label contains a forbidden claim
        SafetyStatusLogic.HonestState.entries.forEach {
            assertFalse(it.label,
                SafetyStatusLogic.containsForbiddenClaim(it.label))
        }
        assertTrue(SafetyStatusLogic.containsForbiddenClaim(
            "Help is on the way"))
    }

    @Test fun whoCanSeeAndStopSharing() {
        val names = listOf("Maa", "Bhaiya")
        // between alerts: nobody
        assertTrue(SafetyStatusLogic.whoCanSee(
            names, alertActive = false, sharingStopped = false)
            .isEmpty())
        assertEquals(names, SafetyStatusLogic.whoCanSee(
            names, alertActive = true, sharingStopped = false))
        // stop sharing wins even mid-alert
        assertTrue(SafetyStatusLogic.whoCanSee(
            names, alertActive = true, sharingStopped = true)
            .isEmpty())
        assertTrue(SafetyStatusLogic.whoCanSeeLine(
            names, true, true).contains("nobody"))
        assertTrue(SafetyStatusLogic.stopSharingLine(true)
            .contains("not cancelled"))
        assertEquals("Safety Status", SafetyStatusLogic.SCREEN_TITLE)
        assertEquals("Open to view",
            SafetyStatusLogic.SECRET_NOTIFICATION_TEXT)
    }
}
