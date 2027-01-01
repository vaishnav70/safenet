package com.vaishnav.safenet

import com.vaishnav.safenet.domain.ChildModeLogic
import com.vaishnav.safenet.domain.IrisMonitorLogic
import com.vaishnav.safenet.domain.IrisSignals
import com.vaishnav.safenet.domain.RiskBand
import com.vaishnav.safenet.domain.UniversalWatchLogic
import org.junit.Assert.*
import org.junit.Test

class UniversalWatchLogicTest {
    @Test fun parseUint8Bpm() {
        assertEquals(72, UniversalWatchLogic
            .parseHeartRateMeasurement(byteArrayOf(0, 72)))
    }
    @Test fun parseUint16Bpm() {
        // flags bit0=1, 300 = 0x012C little-endian -> implausible, null;
        // 180 = 0x00B4
        assertEquals(180, UniversalWatchLogic
            .parseHeartRateMeasurement(byteArrayOf(1, 0xB4.toByte(), 0)))
        assertNull(UniversalWatchLogic
            .parseHeartRateMeasurement(byteArrayOf(1, 0x2C, 1)))
        assertNull(UniversalWatchLogic.parseHeartRateMeasurement(byteArrayOf(0)))
        assertNull(UniversalWatchLogic
            .parseHeartRateMeasurement(byteArrayOf(0, 0)))
    }
    @Test fun bpmAloneNeverOrange() {
        val r = IrisMonitorLogic.evaluate(IrisSignals(heartRateBpm = 175))
        assertEquals(RiskBand.YELLOW, r.band)
        assertTrue(r.reasons.any { it.contains("175 bpm") })
    }
    @Test fun bpmPlusStruggleEscalates() {
        val r = IrisMonitorLogic.evaluate(IrisSignals(
            struggle = true, heartRateBpm = 150, heartRateSpike = true))
        assertEquals(RiskBand.ORANGE, r.band)
    }
    @Test fun spikeAndGraph() {
        assertTrue(UniversalWatchLogic.isSpike(listOf(72, 75, 74, 76), 135))
        assertFalse(UniversalWatchLogic.isSpike(listOf(72, 75, 74), 100))
        val pts = UniversalWatchLogic.graphPoints(listOf(40, 110, 180))
        assertEquals(0f, pts[0]); assertEquals(1f, pts[2])
        assertEquals(listOf(72, 80),
            UniversalWatchLogic.decodeHistory(
                UniversalWatchLogic.encodeHistory(listOf(72, 80))))
    }
    @Test fun childModeLowerThresholds() {
        assertTrue(ChildModeLogic.orangeThreshold(true) <
            ChildModeLogic.orangeThreshold(false))
        // check-in overdue 20pts + route 25 = 45: orange both; use
        // struggle 40 alone: yellow women, orange child.
        assertEquals(RiskBand.YELLOW, IrisMonitorLogic
            .evaluate(IrisSignals(struggle = true)).band)
        assertEquals(RiskBand.ORANGE, IrisMonitorLogic
            .evaluate(IrisSignals(struggle = true, childMode = true)).band)
    }
    @Test fun packetIncludesBpm() {
        val p = IrisMonitorLogic.incidentPacket("struggle", RiskBand.ORANGE,
            55, 28.37, 77.28, 1, 60, listOf("Mummy"), "01 Jan, 07:00 PM",
            heartRateBpm = 142)
        assertTrue(p.contains("142 bpm"))
    }
}
