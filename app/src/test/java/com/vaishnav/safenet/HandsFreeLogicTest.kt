package com.vaishnav.safenet

import com.vaishnav.safenet.domain.SetupChecklistLogic
import com.vaishnav.safenet.domain.SetupItem
import com.vaishnav.safenet.domain.SetupState
import com.vaishnav.safenet.domain.TripleTapDetector
import com.vaishnav.safenet.domain.TripleTapLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandsFreeLogicTest {

    // --------------------------------------------------------- triple tap
    @Test fun tripleTap_threeTapsInsideWindow_firesOnce() {
        val d = TripleTapDetector()
        assertFalse(d.onTap(1_000))
        assertFalse(d.onTap(1_400))
        assertTrue(d.onTap(1_900)) // first-to-third = 900ms <= 1500ms window
        assertEquals(0, d.pendingTapCount)
    }

    @Test fun tripleTap_exactWindowEdge_fires() {
        val d = TripleTapDetector()
        assertFalse(d.onTap(0))
        assertFalse(d.onTap(700))
        assertTrue(d.onTap(TripleTapLogic.WINDOW_MS))
        assertTrue(TripleTapLogic.isTripleTap(listOf(0, 700, 1_500)))
        assertFalse(TripleTapLogic.isTripleTap(listOf(0, 700, 1_501)))
    }

    @Test fun tripleTap_slowTaps_neverFire() {
        val d = TripleTapDetector()
        // Ordinary tapping around the app: gaps wider than the window.
        assertFalse(d.onTap(0))
        assertFalse(d.onTap(2_000))
        assertFalse(d.onTap(4_000))
        assertFalse(d.onTap(6_000))
    }

    @Test fun tripleTap_windowSlides_oldTapDropsOut() {
        val d = TripleTapDetector()
        assertFalse(d.onTap(0))
        assertFalse(d.onTap(1_400))
        // 0 is now outside the window; this is only the 2nd counted tap.
        assertFalse(d.onTap(1_600))
        // 1400, 1600, 1800 are inside one window: fires.
        assertTrue(d.onTap(1_800))
    }

    @Test fun tripleTap_bounceAndDuplicates_ignored() {
        val d = TripleTapDetector()
        assertFalse(d.onTap(1_000))
        assertFalse(d.onTap(1_010)) // contact bounce (< MIN_GAP_MS)
        assertFalse(d.onTap(1_000)) // duplicate / out-of-order timestamp
        assertFalse(d.onTap(1_300))
        assertTrue(d.onTap(1_600))
    }

    @Test fun tripleTap_cooldown_fourthTapDoesNotRefire() {
        val d = TripleTapDetector()
        assertFalse(d.onTap(0))
        assertFalse(d.onTap(300))
        assertTrue(d.onTap(600))
        // Same burst continuing (or seen by a second path): no re-fire.
        assertFalse(d.onTap(900))
        assertFalse(d.onTap(1_200))
        assertFalse(d.onTap(1_500))
        // After cooldown a fresh triple tap works again.
        val t = 600 + TripleTapLogic.COOLDOWN_MS
        assertFalse(d.onTap(t))
        assertFalse(d.onTap(t + 300))
        assertTrue(d.onTap(t + 600))
    }

    @Test fun tripleTap_reset_clearsPending() {
        val d = TripleTapDetector()
        assertFalse(d.onTap(0))
        assertFalse(d.onTap(300))
        d.reset()
        assertEquals(0, d.pendingTapCount)
        assertFalse(d.onTap(600))
    }

    // ----------------------------------------------------- setup checklist
    private fun allDoneState() = SetupState(
        guardianCount = 2,
        locationPermission = true,
        microphonePermission = true,
        notificationPermission = true,
        guardianModeConsent = true,
        monitoringRunning = true,
        batteryUnrestricted = true,
        fullScreenAlertsAllowed = true,
        accessibilityServiceEnabled = true,
        defaultAssistant = true,
        smsPermission = true,
        smsFallbackConsent = true
    )

    @Test fun checklist_nothingDone_nextIsGuardians() {
        val status = SetupChecklistLogic.evaluate(SetupState())
        assertEquals(0, status.doneCount)
        assertEquals(SetupItem.entries.size, status.totalCount)
        assertFalse(status.allEssentialDone)
        assertEquals(SetupItem.GUARDIANS, status.nextItem?.item)
        assertTrue(status.items.all { it.actionHint.isNotBlank() })
    }

    @Test fun checklist_allDone() {
        val status = SetupChecklistLogic.evaluate(allDoneState())
        assertTrue(status.allDone)
        assertTrue(status.allEssentialDone)
        assertEquals(100, status.percentDone)
        assertNull(status.nextItem)
        assertTrue(status.items.all { it.actionHint.isEmpty() })
    }

    @Test fun checklist_essentialDone_optionalGapsDoNotBlock() {
        val status = SetupChecklistLogic.evaluate(
            allDoneState().copy(
                accessibilityServiceEnabled = false,
                defaultAssistant = false,
                smsPermission = false,
                smsFallbackConsent = false
            )
        )
        assertTrue(status.allEssentialDone)
        assertFalse(status.allDone)
        // Next step offered is the first optional gap, in checklist order.
        assertEquals(SetupItem.ACCESSIBILITY_TRIPLE_TAP, status.nextItem?.item)
    }

    @Test fun checklist_permissionsNeedAllThree() {
        val missingMic = SetupChecklistLogic.evaluate(
            allDoneState().copy(microphonePermission = false)
        )
        assertFalse(missingMic.items.first { it.item == SetupItem.PERMISSIONS }.done)
        assertFalse(missingMic.allEssentialDone)
        assertEquals(SetupItem.PERMISSIONS, missingMic.nextItem?.item)
    }

    @Test fun checklist_guardianModeConsentWithoutMonitoring_notDone() {
        val status = SetupChecklistLogic.evaluate(
            allDoneState().copy(monitoringRunning = false)
        )
        val item = status.items.first { it.item == SetupItem.GUARDIAN_MODE }
        assertFalse(item.done)
        assertTrue(item.actionHint.contains("start", ignoreCase = true))
        // Monitoring running without consent is also not done.
        val noConsent = SetupChecklistLogic.evaluate(
            allDoneState().copy(guardianModeConsent = false)
        )
        assertFalse(noConsent.items.first { it.item == SetupItem.GUARDIAN_MODE }.done)
    }

    @Test fun checklist_smsFallbackNeedsPermissionAndConsent() {
        val permissionOnly = SetupChecklistLogic.evaluate(
            allDoneState().copy(smsFallbackConsent = false)
        )
        assertFalse(permissionOnly.items.first { it.item == SetupItem.SMS_FALLBACK }.done)
        val consentOnly = SetupChecklistLogic.evaluate(
            allDoneState().copy(smsPermission = false)
        )
        assertFalse(consentOnly.items.first { it.item == SetupItem.SMS_FALLBACK }.done)
    }

    @Test fun checklist_countsAndOrder() {
        val status = SetupChecklistLogic.evaluate(
            SetupState(guardianCount = 1, batteryUnrestricted = true)
        )
        assertEquals(SetupItem.entries.toList(), status.items.map { it.item })
        assertEquals(2, status.doneCount)
        assertEquals(2, status.essentialDoneCount)
        assertEquals(5, status.essentialTotalCount)
        assertEquals(SetupItem.PERMISSIONS, status.nextItem?.item)
    }
}
