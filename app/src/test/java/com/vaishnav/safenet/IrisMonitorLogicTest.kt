package com.vaishnav.safenet

import com.vaishnav.safenet.domain.IrisMonitorLogic
import com.vaishnav.safenet.domain.IrisSignals
import com.vaishnav.safenet.domain.RiskBand
import com.vaishnav.safenet.domain.WatchMeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IrisMonitorLogicTest {
    @Test fun greenWhenNoSignals() {
        val r = IrisMonitorLogic.evaluate(IrisSignals(batteryPct = 80))
        assertEquals(RiskBand.GREEN, r.band); assertEquals(0, r.score)
    }
    @Test fun batteryAloneNeverOrange() {
        val r = IrisMonitorLogic.evaluate(IrisSignals(batteryPct = 5))
        assertEquals(RiskBand.GREEN, r.band)
    }
    @Test fun watchMeIsYellow() {
        val r = IrisMonitorLogic.evaluate(
            IrisSignals(watchMeActive = true, batteryPct = 10))
        assertEquals(RiskBand.YELLOW, r.band)
    }
    @Test fun impactPlusStillnessRed() {
        val r = IrisMonitorLogic.evaluate(
            IrisSignals(impactPending = true, inactivitySec = 20))
        assertEquals(RiskBand.RED, r.band)
    }
    @Test fun struggleOrangeParallel() {
        val r = IrisMonitorLogic.evaluate(IrisSignals(struggle = true, watchMeActive = true))
        assertEquals(RiskBand.ORANGE, r.band)
        assertTrue(r.action.contains("ALL guardians"))
    }
    @Test fun checkinMissOrange() {
        val r = IrisMonitorLogic.evaluate(IrisSignals(checkInOverdueMin = 6))
        assertEquals(RiskBand.ORANGE, r.band)
    }
    @Test fun packetPrefilledHonestAge() {
        val p = IrisMonitorLogic.incidentPacket("silent_impact", RiskBand.RED, 85,
            28.37, 77.28, 3, 42, listOf("Mummy", "Bhaiya"), "31 Dec, 01:00 PM")
        assertTrue(p.contains("unable to speak"))
        assertTrue(p.contains("fix 3 min old"))
        assertTrue(p.contains("Mummy, Bhaiya"))
        assertTrue(p.contains("112"))
    }
    @Test fun watchMeExpiry() {
        assertTrue(WatchMeLogic.active(2000, 1000))
        assertTrue(WatchMeLogic.expired(1000, 2000))
        assertFalse(WatchMeLogic.expired(0, 2000))
    }
}
