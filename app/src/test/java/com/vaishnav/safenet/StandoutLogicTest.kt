package com.vaishnav.safenet

import com.vaishnav.safenet.domain.DispatchChannel
import com.vaishnav.safenet.domain.DispatchLogic
import com.vaishnav.safenet.domain.DispatchState
import com.vaishnav.safenet.domain.FallDetector
import com.vaishnav.safenet.domain.FallEvent
import com.vaishnav.safenet.domain.MapHtml
import com.vaishnav.safenet.domain.MapPoint
import com.vaishnav.safenet.domain.MapZone
import com.vaishnav.safenet.domain.AppVersion
import com.vaishnav.safenet.domain.TileLogic
import com.vaishnav.safenet.domain.UpdateLogic
import com.vaishnav.safenet.domain.WakePhrase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandoutLogicTest {

    // ------------------------------------------------------------ tiles
    @Test fun tileMath_knownCoordinate() {
        // New Delhi at zoom 15 (slippy-map standard formula)
        val tile = TileLogic.latLngToTile(28.6139, 77.2090, 15)
        assertEquals(15, tile.zoom)
        assertEquals(23411, tile.x)
        assertEquals(13663, tile.y)
        assertEquals("https://tile.openstreetmap.org/15/${tile.x}/${tile.y}.png", tile.url)
    }

    @Test fun tileMath_clampsPolesAndDateLine() {
        val north = TileLogic.latLngToTile(89.0, 190.0, 14)
        assertEquals(0, north.y)
        assertTrue(north.x in 0..16383)
        val south = TileLogic.latLngToTile(-89.0, -190.0, 14)
        assertEquals(16383, south.y)
        assertEquals(0, south.x)
    }

    @Test fun tilesForArea_cappedAndContainsCentre() {
        val tiles = TileLogic.tilesForArea(28.6139, 77.2090)
        assertTrue(tiles.size <= TileLogic.MAX_TILES_PER_DOWNLOAD)
        assertEquals(tiles.size, tiles.toSet().size) // de-duplicated
        assertTrue(tiles.contains(TileLogic.latLngToTile(28.6139, 77.2090, 16)))
        assertEquals(setOf(14, 15, 16), tiles.map { it.zoom }.toSet())
        assertTrue(TileLogic.estimatedBytes(tiles.size) < TileLogic.MAX_CACHE_BYTES)
    }

    @Test fun parseTilePath_validAndInvalid() {
        assertEquals(16, TileLogic.parseTilePath("/16/46873/28635.png")?.zoom)
        assertNull(TileLogic.parseTilePath("/16/999999/1.png")) // x out of range
        assertNull(TileLogic.parseTilePath("/etc/passwd"))
        assertNull(TileLogic.parseTilePath("/16/1/2.jpg"))
    }

    // -------------------------------------------------------------- fall
    private fun feed(detector: FallDetector, g: Double, fromMs: Long, toMs: Long): FallEvent {
        var t = fromMs
        var result = FallEvent.NONE
        while (t <= toMs) {
            // put the whole magnitude on z, like a phone lying flat
            val r = detector.onSample(0f, 0f, (g * 9.80665).toFloat(), t)
            if (r == FallEvent.FALL_SUSPECTED) result = r
            t += 100
        }
        return result
    }

    @Test fun fall_freeFallImpactStillness_fires() {
        val d = FallDetector()
        assertEquals(FallEvent.NONE, feed(d, 1.0, 0, 1_000))          // standing
        assertEquals(FallEvent.NONE, feed(d, 0.1, 1_100, 1_400))      // free-fall
        assertEquals(FallEvent.NONE, feed(d, 3.5, 1_500, 1_500))      // impact
        assertEquals(FallEvent.FALL_SUSPECTED, feed(d, 1.0, 1_600, 5_000)) // still
    }

    @Test fun fall_impactAlone_doesNotFire() {
        val d = FallDetector()
        feed(d, 1.0, 0, 1_000)
        feed(d, 4.0, 1_100, 1_100) // knocked / dropped on table, no free-fall
        assertEquals(FallEvent.NONE, feed(d, 1.0, 1_200, 6_000))
    }

    @Test fun fall_movementAfterImpact_doesNotFire() {
        val d = FallDetector()
        feed(d, 0.1, 0, 300)
        feed(d, 3.5, 400, 400)
        // picked up and walking: magnitude keeps leaving the still band
        var t = 500L
        var result = FallEvent.NONE
        while (t <= 6_000) {
            val g = if ((t / 300) % 2 == 0L) 1.6 else 0.6
            if (d.onSample(0f, 0f, (g * 9.80665).toFloat(), t) == FallEvent.FALL_SUSPECTED) {
                result = FallEvent.FALL_SUSPECTED
            }
            t += 100
        }
        assertEquals(FallEvent.NONE, result)
    }

    @Test fun fall_walking_neverFires() {
        val d = FallDetector()
        var t = 0L
        while (t <= 20_000) {
            val g = 1.0 + 0.4 * kotlin.math.sin(t / 250.0)
            assertEquals(FallEvent.NONE, d.onSample(0f, 0f, (g * 9.80665).toFloat(), t))
            t += 50
        }
    }

    // -------------------------------------------------------- wake phrase
    @Test fun wakePhrase_matchesConfiguredPhraseOnly() {
        assertTrue(WakePhrase.matches("please SafeNet madad now", "SafeNet madad"))
        assertTrue(WakePhrase.matches("safenet   madad!", "SafeNet madad"))
        assertFalse(WakePhrase.matches("madad", "SafeNet madad"))
        assertFalse(WakePhrase.matches("safe net madad", "SafeNet madad"))
        assertFalse(WakePhrase.matches("anything at all", ""))   // blank never fires
        assertFalse(WakePhrase.matches("hi there", "hi"))        // too short never fires
    }

    // ----------------------------------------------------------- dispatch
    @Test fun dispatch_planIsPriorityOrderWithHonestProviderState() {
        val plan = DispatchLogic.buildPlan(
            listOf(
                Triple("g1", "Mother", "+919876543210"),
                Triple("g2", "Friend", "+919123456780")
            )
        )
        assertEquals(8, plan.size)
        assertEquals(listOf(1, 1, 1, 1, 2, 2, 2, 2), plan.map { it.priority })
        assertEquals(
            listOf(
                DispatchChannel.IRIS_AUTO_CALL, DispatchChannel.DIAL,
                DispatchChannel.WHATSAPP, DispatchChannel.SMS
            ),
            plan.take(4).map { it.channel }
        )
        // Auto-call is never faked as connected/calling.
        assertTrue(plan.filter { it.channel == DispatchChannel.IRIS_AUTO_CALL }
            .all { it.state == DispatchState.PROVIDER_PENDING })
        assertTrue(plan.filter { it.channel != DispatchChannel.IRIS_AUTO_CALL }
            .all { it.state == DispatchState.QUEUED })
    }

    @Test fun dispatch_escalationStates() {
        assertEquals(
            DispatchState.FALLBACK_DIAL,
            DispatchLogic.nextState(DispatchState.PROVIDER_PENDING, answered = false, exhaustedChannels = false)
        )
        assertEquals(
            DispatchState.NO_ANSWER,
            DispatchLogic.nextState(DispatchState.QUEUED, answered = false, exhaustedChannels = false)
        )
        assertEquals(
            DispatchState.NEXT,
            DispatchLogic.nextState(DispatchState.NO_ANSWER, answered = false, exhaustedChannels = true)
        )
        assertEquals(
            DispatchState.ACKNOWLEDGED,
            DispatchLogic.nextState(DispatchState.QUEUED, answered = true, exhaustedChannels = false)
        )
        assertFalse(DispatchLogic.isFinished(DispatchLogic.buildPlan(
            listOf(Triple("g1", "Mother", "+919876543210")))))
    }

    @Test fun dispatch_noGuardians_emptyPlan() {
        assertTrue(DispatchLogic.buildPlan(emptyList()).isEmpty())
        assertEquals(-1, DispatchLogic.nextActionableIndex(emptyList()))
    }

    // ---------------------------------------------------------------- map
    @Test fun mapHtml_containsMarkerTrailZonesAttributionAndEscapes() {
        val html = MapHtml.build(
            centreLat = 28.6139, centreLng = 77.2090, zoom = 15,
            trail = listOf(MapPoint(28.61, 77.20), MapPoint(28.6139, 77.2090)),
            zones = listOf(MapZone(28.62, 77.21, 200, "Home <script>"))
        )
        assertTrue(html.contains("tile.openstreetmap.org"))
        assertTrue(html.contains("OpenStreetMap contributors"))
        assertTrue(html.contains("28.6139"))
        assertTrue(html.contains("polyline"))
        assertFalse(html.contains("Home <script>")) // zone name is escaped
        assertFalse(html.contains("googleapis"))    // no paid/keyed map service
    }

    // ------------------------------------------------------------- update
    @Test fun update_parsesVersionJsonAndCompares() {
        val info = UpdateLogic.parseVersionJson(
            """{"versionCode": 2, "versionName": "1.1.0", "apkUrl": "", "changelog": "Fall detection"}"""
        )
        assertEquals(2, info?.versionCode)
        assertEquals("1.1.0", info?.versionName)
        assertTrue(info!!.isNewerThanCurrent)
        // Empty apkUrl falls back to the GitHub releases page.
        assertEquals(AppVersion.RELEASES_URL, info.downloadUrl)

        val same = UpdateLogic.parseVersionJson(
            """{"versionCode": ${AppVersion.VERSION_CODE}, "versionName": "1.0.0", "apkUrl": "https://example.com/safenet.apk", "changelog": ""}"""
        )
        assertFalse(same!!.isNewerThanCurrent)
        assertEquals("https://example.com/safenet.apk", same.downloadUrl)
        assertNull(UpdateLogic.parseVersionJson("not json"))
        assertNull(UpdateLogic.parseVersionJson("{}"))
    }
}
