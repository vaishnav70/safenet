package com.vaishnav.safenet

import com.vaishnav.safenet.domain.FallCountdownDecision
import com.vaishnav.safenet.domain.FallTakeoverLogic
import com.vaishnav.safenet.domain.GuardianContact
import com.vaishnav.safenet.domain.GuardianContactLogic
import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.IncidentLogic
import com.vaishnav.safenet.domain.SmsMode
import com.vaishnav.safenet.domain.VoiceAnswer
import com.vaishnav.safenet.domain.VoiceAnswerLogic
import com.vaishnav.safenet.domain.WakeAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncidentLogicTest {

    @Test fun guardianCall_safeAnswer_noIncident() {
        assertNull(IncidentLogic.levelForGuardianCall(answeredSafe = true, saidHelp = false, silent = false))
    }

    @Test fun guardianCall_madad_isEmergency() {
        assertEquals(IncidentLevel.L3,
            IncidentLogic.levelForGuardianCall(answeredSafe = false, saidHelp = true, silent = false))
    }

    @Test fun guardianCall_silence_isSilentSos() {
        assertEquals(IncidentLevel.L2,
            IncidentLogic.levelForGuardianCall(answeredSafe = false, saidHelp = false, silent = true))
    }

    @Test fun unacknowledged_escalatesAfterThreshold() {
        assertEquals(IncidentLevel.L1, IncidentLogic.escalateIfUnacknowledged(IncidentLevel.L1, 2, false))
        assertEquals(IncidentLevel.L2, IncidentLogic.escalateIfUnacknowledged(IncidentLevel.L1, 3, false))
        assertEquals(IncidentLevel.L4, IncidentLogic.escalateIfUnacknowledged(IncidentLevel.L3, 5, false))
        assertEquals(IncidentLevel.L4, IncidentLogic.escalateIfUnacknowledged(IncidentLevel.L4, 999, false))
    }

    @Test fun acknowledged_neverEscalates() {
        assertEquals(IncidentLevel.L2, IncidentLogic.escalateIfUnacknowledged(IncidentLevel.L2, 60, true))
    }

    @Test fun overdueJourney_levels() {
        assertNull(IncidentLogic.levelForOverdueJourney(3))
        assertEquals(IncidentLevel.L1, IncidentLogic.levelForOverdueJourney(10))
        assertEquals(IncidentLevel.L2, IncidentLogic.levelForOverdueJourney(20))
        assertEquals(IncidentLevel.L3, IncidentLogic.levelForOverdueJourney(45))
    }

    @Test fun indianMobile_validationAndNormalization() {
        assertTrue(IncidentLogic.isValidIndianMobile("9876543210"))
        assertTrue(IncidentLogic.isValidIndianMobile("+91 98765 43210"))
        assertFalse(IncidentLogic.isValidIndianMobile("12345"))
        assertFalse(IncidentLogic.isValidIndianMobile("5876543210"))
        assertEquals("+919876543210", IncidentLogic.normalizeIndianMobile("09876543210"))
    }

    // ------------------------------------------------- fuzzy voice answers
    @Test fun voice_helpHindiEnglishAndFuzzyVariants() {
        for (heard in listOf(
            "madad", "madad karo", "maddad", "madat chahiye", "bachao",
            "bachaao", "bachao mujhe", "help", "help me", "helpme", "halp",
            "please help me", "emergency", "khatra hai", "sos"
        )) {
            assertEquals(heard, VoiceAnswer.HELP, VoiceAnswerLogic.classify(heard))
        }
    }

    @Test fun voice_helpDevanagari() {
        for (heard in listOf(
            "मदद", "मदद करो", "मदत करो", "बचाओ", "मुझे बचाओ", "हेल्प",
            "सहायता चाहिए", "खतरा है", "ठीक नहीं हूँ", "मैं सुरक्षित नहीं हूँ"
        )) {
            assertEquals(heard, VoiceAnswer.HELP, VoiceAnswerLogic.classify(heard))
        }
    }

    @Test fun voice_safeAnswersHindiEnglishDevanagari() {
        for (heard in listOf(
            "main theek hoon", "main thik hun", "theek hoon", "sab theek hai",
            "i am safe", "i'm safe", "safe hoon", "i am okay",
            "मैं ठीक हूँ", "मैं ठीक हूं", "ठीक है", "सब ठीक है",
            "मैं सुरक्षित हूँ", "madad nahi chahiye", "मदद नहीं चाहिए"
        )) {
            assertEquals(heard, VoiceAnswer.SAFE, VoiceAnswerLogic.classify(heard))
        }
    }

    @Test fun voice_negationsAndConfusables_neverSafeOrHelpByAccident() {
        // Negated safe is help, never safe.
        assertEquals(VoiceAnswer.HELP, VoiceAnswerLogic.classify("i am not safe"))
        assertEquals(VoiceAnswer.HELP, VoiceAnswerLogic.classify("main theek nahi hoon"))
        assertEquals(VoiceAnswer.HELP, VoiceAnswerLogic.classify("unsafe"))
        // Confusable ordinary words do not fuzzy-match help words.
        assertEquals(VoiceAnswer.UNKNOWN, VoiceAnswerLogic.classify("madam"))
        assertEquals(VoiceAnswer.UNKNOWN, VoiceAnswerLogic.classify("that was helpful"))
        assertEquals(VoiceAnswer.UNKNOWN, VoiceAnswerLogic.classify(""))
        assertEquals(VoiceAnswer.UNKNOWN, VoiceAnswerLogic.classify("aaj mausam achha hai"))
        // Negated help does not override a simultaneous cry for help.
        assertEquals(VoiceAnswer.HELP, VoiceAnswerLogic.classify("madad nahi, bachao"))
    }

    @Test fun voice_standDownAndStatus() {
        assertEquals(VoiceAnswer.STAND_DOWN, VoiceAnswerLogic.classify("cancel sos"))
        assertEquals(VoiceAnswer.STAND_DOWN, VoiceAnswerLogic.classify("alert band karo"))
        assertEquals(VoiceAnswer.STAND_DOWN, VoiceAnswerLogic.classify("अलर्ट बंद करो"))
        assertEquals(VoiceAnswer.STAND_DOWN, VoiceAnswerLogic.classify("ruk jao"))
        assertEquals(VoiceAnswer.STATUS, VoiceAnswerLogic.classify("help kab aayegi"))
        assertEquals(VoiceAnswer.STATUS, VoiceAnswerLogic.classify("मदद कब आएगी"))
        assertEquals(VoiceAnswer.STATUS, VoiceAnswerLogic.classify("kya ho raha hai"))
    }

    @Test fun voice_wakeAction_helpPhraseTakesOverImmediately() {
        assertEquals(WakeAction.IMMEDIATE_TAKEOVER, VoiceAnswerLogic.wakeAction("SafeNet madad"))
        assertEquals(WakeAction.IMMEDIATE_TAKEOVER, VoiceAnswerLogic.wakeAction("सेफनेट मदद"))
        assertEquals(WakeAction.GUARDIAN_CALL_CHECK, VoiceAnswerLogic.wakeAction("SafeNet iris"))
    }

    // ---------------------------------------------------- fall takeover
    @Test fun fallTakeover_safeCancels_helpFires_expiryTakesOver() {
        val deadline = 100_000L
        assertEquals(FallCountdownDecision.WAIT,
            FallTakeoverLogic.decide(50_000, deadline, safeResponse = false, helpRequested = false))
        assertEquals(FallCountdownDecision.CANCELLED_SAFE,
            FallTakeoverLogic.decide(50_000, deadline, safeResponse = true, helpRequested = false))
        assertEquals(FallCountdownDecision.HELP_NOW,
            FallTakeoverLogic.decide(50_000, deadline, safeResponse = false, helpRequested = true))
        // Expiry with no safe response: Iris takes over, never "do nothing".
        assertEquals(FallCountdownDecision.TAKEOVER,
            FallTakeoverLogic.decide(deadline, deadline, safeResponse = false, helpRequested = false))
        // A safe answer wins even if both somehow arrive.
        assertEquals(FallCountdownDecision.CANCELLED_SAFE,
            FallTakeoverLogic.decide(deadline, deadline, safeResponse = true, helpRequested = true))
        // No countdown running: wait.
        assertEquals(FallCountdownDecision.WAIT,
            FallTakeoverLogic.decide(50_000, 0, safeResponse = false, helpRequested = false))
    }

    @Test fun fallTakeover_voiceAnswerMappingAndLevels() {
        val deadline = 100_000L
        assertEquals(FallCountdownDecision.CANCELLED_SAFE,
            FallTakeoverLogic.decideForVoiceAnswer(50_000, deadline, VoiceAnswer.SAFE))
        assertEquals(FallCountdownDecision.CANCELLED_SAFE,
            FallTakeoverLogic.decideForVoiceAnswer(50_000, deadline, VoiceAnswer.STAND_DOWN))
        assertEquals(FallCountdownDecision.HELP_NOW,
            FallTakeoverLogic.decideForVoiceAnswer(50_000, deadline, VoiceAnswer.HELP))
        // Status/unknown does not stop the clock.
        assertEquals(FallCountdownDecision.WAIT,
            FallTakeoverLogic.decideForVoiceAnswer(50_000, deadline, VoiceAnswer.STATUS))
        assertEquals(FallCountdownDecision.TAKEOVER,
            FallTakeoverLogic.decideForVoiceAnswer(deadline, deadline, VoiceAnswer.UNKNOWN))
        assertEquals(IncidentLevel.L3,
            FallTakeoverLogic.levelForDecision(FallCountdownDecision.TAKEOVER))
        assertEquals(IncidentLevel.L3,
            FallTakeoverLogic.levelForDecision(FallCountdownDecision.HELP_NOW))
        assertNull(FallTakeoverLogic.levelForDecision(FallCountdownDecision.CANCELLED_SAFE))
        assertEquals(30L, FallTakeoverLogic.remainingSeconds(70_000, deadline))
    }

    @Test fun fallTakeover_missedCountdown_recentFires_staleDropped() {
        val deadline = 100_000L
        assertEquals(FallCountdownDecision.TAKEOVER,
            FallTakeoverLogic.missedCountdownAction(deadline + 60_000, deadline))
        assertEquals(FallCountdownDecision.CANCELLED_SAFE,
            FallTakeoverLogic.missedCountdownAction(deadline + 3_600_000, deadline))
        assertEquals(FallCountdownDecision.WAIT,
            FallTakeoverLogic.missedCountdownAction(50_000, deadline))
    }

    // ------------------------------------------- dispatch sequence / ack
    private fun guardians() = listOf(
        GuardianContact("g3", "Sister", "+919333333333", priority = 3),
        GuardianContact("g1", "Mother", "+919111111111", priority = 1),
        GuardianContact("g2", "Friend", "+919222222222", priority = 2),
        // Same number as Mother, lower priority: de-duplicated.
        GuardianContact("g4", "Mother (old)", "+91 91111 11111", priority = 4)
    )

    @Test fun dispatchSequence_allGuardiansInPriorityOrder() {
        val sequence = GuardianContactLogic.buildSequence(guardians())
        assertEquals(listOf("g1", "g2", "g3"), sequence.map { it.guardianId })
    }

    @Test fun dispatchSequence_acknowledgementStopsContacting() {
        val sequence = GuardianContactLogic.buildSequence(guardians())
        // No ack yet: next is the highest-priority uncontacted guardian.
        assertEquals("g1",
            GuardianContactLogic.nextGuardian(sequence, emptySet(), acknowledged = false)?.guardianId)
        assertEquals(listOf("g2", "g3"),
            GuardianContactLogic.remainingSequence(sequence, setOf("g1"), acknowledged = false)
                .map { it.guardianId })
        // Acknowledged: stop, even though g2/g3 were never contacted.
        assertTrue(GuardianContactLogic.remainingSequence(
            sequence, setOf("g1"), acknowledged = true).isEmpty())
        assertNull(GuardianContactLogic.nextGuardian(
            sequence, setOf("g1"), acknowledged = true))
        assertFalse(GuardianContactLogic.shouldContinueContacting(
            guardianCount = 3, acknowledged = true, cycle = 1, maxCycles = 3))
    }

    @Test fun dispatchSequence_cyclesUntilAckOrMaxCycles() {
        assertTrue(GuardianContactLogic.shouldContinueContacting(3, false, cycle = 1, maxCycles = 3))
        assertTrue(GuardianContactLogic.shouldContinueContacting(3, false, cycle = 3, maxCycles = 3))
        assertFalse(GuardianContactLogic.shouldContinueContacting(3, false, cycle = 4, maxCycles = 3))
        assertFalse(GuardianContactLogic.shouldContinueContacting(0, false, cycle = 1, maxCycles = 3))
    }

    @Test fun dispatchSequence_smsGateAndHonestWording() {
        assertEquals(SmsMode.DIRECT, GuardianContactLogic.smsMode(true, true))
        assertEquals(SmsMode.QUEUE_INTENT, GuardianContactLogic.smsMode(true, false))
        assertEquals(SmsMode.QUEUE_INTENT, GuardianContactLogic.smsMode(false, true))
        val msg = GuardianContactLogic.smsMessage(
            "Vaishnav", "fall", null, null, null, "abcdef123456")
        assertTrue(msg.contains("Location not available"))
        val dispatch = GuardianContactLogic.dispatchRequestedMessage(
            1, "Mother", SmsMode.QUEUE_INTENT, cycle = 1)
        assertTrue(dispatch.contains("provider_pending"))
        assertTrue(dispatch.contains("one-tap"))
    }
}
