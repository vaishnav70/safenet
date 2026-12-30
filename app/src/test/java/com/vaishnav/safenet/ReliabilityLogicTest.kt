package com.vaishnav.safenet

import com.vaishnav.safenet.domain.EscalationSnapshot
import com.vaishnav.safenet.domain.ReliabilityLogic
import org.junit.Assert.*
import org.junit.Test

class ReliabilityLogicTest {
    @Test fun snapshotRoundTripsForProcessDeath() {
        val s = EscalationSnapshot(
            incidentId = "inc-1", nextGuardianIndex = 1,
            nextEscalationAtMs = 0L, lastGuardianId = "g1",
            lastAttemptAtMs = 123L, lastAttemptState = "call_placed",
            acknowledged = false, stoodDown = false, updatedAtMs = 456L)
        assertEquals(s, ReliabilityLogic.decodeSnapshot(
            ReliabilityLogic.encodeSnapshot(s)))
        assertNull(ReliabilityLogic.decodeSnapshot("garbage"))
        assertNull(ReliabilityLogic.decodeSnapshot(null))
        assertTrue(ReliabilityLogic.snapshotResumeLine(s, 3)
            .contains("guardian 2 of 3"))
        assertTrue(ReliabilityLogic.snapshotResumeLine(s, 3)
            .contains("manual default"))
    }

    @Test fun heartbeatHealthAndRearm() {
        val now = 1_000_000L
        assertEquals(ReliabilityLogic.ArmedHealth.OFF,
            ReliabilityLogic.armedHealth(false, 0L, now))
        assertEquals(ReliabilityLogic.ArmedHealth.HEALTHY,
            ReliabilityLogic.armedHealth(true, now - 10_000L, now))
        assertEquals(ReliabilityLogic.ArmedHealth.STALE,
            ReliabilityLogic.armedHealth(true, now - 120_000L, now))
        assertEquals(ReliabilityLogic.ArmedHealth.NEVER_SEEN,
            ReliabilityLogic.armedHealth(true, 0L, now))
        assertTrue(ReliabilityLogic.needsRearm(true, now - 120_000L, now))
        assertFalse(ReliabilityLogic.needsRearm(true, now - 5_000L, now))
        assertTrue(ReliabilityLogic.armedHealthLine(
            true, now - 120_000L, now - 600_000L, now)
            .contains("Tap to re-arm"))
        assertTrue(ReliabilityLogic.armedHealthLine(
            true, now - 5_000L, now - 600_000L, now)
            .contains("Monitoring healthy"))
    }

    @Test fun preparedSentAckCountsStaySeparate() {
        val states = listOf(
            "whatsapp_prepared", "whatsapp_opened", "sms_intent_queued",
            "sms_sent", "call_placed", "acknowledged", "no_ack_30s")
        val c = ReliabilityLogic.statusCounts(states)
        assertEquals(3, c.prepared)
        assertEquals(2, c.sentUnconfirmed)
        assertEquals(1, c.acknowledged)
        assertEquals(1, c.failedOrNoAck)
        val summary = ReliabilityLogic.statusSummary(states)
        assertTrue(summary.contains("Prepared/opened (not sent): 3"))
        assertTrue(summary.contains("delivery not confirmed): 2"))
        assertTrue(summary.contains("Acknowledged: 1"))
        assertTrue(ReliabilityLogic.statusSummary(emptyList())
            .contains("Nothing sent"))
    }
}
