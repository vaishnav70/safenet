package com.vaishnav.safenet

import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.IncidentLogic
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
}
