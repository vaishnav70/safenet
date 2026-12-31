package com.vaishnav.safenet

import com.vaishnav.safenet.domain.BandLogic
import com.vaishnav.safenet.domain.ShakeDetector
import org.junit.Assert.*
import org.junit.Test

class BandLogicTest {
    @Test fun bandDetected() {
        assertTrue(BandLogic.isLikelyBand("Noise ColorFit Pro"))
        assertFalse(BandLogic.isLikelyBand("Boat Airdopes"))
        assertTrue(BandLogic.statusLine(listOf("NoiseFit Watch"), true).contains("✓"))
        assertTrue(BandLogic.statusLine(emptyList(), false).contains("OFF"))
    }
    @Test fun shakeFourTimes() {
        val d = ShakeDetector(); var fired = false
        for (i in 0..3) {
            fired = d.onSample(30f, 0f, 0f, i * 400L)
            d.onSample(0f, 0f, 9.8f, i * 400L + 200)
        }
        assertTrue(fired)
    }
}
