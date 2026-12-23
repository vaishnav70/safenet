package com.vaishnav.safenet
import com.vaishnav.safenet.domain.DiscreetLogic
import org.junit.Assert.*
import org.junit.Test
class DiscreetLogicTest {
    @Test fun discreetDefaultSilent() {
        assertFalse(DiscreetLogic.shouldSpeakAloud(true, true))
        assertFalse(DiscreetLogic.shouldSpeakAloud(true, false))
        assertFalse(DiscreetLogic.shouldSpeakAloud(false, false))
        assertTrue(DiscreetLogic.shouldSpeakAloud(false, true))
    }
    @Test fun tilePackPathSafety() {
        assertTrue(DiscreetLogic.isSafeTilePackEntry("tiles/15/123/456.png"))
        assertFalse(DiscreetLogic.isSafeTilePackEntry("../tiles/15/1/2.png"))
        assertFalse(DiscreetLogic.isSafeTilePackEntry("tiles/15/1/2.exe"))
    }
    @Test fun mapsAndTutorial() {
        assertTrue(DiscreetLogic.googleMapsUrl(28.37, 77.28).contains("google.com/maps"))
        assertEquals(6, DiscreetLogic.tutorialPages.size)
        assertTrue(DiscreetLogic.REASSURANCE_TEXT.contains("main yahan hoon"))
    }
}
