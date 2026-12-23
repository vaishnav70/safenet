package com.vaishnav.safenet

import com.vaishnav.safenet.domain.DispatchChannel
import com.vaishnav.safenet.domain.DispatchLogic
import com.vaishnav.safenet.domain.DispatchState
import com.vaishnav.safenet.domain.FallDetector
import com.vaishnav.safenet.domain.FallEvent
import com.vaishnav.safenet.domain.MapFallbackLogic
import com.vaishnav.safenet.domain.MapHtml
import com.vaishnav.safenet.domain.MapPoint
import com.vaishnav.safenet.domain.MapZone
import com.vaishnav.safenet.domain.AppVersion
import com.vaishnav.safenet.domain.ThemeModeLogic
import com.vaishnav.safenet.domain.CallMode
import com.vaishnav.safenet.domain.TakeControlLogic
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
        assertTrue(tile.url.endsWith(".basemaps.cartocdn.com/light_all/15/${tile.x}/${tile.y}.png"))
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
        assertFalse(WakePhrase.matches("anything at all", ""))   // blank never fires
        assertFalse(WakePhrase.matches("hi there", "hi"))        // too short never fires
        assertFalse(WakePhrase.matches("safenet madam", "SafeNet madad")) // confusable
        assertFalse(WakePhrase.matches("safenet is great", "SafeNet madad"))
    }

    @Test fun wakePhrase_fuzzyHindiEnglishDevanagariVariants() {
        // Recogniser spelling/spacing variants of the same spoken phrase.
        assertTrue(WakePhrase.matches("safe net madad", "SafeNet madad"))
        assertTrue(WakePhrase.matches("safenet maddad", "SafeNet madad"))
        assertTrue(WakePhrase.matches("safenet madat", "SafeNet madad"))
        assertTrue(WakePhrase.matches("safenet bachaao", "SafeNet bachao"))
        assertTrue(WakePhrase.matches("safenet halp", "SafeNet help"))
        assertTrue(WakePhrase.matches("सेफनेट मदद", "सेफनेट मदद"))
        assertTrue(WakePhrase.matches("सेफनेट मदत", "सेफनेट मदद"))
        assertTrue(WakePhrase.matches("मुझे बचाओ", "बचाओ"))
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

    @Test fun dispatch_planForGuardians_sortsAllByPriority() {
        val plan = DispatchLogic.buildPlanForGuardians(
            listOf(
                com.vaishnav.safenet.domain.GuardianContact("g2", "Friend", "+919222222222", 2),
                com.vaishnav.safenet.domain.GuardianContact("g1", "Mother", "+919111111111", 1),
                com.vaishnav.safenet.domain.GuardianContact("g3", "Sister", "+919333333333", 3)
            )
        )
        // All guardians present, priority order, 4 channels each.
        assertEquals(
            listOf("g1", "g2", "g3"),
            plan.map { it.guardianId }.distinct()
        )
        assertEquals(12, plan.size)
    }

    @Test fun dispatch_acknowledgementStopsSequence() {
        val plan = DispatchLogic.buildPlan(
            listOf(
                Triple("g1", "Mother", "+919876543210"),
                Triple("g2", "Friend", "+919123456780")
            )
        )
        assertTrue(DispatchLogic.nextActionableIndex(plan) >= 0)
        val acked = DispatchLogic.applyAcknowledgement(plan, "g1")
        assertTrue(DispatchLogic.isAcknowledged(acked))
        // Nothing left to action: g2 is not contacted after g1 acknowledged.
        assertEquals(-1, DispatchLogic.nextActionableIndex(acked))
        assertTrue(DispatchLogic.isFinished(acked))
        assertTrue(acked.filter { it.guardianId == "g2" }
            .none { it.state == DispatchState.QUEUED })
        // Auto-call steps stay honestly provider-pending, never "done/calling".
        assertTrue(acked.filter { it.channel == DispatchChannel.IRIS_AUTO_CALL }
            .all { it.state == DispatchState.PROVIDER_PENDING })
    }

    // ---------------------------------------------------------------- map
    @Test fun mapHtml_containsMarkerTrailZonesAttributionAndEscapes() {
        val html = MapHtml.build(
            centreLat = 28.6139, centreLng = 77.2090, zoom = 15,
            trail = listOf(MapPoint(28.61, 77.20), MapPoint(28.6139, 77.2090)),
            zones = listOf(MapZone(28.62, 77.21, 200, "Home <script>"))
        )
        assertTrue(html.contains("basemaps.cartocdn.com/light_all"))
        assertTrue(html.contains("OpenStreetMap contributors"))
        assertTrue(html.contains("28.6139"))
        assertTrue(html.contains("polyline"))
        assertFalse(html.contains("Home <script>")) // zone name is escaped
        assertFalse(html.contains("googleapis"))    // no paid/keyed map service
    }

    @Test fun mapHtml_liveUpdateHookFollowsWithoutReload() {
        val html = MapHtml.build(centreLat = 28.6139, centreLng = 77.2090)
        // Live GPS is pushed into the running page; no HTML rebuild/reload.
        assertTrue(html.contains("__safenetUpdate"))
        assertTrue(html.contains("follow=true"))
        assertTrue(html.contains("follow=false")) // manual pan stops following
        assertTrue(html.contains("setTimeout(render,300)")) // zero-size retry
    }

    @Test fun mapHtml_safePointsAccuracyPinchAndNoCdn() {
        val html = MapHtml.build(
            centreLat = 28.6139, centreLng = 77.2090, zoom = 99, // clamped
            safePoints = listOf(
                MapPoint(28.62, 77.21, "Police <b>station</b> & help"),
                MapPoint(Double.NaN, 77.21, "broken"), // filtered out
                MapPoint(28.60, 77.20)                  // blank label defaults
            ),
            accuracyMeters = 35.0
        )
        assertTrue(html.contains("safePoints"))
        assertTrue(html.contains("Police &lt;b&gt;station&lt;/b&gt; &amp; help"))
        assertFalse(html.contains("Police <b>station</b>")) // escaped for innerHTML too
        assertFalse(html.contains("broken"))
        assertTrue(html.contains("Safe point"))
        assertTrue(html.contains("accuracyMeters=35.0"))
        assertTrue(html.contains("zoom=${TileLogic.MAX_MAP_ZOOM}"))
        assertTrue(html.contains("touchmove"))              // drag + pinch
        assertTrue(html.contains("SafeNetMapBridge"))       // tile/zoom events to Compose
        assertTrue(html.contains("width:100%;height:100%")) // overlay really covers map
        assertTrue(html.contains("Loading map tiles"))
        // Inline only: the OSM tile host is the single external origin.
        assertFalse(html.contains("<script src"))
        assertFalse(html.contains("<link"))
        // Tile host is built in JS from subdomains a-d (CARTO basemaps).
        assertTrue(html.contains("'abcd'"))
        assertFalse(html.contains("googleapis"))
    }

    @Test fun tileMath_projectionRoundTripAndVisibleTiles() {
        val (x, y) = TileLogic.projectToWorldPx(28.6139, 77.2090, 15)
        val (lat, lng) = TileLogic.worldPxToLatLng(x, y, 15)
        assertEquals(28.6139, lat, 1e-6)
        assertEquals(77.2090, lng, 1e-6)
        // Projected point falls inside its slippy tile.
        val tile = TileLogic.latLngToTile(28.6139, 77.2090, 15)
        assertEquals(tile.x, (x / 256).toInt())
        assertEquals(tile.y, (y / 256).toInt())

        val visible = TileLogic.visibleTiles(28.6139, 77.2090, 15, 800.0, 600.0)
        assertTrue(visible.isNotEmpty())
        assertTrue(visible.any { it.coord == tile }) // centre tile is drawn
        assertTrue(visible.all { it.coord.zoom == 15 })
        // Every tile corner is within one tile of the viewport edges.
        assertTrue(visible.all { it.leftPx > -256.0 && it.leftPx < 800.0 })
        assertTrue(visible.all { it.topPx > -256.0 && it.topPx < 600.0 })
        // Degenerate viewports / invalid centres draw nothing, never crash.
        assertTrue(TileLogic.visibleTiles(28.6, 77.2, 15, 0.0, 600.0).isEmpty())
        assertTrue(TileLogic.visibleTiles(Double.NaN, 77.2, 15, 800.0, 600.0).isEmpty())
        // Antimeridian: tiles wrap instead of running off the world.
        val wrapped = TileLogic.visibleTiles(0.0, 179.999, 12, 1024.0, 512.0)
        assertTrue(wrapped.all { it.coord.x in 0..4095 })
        assertTrue(wrapped.any { it.coord.x == 0 })
    }

    @Test fun mapFallback_decisionLogic() {
        // WebView death always falls back.
        assertTrue(MapFallbackLogic.shouldShowFallback(true, 5, 0, false))
        // One real tile means the map renders: never fall back.
        assertFalse(MapFallbackLogic.shouldShowFallback(false, 1, 99, true))
        // Still loading within the grace period: keep waiting.
        assertFalse(MapFallbackLogic.shouldShowFallback(false, 0, 2, false))
        // Repeated tile failures with none loaded: offline, fall back.
        assertTrue(MapFallbackLogic.shouldShowFallback(
            false, 0, MapFallbackLogic.TILE_FAILURES_BEFORE_FALLBACK, false))
        // Grace period over with no tile at all: fall back.
        assertTrue(MapFallbackLogic.shouldShowFallback(false, 0, 0, true))
    }

    @Test fun mapFallback_projectionCentresAndWraps() {
        val centre = MapFallbackLogic.projectToViewport(
            28.6139, 77.2090, 28.6139, 77.2090, 15, 800.0, 600.0)
        assertEquals(400.0, centre.first, 1e-6)
        assertEquals(300.0, centre.second, 1e-6)
        // A point east/north of centre lands right/up of centre.
        val ne = MapFallbackLogic.projectToViewport(
            28.62, 77.22, 28.6139, 77.2090, 15, 800.0, 600.0)
        assertTrue(ne.first > 400.0 && ne.second < 300.0)
        // Across the antimeridian is a short hop east, not a world away.
        val across = MapFallbackLogic.projectToViewport(
            0.0, -179.999, 0.0, 179.999, 12, 800.0, 600.0)
        assertTrue(across.first > 400.0 && across.first < 500.0)
        assertEquals(TileLogic.MIN_MAP_ZOOM, TileLogic.clampZoom(3))
        assertEquals(TileLogic.MAX_MAP_ZOOM, TileLogic.clampZoom(30))
        assertEquals(15, TileLogic.clampZoom(15))
    }

    // ------------------------------------------------------------- update
    @Test fun themeMode_normalizesAndResolves() {
        assertEquals("system", ThemeModeLogic.normalize(null))
        assertEquals("system", ThemeModeLogic.normalize("bogus"))
        assertEquals("light", ThemeModeLogic.normalize("LIGHT"))
        assertFalse(ThemeModeLogic.isDark("light", systemDark = true))
        assertTrue(ThemeModeLogic.isDark("dark", systemDark = false))
        assertTrue(ThemeModeLogic.isDark("system", systemDark = true))
        assertFalse(ThemeModeLogic.isDark(null, systemDark = false))
    }

    @Test fun update_currentVersionIs130Code6() {
        assertEquals(12, AppVersion.VERSION_CODE)
        assertEquals("1.7.0", AppVersion.VERSION_NAME)
    }

    @Test fun update_parsesVersionJsonAndCompares() {
        val newerCode = AppVersion.VERSION_CODE + 1
        val info = UpdateLogic.parseVersionJson(
            """{"versionCode": $newerCode, "versionName": "1.2.0", "apkUrl": "", "changelog": "Fall detection"}"""
        )
        assertEquals(newerCode, info?.versionCode)
        assertEquals("1.2.0", info?.versionName)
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

    @Test fun takeControl_callModeNeedsPermissionAndConsent() {
        assertEquals(CallMode.DIRECT_CALL, TakeControlLogic.callMode(true, true))
        assertEquals(CallMode.DIAL_FALLBACK, TakeControlLogic.callMode(true, false))
        assertEquals(CallMode.DIAL_FALLBACK, TakeControlLogic.callMode(false, true))
        assertEquals(CallMode.DIAL_FALLBACK, TakeControlLogic.callMode(false, false))
    }

    @Test fun takeControl_whatsAppUrlNormalizesIndianNumber() {
        val url = TakeControlLogic.whatsAppUrl("98765 43210", "I need help")
        assertTrue(url.startsWith("https://wa.me/919876543210?text="))
        assertTrue(url.contains("I%20need%20help"))
        assertTrue(
            TakeControlLogic.whatsAppUrl("+91 98765-43210", "x")
                .startsWith("https://wa.me/919876543210")
        )
    }
}
