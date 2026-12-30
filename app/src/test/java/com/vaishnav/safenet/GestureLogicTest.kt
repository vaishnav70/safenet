package com.vaishnav.safenet

import com.vaishnav.safenet.domain.HandleConfigLogic
import com.vaishnav.safenet.domain.RecognizerBackoff
import com.vaishnav.safenet.domain.ShakeDetector
import com.vaishnav.safenet.domain.VolumeGestureDetector
import com.vaishnav.safenet.domain.VolumeGestureLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureLogicTest {

    @Test fun silenceBackoffCalmsDown() {
        assertEquals(1_500L, RecognizerBackoff.silenceDelayMs(1))
        assertTrue(RecognizerBackoff.silenceDelayMs(2) >
            RecognizerBackoff.silenceDelayMs(1))
        assertEquals(8_000L, RecognizerBackoff.silenceDelayMs(99))
        assertTrue(RecognizerBackoff.errorDelayMs(99) <= 10_000L)
    }

    @Test fun volumeDoublePressFiresOnce() {
        val d = VolumeGestureDetector()
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyDown(1_000))
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyUp(1_100))
        assertEquals(VolumeGestureLogic.Result.DOUBLE_PRESS, d.onKeyDown(1_400))
        // Cooldown: immediate repeat does not re-fire.
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyDown(1_800))
    }

    @Test fun volumeSingleAndSlowPressesDoNotFire() {
        val d = VolumeGestureDetector()
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyDown(0))
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyUp(120))
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyDown(2_000))
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyUp(2_120))
    }

    @Test fun volumeLongPressFires() {
        val d = VolumeGestureDetector()
        assertEquals(VolumeGestureLogic.Result.NONE, d.onKeyDown(0))
        assertEquals(VolumeGestureLogic.Result.LONG_PRESS, d.onKeyUp(1_000))
    }

    @Test fun shakeNeedsFourStrongPeaks() {
        val d = ShakeDetector()
        var fired = false
        // 4 peaks of ~3g separated by calm samples.
        for (i in 0 until 4) {
            val t = i * 400L
            fired = d.onSample(29f, 0f, 0f, t) || fired
            d.onSample(0f, 0f, 9.81f, t + 200)
        }
        assertTrue(fired)
    }

    @Test fun walkingDoesNotShakeFire() {
        val d = ShakeDetector()
        var fired = false
        for (i in 0 until 40) {
            fired = d.onSample(3f, 2f, 10f, i * 200L) || fired
        }
        assertFalse(fired)
    }

    @Test fun handleConfigNormalizes() {
        assertEquals("medium", HandleConfigLogic.normalizeSize("huge"))
        assertEquals("large", HandleConfigLogic.normalizeSize("LARGE"))
        assertEquals("right", HandleConfigLogic.normalizeSide(null))
        assertEquals("left", HandleConfigLogic.normalizeSide("left"))
        assertEquals(120, HandleConfigLogic.bottomOffsetDp("low"))
        assertTrue(HandleConfigLogic.textSizeSp("large") >
            HandleConfigLogic.textSizeSp("small"))
    }
}
