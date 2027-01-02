package com.vaishnav.safenet

import com.vaishnav.safenet.domain.WatchCenterLogic
import org.junit.Assert.*
import org.junit.Test

class WatchCenterLogicTest {
    private fun sfloat(value: Int): ByteArray =
        byteArrayOf((value and 0xFF).toByte(),
            ((value shr 8) and 0x0F).toByte())

    @Test fun parseBloodPressureMmHg() {
        // flags=0x04 (pulse present), sys 120, dia 80, MAP 93, pulse 72
        val bytes = byteArrayOf(0x04) + sfloat(120) + sfloat(80) +
            sfloat(93) + sfloat(72)
        val bp = WatchCenterLogic.parseBloodPressure(bytes)!!
        assertEquals(120, bp.systolic)
        assertEquals(80, bp.diastolic)
        assertEquals(72, bp.pulseBpm)
    }

    @Test fun parseBloodPressureRejectsImplausible() {
        val bytes = byteArrayOf(0x00) + sfloat(80) + sfloat(120) +
            sfloat(90)
        assertNull(WatchCenterLogic.parseBloodPressure(bytes))
        assertNull(WatchCenterLogic.parseBloodPressure(byteArrayOf(0, 1)))
        assertNull(WatchCenterLogic.parseBloodPressure(null))
    }

    @Test fun parsePulseOxContinuousAndSpot() {
        val cont = byteArrayOf(0x00) + sfloat(98) + sfloat(70)
        val ox = WatchCenterLogic.parsePulseOx(cont, false)!!
        assertEquals(98, ox.spo2Percent)
        assertEquals(70, ox.pulseBpm)
        val spot = byteArrayOf(0x01) + ByteArray(7) + sfloat(95) +
            sfloat(88)
        val ox2 = WatchCenterLogic.parsePulseOx(spot, true)!!
        assertEquals(95, ox2.spo2Percent)
        assertEquals(88, ox2.pulseBpm)
        assertNull(WatchCenterLogic.parsePulseOx(
            byteArrayOf(0) + sfloat(30) + sfloat(70), false))
    }

    @Test fun tiersAreHonest() {
        assertEquals(WatchCenterLogic.Tier.LIVE_VITALS,
            WatchCenterLogic.tier(true, setOf("heart rate"), false, true))
        assertEquals(WatchCenterLogic.Tier.DELAYED_SYNC,
            WatchCenterLogic.tier(true, emptySet(), true, true))
        assertEquals(WatchCenterLogic.Tier.NOTIFICATION_ONLY,
            WatchCenterLogic.tier(true, emptySet(), false, true))
        assertEquals(WatchCenterLogic.Tier.PHONE_ONLY,
            WatchCenterLogic.tier(false, emptySet(), false, false))
        assertTrue(WatchCenterLogic.tierLabel(
            WatchCenterLogic.Tier.NOTIFICATION_ONLY, emptySet())
            .contains("does not expose"))
    }

    @Test fun qrParseMacUrlAndNoiseHint() {
        val mac = WatchCenterLogic.parseQrWatch(
            "Noise watch AA:BB:CC:DD:EE:FF name=NoiseFit Pro")!!
        assertEquals("AA:BB:CC:DD:EE:FF", mac.macAddress)
        assertEquals("NoiseFit", mac.watchAppHint)
        assertTrue(mac.actionLabel.contains("directly"))
        val url = WatchCenterLogic.parseQrWatch(
            "https://noisefit.example/pair?id=1")!!
        assertEquals("https://noisefit.example/pair?id=1", url.url)
        assertNull(url.macAddress)
        assertNull(WatchCenterLogic.parseQrWatch("  "))
        assertNull(WatchCenterLogic.parseQrWatch(null))
    }

    @Test fun motionLabels() {
        assertTrue(WatchCenterLogic.motionLabel(
            List(20) { 9.8f }).contains("still"))
        assertTrue(WatchCenterLogic.motionLabel(
            listOf(9f, 15f, 4f, 16f, 3f, 14f, 9f, 15f))
            .contains("running") ||
            WatchCenterLogic.motionLabel(
                listOf(9f, 15f, 4f, 16f, 3f, 14f, 9f, 15f))
                .contains("walking"))
        assertTrue(WatchCenterLogic.motionLabel(
            listOf(9f, 9f, 35f, 9f)).contains("impact"))
    }

    @Test fun vitalsNeverAlertAlone() {
        assertTrue(WatchCenterLogic.vitalsRiskPoints(200, 85) <= 15)
        assertEquals(0, WatchCenterLogic.vitalsRiskPoints(120, 98))
        assertTrue(WatchCenterLogic.vitalsLine(0, 0, 0, 0)
            .contains("No vitals"))
        assertTrue(WatchCenterLogic.vitalsLine(72, 120, 80, 98)
            .contains("120/80"))
    }
}
