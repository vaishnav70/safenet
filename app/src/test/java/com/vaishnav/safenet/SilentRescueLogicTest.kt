package com.vaishnav.safenet

import com.vaishnav.safenet.domain.ArmedStatusLogic
import com.vaishnav.safenet.domain.DuressPinLogic
import com.vaishnav.safenet.domain.ImpactEvent
import com.vaishnav.safenet.domain.ImpactInactivityDetector
import com.vaishnav.safenet.domain.JourneyCheckInLogic
import com.vaishnav.safenet.domain.PinVerdict
import com.vaishnav.safenet.domain.StruggleDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilentRescueLogicTest {
    private val g = 9.80665f

    @Test fun impactOver3gPendingWithoutFreeFall() {
        val d = ImpactInactivityDetector()
        assertEquals(ImpactEvent.NONE, d.onSample(0f, 0f, g, 0))
        // Hit / thrown down: straight to 3.4g, no free-fall first.
        assertEquals(ImpactEvent.IMPACT_PENDING, d.onSample(0f, 0f, 3.4f * g, 100))
        assertTrue(d.pending)
    }

    @Test fun impactUnder3gIgnored() {
        val d = ImpactInactivityDetector()
        assertEquals(ImpactEvent.NONE, d.onSample(0f, 0f, 2.9f * g, 0))
        assertFalse(d.pending)
    }

    @Test fun stillnessAfterImpactKeepsPendingForCountdown() {
        val d = ImpactInactivityDetector()
        d.onSample(0f, 0f, 3.5f * g, 0)
        // Lying still ~1g for the whole 20s: never cleared.
        for (t in 500L..20_000L step 500) {
            assertEquals(ImpactEvent.NONE, d.onSample(0f, 0f, g, t))
        }
        assertTrue(d.pending)
    }

    @Test fun sustainedMovementAfterImpactClears() {
        val d = ImpactInactivityDetector()
        d.onSample(0f, 0f, 3.5f * g, 0)
        var event = ImpactEvent.NONE
        for (t in 500L..3_000L step 250) {
            event = d.onSample(0f, 0f, 1.9f * g, t)
            if (event == ImpactEvent.CLEARED_BY_MOVEMENT) break
        }
        assertEquals(ImpactEvent.CLEARED_BY_MOVEMENT, event)
        assertFalse(d.pending)
    }

    @Test fun briefJoltAfterImpactDoesNotClear() {
        val d = ImpactInactivityDetector()
        d.onSample(0f, 0f, 3.5f * g, 0)
        assertEquals(ImpactEvent.NONE, d.onSample(0f, 0f, 2.0f * g, 500))
        assertEquals(ImpactEvent.NONE, d.onSample(0f, 0f, g, 900))
        assertTrue(d.pending)
    }

    @Test fun strugglePatternFires() {
        val d = StruggleDetector()
        var fired = false
        var t = 0L
        // Erratic jerks: alternate low/high g rapidly for ~5s.
        repeat(40) { i ->
            val v = if (i % 2 == 0) 0.4f * g else 1.6f * g
            if (d.onSample(0f, 0f, v, t)) fired = true
            t += 150
        }
        assertTrue(fired)
    }

    @Test fun calmWalkingDoesNotFireStruggle() {
        val d = StruggleDetector()
        var fired = false
        var t = 0L
        repeat(100) { i ->
            val v = (1.0f + 0.25f * kotlin.math.sin(i * 0.6).toFloat()) * g
            if (d.onSample(0f, 0f, v, t)) fired = true
            t += 100
        }
        assertFalse(fired)
    }

    @Test fun duressPinVerdicts() {
        val safe = DuressPinLogic.hash("1234")
        val duress = DuressPinLogic.hash("9999")
        assertEquals(PinVerdict.SAFE, DuressPinLogic.verdict("1234", safe, duress))
        assertEquals(PinVerdict.DURESS, DuressPinLogic.verdict("9999", safe, duress))
        assertEquals(PinVerdict.WRONG, DuressPinLogic.verdict("0000", safe, duress))
        assertEquals(PinVerdict.NOT_SET, DuressPinLogic.verdict("1234", "", ""))
        assertTrue(DuressPinLogic.isValidPin("1234"))
        assertFalse(DuressPinLogic.isValidPin("12"))
        assertFalse(DuressPinLogic.isValidPin("abcd"))
    }

    @Test fun journeyCheckInMiss() {
        val start = 1_000_000L
        val expected = start + 30 * 60_000L
        // 4 min late: grace, no alert.
        assertFalse(JourneyCheckInLogic.missedCheckIn(
            start, expected, 0L, expected + 4 * 60_000L))
        // 6 min late, no check-in: alert.
        assertTrue(JourneyCheckInLogic.missedCheckIn(
            start, expected, 0L, expected + 6 * 60_000L))
        // Checked in after expected arrival: no alert.
        assertFalse(JourneyCheckInLogic.missedCheckIn(
            start, expected, expected + 2 * 60_000L, expected + 6 * 60_000L))
    }

    @Test fun armedStatusHonest() {
        val off = ArmedStatusLogic.line(
            monitoringExpected = false, heartbeatFresh = false,
            fallOn = true, shakeOn = true, silentRescueOn = true,
            voiceOn = true, journeyActive = false, takeoverActive = false)
        assertEquals("Not armed", off.first)

        val stale = ArmedStatusLogic.line(
            monitoringExpected = true, heartbeatFresh = false,
            fallOn = true, shakeOn = true, silentRescueOn = true,
            voiceOn = true, journeyActive = false, takeoverActive = false)
        assertEquals("May NOT be armed", stale.first)

        val armed = ArmedStatusLogic.line(
            monitoringExpected = true, heartbeatFresh = true,
            fallOn = false, shakeOn = true, silentRescueOn = true,
            voiceOn = false, journeyActive = true, takeoverActive = false)
        assertEquals("Armed", armed.first)
        assertTrue(armed.second.contains("impact+stillness"))
        assertTrue(armed.second.contains("Not armed: fall, voice"))
    }
}
