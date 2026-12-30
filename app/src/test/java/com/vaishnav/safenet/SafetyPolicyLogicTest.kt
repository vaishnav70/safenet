package com.vaishnav.safenet

import com.vaishnav.safenet.domain.SafetyPolicyLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPolicyLogicTest {
    @Test fun publicNotificationIsNeutral() {
        assertEquals("SafeNet", SafetyPolicyLogic.PUBLIC_NOTIFICATION_TITLE)
        assertFalse(SafetyPolicyLogic.PUBLIC_NOTIFICATION_TEXT.contains("help", true))
        assertFalse(SafetyPolicyLogic.PUBLIC_NOTIFICATION_TEXT.contains("guardian", true))
        assertFalse(SafetyPolicyLogic.PUBLIC_NOTIFICATION_TEXT.contains("fall", true))
    }

    @Test fun staleLocationMarkedWithAge() {
        val now = 1_000_000_000L
        assertFalse(SafetyPolicyLogic.isStaleLocation(now - 60_000, now))
        assertTrue(SafetyPolicyLogic.isStaleLocation(now - 10 * 60_000, now))
        assertTrue(SafetyPolicyLogic.isStaleLocation(0L, now))
        assertEquals("just now", SafetyPolicyLogic.locationAgeLabel(now - 5_000, now))
        assertEquals("3 min ago", SafetyPolicyLogic.locationAgeLabel(now - 3 * 60_000, now))
        assertTrue(SafetyPolicyLogic.locationFreshnessLabel(now - 10 * 60_000, now)
            .contains("STALE"))
        assertTrue(SafetyPolicyLogic.locationFreshnessLabel(now - 10 * 60_000, now)
            .contains("10 min ago"))
    }

    @Test fun guardianNeedsConsent() {
        assertTrue(SafetyPolicyLogic.canAddGuardian("Maa", true, true))
        assertFalse(SafetyPolicyLogic.canAddGuardian("Maa", true, false))
        assertFalse(SafetyPolicyLogic.canAddGuardian("", true, true))
        assertFalse(SafetyPolicyLogic.canAddGuardian("Maa", false, true))
    }

    @Test fun reassuranceIsFactualNeverGuarantees() {
        val acked = SafetyPolicyLogic.reassuranceStatus(1, 3, true)
        assertTrue(acked.contains("acknowledged"))
        assertTrue(acked.contains("112"))
        val none = SafetyPolicyLogic.reassuranceStatus(0, 2, false)
        assertTrue(none.contains("none acknowledged"))
        assertTrue(none.contains("Nothing is confirmed delivered"))
        listOf(acked, none, SafetyPolicyLogic.reassuranceStatus(0, 0, false))
            .forEach {
                assertFalse(it.contains("coming", true))
                assertFalse(it.contains("guaranteed", true))
            }
    }

    @Test fun policyTextsPresent() {
        assertTrue(SafetyPolicyLogic.EMERGENCY_DISCLAIMER.contains("112"))
        assertTrue(SafetyPolicyLogic.EMERGENCY_DISCLAIMER.contains("cannot guarantee"))
        assertTrue(SafetyPolicyLogic.PRACTICE_BANNER.contains("nothing is sent"))
        assertTrue(SafetyPolicyLogic.VOICE_CONSENT_TEXT.contains("never"))
        assertTrue(SafetyPolicyLogic.MAP_ATTRIBUTION.contains("OpenStreetMap"))
        assertTrue(SafetyPolicyLogic.PRIVACY_SUMMARY.size >= 6)
    }
}
