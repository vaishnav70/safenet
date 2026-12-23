package com.vaishnav.safenet

import com.vaishnav.safenet.domain.ReassuranceLogic
import com.vaishnav.safenet.domain.TutorialLogic
import com.vaishnav.safenet.domain.VoiceOwnerLogic
import com.vaishnav.safenet.domain.WhatsAppAutoLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class VoiceOwnerLogicTest {
    @Test fun featuresFromTone() {
        val pcm = ShortArray(16000) { (sin(it * 2 * Math.PI * 200 / 16000) * 12000).toInt().toShort() }
        val f = VoiceOwnerLogic.extractFeatures(pcm)
        assertEquals(9, f.size)
        assertTrue(VoiceOwnerLogic.estimatePitchHz(pcm) in 150.0..260.0)
        assertEquals(16, VoiceOwnerLogic.rmsContourFromPcm(pcm).size)
    }
    @Test fun ownerVsOtherVoice() {
        val enrolled = listOf(0.2,0.5,1.0,0.8,0.4,0.2,0.6,1.0,0.7,0.3,0.2,0.5,0.9,0.6,0.3,0.1)
        val ownerDb = enrolled.map { it * 10 - 4 }
        val otherDb = enrolled.reversed().map { it * 10 - 4 }
        assertEquals(VoiceOwnerLogic.SpeakerDecision.OWNER,
            VoiceOwnerLogic.decide(enrolled, ownerDb).first)
        assertEquals(VoiceOwnerLogic.SpeakerDecision.OTHER_VOICE,
            VoiceOwnerLogic.decide(enrolled, otherDb).first)
        assertEquals(VoiceOwnerLogic.SpeakerDecision.NO_PROFILE,
            VoiceOwnerLogic.decide(emptyList(), ownerDb).first)
        assertEquals(VoiceOwnerLogic.SpeakerDecision.UNCERTAIN,
            VoiceOwnerLogic.decide(enrolled, emptyList()).first)
    }
    @Test fun encodeDecodeRoundTrip() {
        val v = listOf(0.1, 0.5, 1.0)
        assertEquals(v, VoiceOwnerLogic.decode(VoiceOwnerLogic.encode(v)))
    }
    @Test fun reassuranceDueOnlyAfter25sNoAck() {
        assertFalse(ReassuranceLogic.isDue(1000, 1000 + 24_000, false, false, false))
        assertTrue(ReassuranceLogic.isDue(1000, 1000 + 25_000, false, false, false))
        assertFalse(ReassuranceLogic.isDue(1000, 1000 + 60_000, true, false, false))
        assertFalse(ReassuranceLogic.isDue(1000, 1000 + 60_000, false, true, false))
        assertFalse(ReassuranceLogic.isDue(1000, 1000 + 60_000, false, false, true))
        assertFalse(ReassuranceLogic.isDue(0, 999_999, false, false, false))
    }
    @Test fun whatsappAutoEligibility() {
        assertTrue(WhatsAppAutoLogic.canAutoSend(true, true, 1000, 2000))
        assertFalse(WhatsAppAutoLogic.canAutoSend(false, true, 1000, 2000))
        assertFalse(WhatsAppAutoLogic.canAutoSend(true, false, 1000, 2000))
        assertFalse(WhatsAppAutoLogic.canAutoSend(true, true, 1000, 1000 + 121_000))
        assertTrue(WhatsAppAutoLogic.isWhatsAppPackage("com.whatsapp"))
        assertFalse(WhatsAppAutoLogic.isWhatsAppPackage("com.example"))
        assertTrue(WhatsAppAutoLogic.isSendLabel("Send"))
        assertFalse(WhatsAppAutoLogic.isSendLabel("Attach"))
    }
    @Test fun tutorialStepsCoverAllParts() {
        val ids = TutorialLogic.steps.map { it.id }
        assertTrue(ids.containsAll(listOf("home","map","guardian_call",
            "triple_tap","voice","guardians","journey","discreet",
            "reassurance","offline")))
        assertEquals("1/10", TutorialLogic.progressLabel(0))
    }
}
