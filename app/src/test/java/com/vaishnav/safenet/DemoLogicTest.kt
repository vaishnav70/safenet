package com.vaishnav.safenet

import com.vaishnav.safenet.data.DispatchRecord
import com.vaishnav.safenet.data.Incident
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.domain.AckTimelineLogic
import com.vaishnav.safenet.domain.EvidenceExportLogic
import com.vaishnav.safenet.domain.SafetyScoreInput
import com.vaishnav.safenet.domain.SafetyScoreLogic
import com.vaishnav.safenet.domain.ThemeModeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoLogicTest {
    private fun input(
        guardians: Int = 3, loc: Boolean = true, mic: Boolean = true,
        notif: Boolean = true, mode: Boolean = true, age: Long? = 1,
        tiles: Int = 50, save: Boolean = true
    ) = SafetyScoreInput(guardians, loc, mic, notif, mode, age, tiles, save)

    @Test fun fullSetupScores100() {
        val s = SafetyScoreLogic.compute(input())
        assertEquals(100, s.score)
        assertEquals("Demo ready", s.label)
    }

    @Test fun emptySetupScoresLowWithGuardianNextStep() {
        val s = SafetyScoreLogic.compute(
            input(guardians = 0, loc = false, mic = false, notif = false,
                mode = false, age = null, tiles = 0, save = false)
        )
        assertEquals(0, s.score)
        assertTrue(s.nextStep.contains("guardian", ignoreCase = true))
    }

    @Test fun staleLocationScoresLessThanFresh() {
        val fresh = SafetyScoreLogic.compute(input(age = 1)).score
        val stale = SafetyScoreLogic.compute(input(age = 90)).score
        assertTrue(fresh > stale)
    }

    @Test fun scoreNeverExceedsBounds() {
        val s = SafetyScoreLogic.compute(input(guardians = 99, tiles = 9999))
        assertTrue(s.score in 0..100)
    }

    @Test fun themeLogicLightDarkSystem() {
        assertEquals(false, ThemeModeLogic.isDark("light", systemDark = true))
        assertEquals(true, ThemeModeLogic.isDark("dark", systemDark = false))
        assertEquals(true, ThemeModeLogic.isDark("system", systemDark = true))
        assertEquals(false, ThemeModeLogic.isDark("garbage", systemDark = false))
        assertEquals("system", ThemeModeLogic.normalize(null))
    }

    private fun record(name: String, state: String, priority: Int = 1) =
        DispatchRecord(
            id = "$name-$state", incidentId = "i1", guardianId = name,
            guardianName = name, guardianPhone = "9999999999",
            priority = priority, channel = "sms", state = state,
            atMs = 1_000L, updatedAtMs = 2_000L
        )

    @Test fun ackSummaryStates() {
        assertEquals("No dispatch steps yet", AckTimelineLogic.summary(emptyList()))
        assertTrue(
            AckTimelineLogic.summary(listOf(record("Maa", "acknowledged")))
                .contains("Acknowledged by Maa")
        )
        assertTrue(
            AckTimelineLogic.summary(listOf(record("Maa", "queued")))
                .contains("Waiting")
        )
    }

    @Test fun evidenceSummaryIncludesIncidentLocationDispatch() {
        val text = EvidenceExportLogic.summary(
            incident = Incident("i1", 3, "active", "fall", 1_700_000_000_000L),
            fix = LocationFix(28.4089, 77.3178, 12f, 1_700_000_060_000L),
            records = listOf(record("Maa", "acknowledged")),
            userName = "Vaishnav"
        )
        assertTrue(text.contains("level 3"))
        assertTrue(text.contains("google.com/maps"))
        assertTrue(text.contains("Acknowledged by Maa"))
        assertTrue(text.contains("provider-pending"))
        assertTrue(text.contains("112"))
    }

    @Test fun evidenceSummaryWithoutIncidentIsHonest() {
        val text = EvidenceExportLogic.summary(null, null, emptyList(), "")
        assertTrue(text.contains("No incident recorded"))
        assertTrue(text.contains("not available"))
    }
}
