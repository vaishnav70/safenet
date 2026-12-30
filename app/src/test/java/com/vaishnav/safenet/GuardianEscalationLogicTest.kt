package com.vaishnav.safenet

import com.vaishnav.safenet.domain.GuardianEscalationLogic
import com.vaishnav.safenet.domain.GuardianEscalationLogic.Action
import com.vaishnav.safenet.domain.GuardianEscalationLogic.Attempt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardianEscalationLogicTest {
    private val ids = listOf("g1", "g2", "g3")
    private val t0 = 1_000_000L

    @Test fun firstGuardianCalledImmediately() {
        val d = GuardianEscalationLogic.decide(ids, emptyList(), false, false, t0)
        assertEquals(Action.CALL_NEXT, d.action)
        assertEquals(0, d.guardianIndex)
    }

    @Test fun manualDefaultWaitsForTapNotAutoDial() {
        val attempts = listOf(Attempt("g1", t0, "call_placed"))
        val early = GuardianEscalationLogic.decide(ids, attempts, false, false, t0 + 29_000)
        assertEquals(Action.WAIT, early.action)
        assertEquals(1, early.guardianIndex)
        // Default OFF: 30s passing must NOT auto-dial guardian 2.
        val due = GuardianEscalationLogic.decide(ids, attempts, false, false, t0 + 30_000)
        assertEquals(Action.AWAIT_MANUAL, due.action)
        assertEquals(1, due.guardianIndex)
    }

    @Test fun autoChainOptInCallsGuardian2AfterThirtySeconds() {
        val attempts = listOf(Attempt("g1", t0, "call_placed"))
        val due = GuardianEscalationLogic.decide(
            ids, attempts, false, false, t0 + 30_000, autoChainEnabled = true)
        assertEquals(Action.CALL_NEXT, due.action)
        assertEquals(1, due.guardianIndex)
    }

    @Test fun chainReachesGuardian3ThenCompletes() {
        val attempts = listOf(
            Attempt("g1", t0, "no_ack_30s"),
            Attempt("g2", t0 + 30_000, "call_placed")
        )
        val d = GuardianEscalationLogic.decide(ids, attempts, false, false, t0 + 60_000, autoChainEnabled = true)
        assertEquals(Action.CALL_NEXT, d.action)
        assertEquals(2, d.guardianIndex)
        val all = attempts + Attempt("g3", t0 + 60_000, "dial_opened")
        assertEquals(Action.WAIT,
            GuardianEscalationLogic.decide(ids, all, false, false, t0 + 89_000).action)
        assertEquals(Action.CHAIN_COMPLETE,
            GuardianEscalationLogic.decide(ids, all, false, false, t0 + 90_000).action)
    }

    @Test fun manualNoAnswerSkipsWait() {
        val attempts = listOf(Attempt("g1", t0, "no_answer"))
        val d = GuardianEscalationLogic.decide(ids, attempts, false, false, t0 + 1_000)
        assertEquals(Action.CALL_NEXT, d.action)
        assertEquals(1, d.guardianIndex)
    }

    @Test fun ackAndStanddownStopChain() {
        val attempts = listOf(Attempt("g1", t0, "call_placed"))
        assertEquals(Action.STOPPED_ACK,
            GuardianEscalationLogic.decide(ids, attempts, true, false, t0 + 60_000).action)
        assertEquals(Action.STOPPED_STANDDOWN,
            GuardianEscalationLogic.decide(ids, attempts, false, true, t0 + 60_000).action)
        assertEquals(Action.NO_GUARDIANS,
            GuardianEscalationLogic.decide(emptyList(), emptyList(), false, false, t0).action)
    }

    @Test fun reassuranceOnlyAfterWholeChain() {
        val one = listOf(Attempt("g1", t0, "call_placed"))
        assertFalse(GuardianEscalationLogic.reassuranceDue(
            ids, one, false, false, false, t0 + 60_000))
        val all = listOf(
            Attempt("g1", t0, "no_ack_30s"),
            Attempt("g2", t0 + 30_000, "no_ack_30s"),
            Attempt("g3", t0 + 60_000, "call_placed")
        )
        assertFalse(GuardianEscalationLogic.reassuranceDue(
            ids, all, false, false, false, t0 + 89_000))
        assertTrue(GuardianEscalationLogic.reassuranceDue(
            ids, all, false, false, false, t0 + 90_000))
        assertFalse(GuardianEscalationLogic.reassuranceDue(
            ids, all, true, false, false, t0 + 90_000))
        assertFalse(GuardianEscalationLogic.reassuranceDue(
            ids, all, false, false, true, t0 + 90_000))
    }

    @Test fun whatsappPreparedChainOption() {
        assertEquals(listOf(0, 1, 2),
            GuardianEscalationLogic.whatsappPreparedIndices(3, true))
        assertEquals(listOf(0),
            GuardianEscalationLogic.whatsappPreparedIndices(3, false))
        assertEquals(emptyList<Int>(),
            GuardianEscalationLogic.whatsappPreparedIndices(0, true))
    }

    @Test fun statusLineIsFactual() {
        val names = listOf("Maa", "Papa", "Bhai")
        assertTrue(GuardianEscalationLogic.statusLine(
            names, emptyList(), false, false, t0).contains("guardian 1 of 3"))
        val mid = GuardianEscalationLogic.statusLine(
            names, listOf(Attempt("g1", t0, "call_placed")), false, false, t0 + 10_000)
        assertTrue(mid.contains("Tap Call next guardian (Papa)"))
        assertTrue(mid.contains("will not auto-dial"))
        val midAuto = GuardianEscalationLogic.statusLine(
            names, listOf(Attempt("g1", t0, "call_placed")), false, false,
            t0 + 10_000, autoChainEnabled = true)
        assertTrue(midAuto.contains("Next: guardian 2 (Papa) in 20s"))
        assertTrue(GuardianEscalationLogic.AUTO_CHAIN_WARNING
            .contains("OFF by default"))
        val done = GuardianEscalationLogic.statusLine(names, listOf(
            Attempt("g1", t0, "no_ack_30s"),
            Attempt("g2", t0 + 30_000, "no_ack_30s"),
            Attempt("g3", t0 + 60_000, "call_placed")), false, false, t0 + 90_000)
        assertTrue(done.contains("chain complete"))
        assertTrue(done.contains("112"))
        assertTrue(GuardianEscalationLogic.timelineNoAck(0, "Maa", 1, "Papa")
            .contains("did not acknowledge in 30s"))
    }
}
