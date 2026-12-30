package com.vaishnav.safenet

import com.vaishnav.safenet.domain.TriggerLogic
import com.vaishnav.safenet.domain.VoiceOwnerLogic
import org.junit.Assert.*
import org.junit.Test

class TriggerLogicTest {
    @Test fun duplicateBlocked() {
        assertFalse(TriggerLogic.shouldStart(true, 0, 100_000))
        assertFalse(TriggerLogic.shouldStart(false, 50_000, 80_000))
        assertTrue(TriggerLogic.shouldStart(false, 0, 80_000))
        assertTrue(TriggerLogic.shouldStart(false, 10_000, 80_000))
    }
    @Test fun voiceNeverLockout() {
        for (d in VoiceOwnerLogic.SpeakerDecision.values())
            assertTrue(TriggerLogic.voiceMayProceed(d))
    }
    @Test fun statusAndWhatsApp() {
        assertTrue(TriggerLogic.statusLine(true, false).contains("SOS ACTIVE"))
        assertTrue(TriggerLogic.statusLine(false, false).contains("ready"))
        assertEquals("prepared_message", TriggerLogic.whatsAppMode(false, true))
        assertEquals("optional_auto_send", TriggerLogic.whatsAppMode(true, true))
    }
}
