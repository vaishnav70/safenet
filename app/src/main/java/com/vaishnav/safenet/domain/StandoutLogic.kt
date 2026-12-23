package com.vaishnav.safenet.domain

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure (Android-free) logic for SafeNet's standout features so it can be
 * unit-tested on the JVM: offline OSM tiles, fall detection, wake-phrase
 * matching, Iris dispatch escalation, and the inline map HTML.
 */

// ------------------------------------------------------------------ tiles
data class TileCoord(val zoom: Int, val x: Int, val y: Int) {
    val url: String get() = "https://${"abcd"[(x + y) % 4]}.basemaps.cartocdn.com/light_all/$zoom/$x/$y.png"
    val relativePath: String get() = "$zoom/$x/$y.png"
}

object TileLogic {
    /** Hard caps: a small user-initiated area only (OSM tile usage policy). */
    const val MAX_TILES_PER_DOWNLOAD = 120
    const val MAX_CACHE_BYTES = 25L * 1024 * 1024
    const val ESTIMATED_TILE_BYTES = 18_000L
    val DOWNLOAD_ZOOMS = listOf(14, 15, 16)

    fun latLngToTile(lat: Double, lng: Double, zoom: Int): TileCoord {
        val z = zoom.coerceIn(0, 19)
        val n = 2.0.pow(z)
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val clampedLng = lng.coerceIn(-180.0, 179.999999)
        val x = floor((clampedLng + 180.0) / 360.0 * n).toInt().coerceIn(0, n.toInt() - 1)
        val latRad = clampedLat * PI / 180.0
        val y = floor((1.0 - asinh(tan(latRad)) / PI) / 2.0 * n).toInt()
            .coerceIn(0, n.toInt() - 1)
        return TileCoord(z, x, y)
    }

    /**
     * Tiles around [lat]/[lng] for each zoom, centre-first, de-duplicated and
     * capped at [MAX_TILES_PER_DOWNLOAD]. Radius shrinks at higher zooms so
     * the whole set stays a neighbourhood, not a city scrape.
     */
    fun tilesForArea(lat: Double, lng: Double, zooms: List<Int> = DOWNLOAD_ZOOMS): List<TileCoord> {
        val out = LinkedHashSet<TileCoord>()
        for (zoom in zooms) {
            val radius = when {
                zoom <= 14 -> 2   // 5x5
                zoom == 15 -> 2   // 5x5
                else -> 3         // 7x7 at street level
            }
            val centre = latLngToTile(lat, lng, zoom)
            val maxIndex = 2.0.pow(zoom).toInt() - 1
            // centre first, then rings, so a cap cut keeps the useful tiles
            val offsets = (-radius..radius).flatMap { dy ->
                (-radius..radius).map { dx -> dx to dy }
            }.sortedBy { (dx, dy) -> dx * dx + dy * dy }
            for ((dx, dy) in offsets) {
                val x = centre.x + dx
                val y = centre.y + dy
                if (x in 0..maxIndex && y in 0..maxIndex) out += TileCoord(zoom, x, y)
                if (out.size >= MAX_TILES_PER_DOWNLOAD) return out.toList()
            }
        }
        return out.toList()
    }

    fun estimatedBytes(tileCount: Int): Long = tileCount * ESTIMATED_TILE_BYTES

    /** Parse a tile URL path like /16/46873/28635.png, else null. */
    fun parseTilePath(path: String): TileCoord? {
        val m = Regex("""^/(\d{1,2})/(\d+)/(\d+)\.png$""").matchEntire(path) ?: return null
        val (z, x, y) = m.destructured
        val zoom = z.toInt()
        if (zoom !in 0..19) return null
        val maxIndex = 2.0.pow(zoom).toInt() - 1
        val xi = x.toInt(); val yi = y.toInt()
        if (xi !in 0..maxIndex || yi !in 0..maxIndex) return null
        return TileCoord(zoom, xi, yi)
    }

    /** Ground metres per screen pixel at [zoom] (for zone circles). */
    fun metersPerPixel(lat: Double, zoom: Int): Double =
        156543.03392 * cos(lat * PI / 180.0) / 2.0.pow(zoom)

    /** Zoom range the in-app map UI offers (street level to neighbourhood). */
    const val MIN_MAP_ZOOM = 11
    const val MAX_MAP_ZOOM = 18
    const val DEFAULT_MAP_ZOOM = 15

    fun clampZoom(zoom: Int): Int = zoom.coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)

    fun isValidLatLng(lat: Double, lng: Double): Boolean =
        lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0

    /**
     * Web-Mercator world pixel coordinates at [zoom] (world is
     * 256 * 2^zoom px square). Same projection the inline JS uses, so the
     * native canvas fallback lines up with the tile map.
     */
    fun projectToWorldPx(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
        val n = 256.0 * 2.0.pow(zoom.coerceIn(0, 19))
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val clampedLng = lng.coerceIn(-180.0, 180.0)
        val x = (clampedLng + 180.0) / 360.0 * n
        val latRad = clampedLat * PI / 180.0
        val y = (1.0 - asinh(tan(latRad)) / PI) / 2.0 * n
        return x to y
    }

    /** Inverse of [projectToWorldPx]. */
    fun worldPxToLatLng(x: Double, y: Double, zoom: Int): Pair<Double, Double> {
        val n = 256.0 * 2.0.pow(zoom.coerceIn(0, 19))
        val lng = x / n * 360.0 - 180.0
        val lat = Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(PI * (1.0 - 2.0 * y / n))))
        return lat to lng
    }

    /** One tile to draw, with its top-left corner in viewport pixels. */
    data class VisibleTile(val coord: TileCoord, val leftPx: Double, val topPx: Double)

    /**
     * Tiles covering a [widthPx] x [heightPx] viewport centred on
     * [centreLat]/[centreLng]. X wraps at the antimeridian, Y is clamped
     * to the world (no tiles beyond the poles).
     */
    fun visibleTiles(
        centreLat: Double, centreLng: Double, zoom: Int, widthPx: Double, heightPx: Double
    ): List<VisibleTile> {
        if (widthPx <= 0 || heightPx <= 0 || !isValidLatLng(centreLat, centreLng)) return emptyList()
        val z = zoom.coerceIn(0, 19)
        val (cx, cy) = projectToWorldPx(centreLat, centreLng, z)
        val originX = cx - widthPx / 2.0
        val originY = cy - heightPx / 2.0
        val maxIndex = 2.0.pow(z).toInt() - 1
        val x0 = floor(originX / 256.0).toInt()
        val x1 = floor((originX + widthPx) / 256.0).toInt()
        val y0 = floor(originY / 256.0).toInt()
        val y1 = floor((originY + heightPx) / 256.0).toInt()
        val out = mutableListOf<VisibleTile>()
        for (ty in y0..y1) {
            if (ty !in 0..maxIndex) continue
            for (tx in x0..x1) {
                val wrapped = ((tx % (maxIndex + 1)) + (maxIndex + 1)) % (maxIndex + 1)
                out += VisibleTile(
                    TileCoord(z, wrapped, ty),
                    tx * 256.0 - originX,
                    ty * 256.0 - originY
                )
            }
        }
        return out
    }

    @Suppress("unused") // kept for parity with the JS projection below
    private fun mercatorY(lat: Double): Double {
        val r = lat.coerceIn(-85.05112878, 85.05112878) * PI / 180.0
        return ln(tan(PI / 4 + r / 2))
    }
}

// ------------------------------------------------------------- fall logic
enum class FallEvent { NONE, FALL_SUSPECTED }

/**
 * Accelerometer fall heuristic: free-fall (near 0 g) -> hard impact
 * (>~2.7 g) within 1.5 s -> stillness (~1 g, low variance) for ~2.5 s.
 * A hard impact alone (phone dropped on a table) does NOT fire, and normal
 * walking/running never produces the free-fall + impact + stillness chain.
 * This is a safety heuristic, not a medical fall detector.
 */
class FallDetector(
    private val freeFallMaxG: Double = 0.35,
    private val impactMinG: Double = 2.7,
    private val impactWindowMs: Long = 1_500,
    private val stillnessMs: Long = 2_500,
    private val cooldownMs: Long = 60_000
) {
    private var freeFallAtMs: Long = -1
    private var impactAtMs: Long = -1
    private var stillSinceMs: Long = -1
    private var lastFiredAtMs: Long = -1

    fun reset() {
        freeFallAtMs = -1; impactAtMs = -1; stillSinceMs = -1
    }

    /** Feed one accelerometer sample in m/s^2. */
    fun onSample(ax: Float, ay: Float, az: Float, atMs: Long): FallEvent {
        val g = sqrt((ax * ax + ay * ay + az * az).toDouble()) / 9.80665
        if (lastFiredAtMs >= 0 && atMs - lastFiredAtMs < cooldownMs) return FallEvent.NONE

        when {
            g < freeFallMaxG -> {
                if (impactAtMs < 0) freeFallAtMs = atMs
                stillSinceMs = -1
            }
            g >= impactMinG -> {
                if (freeFallAtMs >= 0 && atMs - freeFallAtMs <= impactWindowMs) {
                    impactAtMs = atMs
                    stillSinceMs = -1
                } else if (impactAtMs < 0) {
                    // impact with no preceding free-fall: likely a knock/drop
                    freeFallAtMs = -1
                }
            }
            impactAtMs >= 0 -> {
                // after impact: look for stillness near 1 g
                if (g in 0.8..1.25) {
                    if (stillSinceMs < 0) stillSinceMs = atMs
                    if (atMs - stillSinceMs >= stillnessMs && atMs - impactAtMs <= 8_000) {
                        lastFiredAtMs = atMs
                        reset()
                        return FallEvent.FALL_SUSPECTED
                    }
                } else {
                    stillSinceMs = -1 // moving again: probably fine / picked up
                    if (atMs - impactAtMs > 8_000) reset()
                }
            }
            else -> {
                if (freeFallAtMs >= 0 && atMs - freeFallAtMs > impactWindowMs) freeFallAtMs = -1
            }
        }
        return FallEvent.NONE
    }
}

// ------------------------------------------------------------ wake phrase
object WakePhrase {
    fun normalize(text: String): String = text.lowercase()
        .replace(Regex("[^a-z0-9\\u0900-\\u097F ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /**
     * True when the recognised speech contains the user's configured phrase
     * (all its words, in order). Matching is fuzzy (see [FuzzyText]):
     * recogniser variants such as "safe net maddad", "safenet madat" or
     * "safenet bachaoo" still match "SafeNet madad" / "SafeNet bachao",
     * because Hindi words romanised by an English recogniser are rarely
     * spelled the same way twice. A blank/short phrase never matches, so a
     * mis-set phrase cannot fire on ordinary speech.
     */
    fun matches(recognised: String, phrase: String): Boolean {
        val p = normalize(phrase)
        if (p.length < 4) return false
        return FuzzyText.phraseMatches(recognised, p)
    }
}

/**
 * Fuzzy token/phrase matching for speech-recogniser output, Hindi
 * (romanised + Devanagari) and English. Pure and unit-tested.
 *
 * Rules, deliberately conservative outside a help context:
 * - tokens of <= 3 chars match exactly only ("sos", "hai", "ठीक" parts);
 * - 4-5 char tokens allow edit distance 1 ("madad"~"madat", "help"~"halp");
 * - 6+ char tokens allow edit distance 2 ("bachao"~"bachaao");
 * - fuzzy matches must share the first character, so "unsafe" can never
 *   fuzzy-match "safe";
 * - known confusables ("madam", "helpful", "held") never fuzzy-match;
 * - a phrase also matches with spaces moved/removed ("safe net madad",
 *   "helpme"), which recognisers do constantly.
 */
object FuzzyText {
    private val neverFuzzy = setOf("madam", "helpful", "held", "hell", "helmet")
    private val joinSuffixes = listOf("me", "karo", "please", "plz", "now", "jaldi")

    fun tokens(text: String): List<String> =
        WakePhrase.normalize(text).split(' ').filter { it.isNotEmpty() }

    /** Levenshtein distance, with adjacent transposition costing 1 ("hepl"). */
    fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    dp[i][j] = minOf(dp[i][j], dp[i - 2][j - 2] + 1)
                }
            }
        }
        return dp[a.length][b.length]
    }

    fun tokenMatches(heard: String, wanted: String): Boolean {
        if (heard == wanted) return true
        if (heard in neverFuzzy || wanted in neverFuzzy) return false
        // "helpme" / "madadkaro": wanted token glued to a common suffix.
        if (wanted.length >= 4 && heard.startsWith(wanted) &&
            heard.removePrefix(wanted) in joinSuffixes
        ) return true
        val maxLen = maxOf(heard.length, wanted.length)
        if (heard.firstOrNull() != wanted.firstOrNull()) return false
        if (maxLen <= 3) {
            // Devanagari words are short in chars (मदद = 3) but recognisers
            // still vary them (मदत); Latin 3-letter tokens stay exact-only.
            return wanted.any { it in 'ऀ'..'ॿ' } && editDistance(heard, wanted) <= 1
        }
        val allowed = if (maxLen <= 5) 1 else 2
        return editDistance(heard, wanted) <= allowed
    }

    /** True when [phrase]'s tokens appear in [heard], in order, fuzzily. */
    fun phraseMatches(heard: String, phrase: String): Boolean {
        val heardTokens = tokens(heard)
        val phraseTokens = tokens(phrase)
        if (heardTokens.isEmpty() || phraseTokens.isEmpty()) return false
        // Spaces moved/removed by the recogniser: "safe net madad",
        // "safenetmadad", "helpme" for "help me". Multi-token phrases only:
        // a joined-contains check for single tokens would match "help"
        // inside "helpful" (tokenMatches' suffix rule handles "helpme").
        if (phraseTokens.size >= 2) {
            val heardJoined = heardTokens.joinToString("")
            val phraseJoined = phraseTokens.joinToString("")
            if (heardJoined == phraseJoined || phraseJoined in heardTokens ||
                (phraseJoined.length >= 8 && heardJoined.contains(phraseJoined))
            ) return true
        }
        if (phraseTokens.size > heardTokens.size) return false
        for (start in 0..heardTokens.size - phraseTokens.size) {
            if (phraseTokens.indices.all { tokenMatches(heardTokens[start + it], phraseTokens[it]) }) {
                return true
            }
        }
        return false
    }

    fun anyPhraseMatches(heard: String, phrases: List<String>): Boolean =
        phrases.any { phraseMatches(heard, it) }
}

// --------------------------------------------------------------- dispatch
enum class DispatchState(val label: String) {
    QUEUED("Queued for Iris auto-call"),
    PROVIDER_PENDING("Telephony provider pending — not connected"),
    FALLBACK_DIAL("Fallback: dial from this phone"),
    WHATSAPP("WhatsApp alert"),
    SMS("SMS alert"),
    NO_ANSWER("No answer"),
    NEXT("Moving to next guardian"),
    ACKNOWLEDGED("Acknowledged"),
    DONE("Done")
}

enum class DispatchChannel { IRIS_AUTO_CALL, DIAL, WHATSAPP, SMS }

data class DispatchStep(
    val guardianId: String,
    val guardianName: String,
    val guardianPhone: String,
    val priority: Int,
    val channel: DispatchChannel,
    val state: DispatchState
)

object DispatchLogic {
    /**
     * Escalation plan in guardian priority order. Iris auto-call is first but
     * honestly PROVIDER_PENDING until a telephony provider (e.g. Exotel /
     * MSG91 voice) is connected — it is never shown as "connected". The
     * working fallbacks today are dial / WhatsApp / SMS from this phone.
     */
    fun buildPlan(guardians: List<Triple<String, String, String>>): List<DispatchStep> {
        // Triple(id, name, phone); caller passes priority order, we keep it.
        val steps = mutableListOf<DispatchStep>()
        guardians.forEachIndexed { index, (id, name, phone) ->
            val priority = index + 1
            steps += DispatchStep(id, name, phone, priority,
                DispatchChannel.IRIS_AUTO_CALL, DispatchState.PROVIDER_PENDING)
            steps += DispatchStep(id, name, phone, priority,
                DispatchChannel.DIAL, DispatchState.QUEUED)
            steps += DispatchStep(id, name, phone, priority,
                DispatchChannel.WHATSAPP, DispatchState.QUEUED)
            steps += DispatchStep(id, name, phone, priority,
                DispatchChannel.SMS, DispatchState.QUEUED)
        }
        return steps
    }

    /** Next state after an outcome; no-answer escalates to the next guardian. */
    fun nextState(current: DispatchState, answered: Boolean, exhaustedChannels: Boolean): DispatchState =
        when {
            answered -> DispatchState.ACKNOWLEDGED
            current == DispatchState.PROVIDER_PENDING -> DispatchState.FALLBACK_DIAL
            exhaustedChannels -> DispatchState.NEXT
            else -> DispatchState.NO_ANSWER
        }

    /**
     * Plan for ALL guardians in priority order, whatever order the caller
     * stored them in (priority, then name; duplicate phone numbers removed
     * by [GuardianContactLogic.buildSequence]).
     */
    fun buildPlanForGuardians(guardians: List<GuardianContact>): List<DispatchStep> =
        buildPlan(
            GuardianContactLogic.buildSequence(guardians)
                .map { Triple(it.guardianId, it.name, it.phone) }
        )

    /**
     * A guardian acknowledged: contacting stops. That guardian's steps are
     * ACKNOWLEDGED, every other still-open step is DONE (not contacted
     * further), so [nextActionableIndex] is -1 and [isFinished] is true.
     */
    fun applyAcknowledgement(steps: List<DispatchStep>, guardianId: String): List<DispatchStep> =
        steps.map { step ->
            when {
                // Provider-pending auto-call stays honestly pending: an ack
                // on a fallback channel does not retro-place that call.
                step.state == DispatchState.PROVIDER_PENDING -> step
                step.guardianId == guardianId ->
                    step.copy(state = DispatchState.ACKNOWLEDGED)
                step.state == DispatchState.ACKNOWLEDGED -> step
                else -> step.copy(state = DispatchState.DONE)
            }
        }

    fun isAcknowledged(steps: List<DispatchStep>): Boolean =
        steps.any { it.state == DispatchState.ACKNOWLEDGED }

    /** Index of the first step that still needs action, or -1 when finished
     *  or already acknowledged (ack stops the whole sequence). */
    fun nextActionableIndex(steps: List<DispatchStep>): Int {
        if (isAcknowledged(steps)) return -1
        return steps.indexOfFirst {
            it.state == DispatchState.QUEUED || it.state == DispatchState.FALLBACK_DIAL ||
                it.state == DispatchState.NO_ANSWER
        }
    }

    fun isFinished(steps: List<DispatchStep>): Boolean =
        steps.isNotEmpty() && steps.all {
            it.state == DispatchState.ACKNOWLEDGED || it.state == DispatchState.DONE ||
                it.state == DispatchState.NEXT || it.state == DispatchState.PROVIDER_PENDING
        }
}

// -------------------------------------------------------------------- map
data class MapPoint(val lat: Double, val lng: Double, val label: String = "")
data class MapZone(val lat: Double, val lng: Double, val radiusMeters: Int, val name: String)

/**
 * When the tile WebView cannot show a map (render process died, main-frame
 * error, or simply no tile ever arrived — offline with nothing cached),
 * the UI swaps to the native canvas fallback instead of a blank beige box.
 * Pure logic so the decision is unit-tested.
 */
object MapFallbackLogic {
    /** Failed tiles with zero loaded before we stop waiting for the network. */
    const val TILE_FAILURES_BEFORE_FALLBACK = 4

    fun shouldShowFallback(
        webViewFailed: Boolean,
        tilesLoaded: Int,
        tilesFailed: Int,
        waitedLongEnough: Boolean
    ): Boolean = when {
        webViewFailed -> true
        tilesLoaded > 0 -> false // at least one real tile: map is rendering
        tilesFailed >= TILE_FAILURES_BEFORE_FALLBACK -> true
        waitedLongEnough -> true // grace period over, still no tile at all
        else -> false
    }

    /**
     * Viewport pixel position of [lat]/[lng] in a [widthPx] x [heightPx]
     * view centred on [centreLat]/[centreLng] at [zoom]. Handles the
     * antimeridian so a point just across +/-180 does not fly off-screen.
     * Used by the native canvas fallback; mirrors the JS projection.
     */
    fun projectToViewport(
        lat: Double, lng: Double,
        centreLat: Double, centreLng: Double,
        zoom: Int, widthPx: Double, heightPx: Double
    ): Pair<Double, Double> {
        val z = zoom.coerceIn(0, 19)
        val worldPx = 256.0 * 2.0.pow(z)
        val (cx, cy) = TileLogic.projectToWorldPx(centreLat, centreLng, z)
        val (px, py) = TileLogic.projectToWorldPx(lat, lng, z)
        var dx = px - cx
        if (dx > worldPx / 2.0) dx -= worldPx
        if (dx < -worldPx / 2.0) dx += worldPx
        return (widthPx / 2.0 + dx) to (heightPx / 2.0 + (py - cy))
    }
}

object MapHtml {
    /**
     * Escape a label for BOTH sinks it reaches: a single-quoted JS string
     * literal and, later, SVG innerHTML. HTML entities are required for
     * the second sink — a \u003c escape would be decoded back to '<' by
     * the JS parser before innerHTML ever sees it.
     */
    private fun esc(s: String): String = s
        .replace("\\", "\\\\").replace("'", "\\'")
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("\n", " ").replace("\r", " ")

    /** Finite, clamped coordinate as a JS number literal (locale-free). */
    private fun num(value: Double, min: Double, max: Double): String =
        (if (value.isFinite()) value else 0.0).coerceIn(min, max).toString()

    /**
     * Self-contained slippy map: inline JS only (no CDN, no paid key),
     * OpenStreetMap raster tiles, current-location marker with accuracy
     * circle, trail polyline, safety-zone circles and safe-point markers.
     * Tile <img> requests are intercepted by the WebView and served from
     * the offline cache when present, so a downloaded area keeps working
     * without network. Tile load/error and pinch-zoom are reported to the
     * optional `SafeNetMapBridge` JavascriptInterface so Compose can show
     * loading state, sync zoom, and fall back to a native canvas when no
     * tile ever arrives.
     */
    fun build(
        centreLat: Double,
        centreLng: Double,
        zoom: Int = TileLogic.DEFAULT_MAP_ZOOM,
        trail: List<MapPoint> = emptyList(),
        zones: List<MapZone> = emptyList(),
        safePoints: List<MapPoint> = emptyList(),
        accuracyMeters: Double = 0.0
    ): String {
        val safeZoom = TileLogic.clampZoom(zoom)
        val cLat = num(centreLat, -85.05112878, 85.05112878)
        val cLng = num(centreLng, -180.0, 180.0)
        val accuracy = if (accuracyMeters.isFinite()) accuracyMeters.coerceIn(0.0, 5_000.0) else 0.0
        val trailJs = trail.filter { TileLogic.isValidLatLng(it.lat, it.lng) }
            .takeLast(500)
            .joinToString(",") { "[${num(it.lat, -90.0, 90.0)},${num(it.lng, -180.0, 180.0)}]" }
        val zonesJs = zones.filter { TileLogic.isValidLatLng(it.lat, it.lng) }
            .take(100)
            .joinToString(",") {
                "{lat:${num(it.lat, -90.0, 90.0)},lng:${num(it.lng, -180.0, 180.0)}," +
                    "r:${it.radiusMeters.coerceIn(10, 5_000)},name:'${esc(it.name)}'}"
            }
        val safeJs = safePoints.filter { TileLogic.isValidLatLng(it.lat, it.lng) }
            .take(100)
            .joinToString(",") {
                "{lat:${num(it.lat, -90.0, 90.0)},lng:${num(it.lng, -180.0, 180.0)}," +
                    "label:'${esc(it.label.ifBlank { "Safe point" })}'}"
            }
        return """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
 html,body{margin:0;height:100%;overflow:hidden;font-family:sans-serif;background:#e8f0ee}
 #map{position:absolute;inset:0;touch-action:none;overflow:hidden}
 .tile{position:absolute;width:256px;height:256px;user-select:none;-webkit-user-drag:none}
 #overlay{position:absolute;inset:0;width:100%;height:100%;display:block;pointer-events:none}
 #attr{position:absolute;left:0;bottom:0;background:rgba(255,255,255,.85);font-size:10px;
   padding:2px 6px;z-index:5;color:#333}
 #label{position:absolute;left:10px;top:10px;background:rgba(255,255,255,.92);border-radius:8px;
   font-size:12px;padding:4px 8px;z-index:5;color:#0b5563;font-weight:bold}
 #status{position:absolute;left:10px;top:42px;background:rgba(255,255,255,.92);border-radius:8px;
   font-size:12px;padding:4px 8px;z-index:5;color:#555}
</style></head><body>
<div id="map"></div><svg id="overlay"></svg>
<div id="label">SafeNet map</div>
<div id="status">Loading map tiles&#8230;</div>
<div id="attr">&copy; OpenStreetMap contributors &copy; CARTO</div>
<script>
var centreLat=$cLat, centreLng=$cLng, zoom=$safeZoom;
var follow=true;
var meLat=$cLat, meLng=$cLng, accuracyMeters=$accuracy;
var trail=[$trailJs];
var zones=[$zonesJs];
var safePoints=[$safeJs];
var map=document.getElementById('map'), svg=document.getElementById('overlay');
var statusEl=document.getElementById('status');
var tileEls={}, tilesLoaded=0, tilesFailed=0;
function bridge(method,arg){
  try{ if(window.SafeNetMapBridge) window.SafeNetMapBridge[method](arg); }catch(e){}
}
function project(lat,lng,z){
  var n=Math.pow(2,z)*256;
  var x=(lng+180)/360*n;
  var s=Math.sin(Math.max(-85.0511,Math.min(85.0511,lat))*Math.PI/180);
  var y=(0.5-Math.log((1+s)/(1-s))/(4*Math.PI))*n;
  return [x,y];
}
function setZoom(z){
  z=Math.max(${TileLogic.MIN_MAP_ZOOM},Math.min(${TileLogic.MAX_MAP_ZOOM},z));
  if(z===zoom) return;
  zoom=z; render(); bridge('onZoomChanged',zoom);
}
window.__safenetSetZoom=function(z){ setZoom(z); };
window.__safenetZoomBy=function(d){ setZoom(zoom+d); };
window.__safenetRecentre=function(){ follow=true; centreLat=meLat; centreLng=meLng; render(); };
window.__safenetUpdate=function(lat,lng,acc,newTrail){
  meLat=lat; meLng=lng; accuracyMeters=acc;
  if(newTrail) trail=newTrail;
  if(follow){ centreLat=lat; centreLng=lng; }
  render();
};
function render(){
  var W=window.innerWidth,H=window.innerHeight;
  if(W<=0||H<=0){ setTimeout(render,300); return; }
  var c=project(centreLat,centreLng,zoom);
  var originX=c[0]-W/2, originY=c[1]-H/2;
  var maxTile=Math.pow(2,zoom)-1;
  var x0=Math.floor(originX/256), x1=Math.floor((originX+W)/256);
  var y0=Math.floor(originY/256), y1=Math.floor((originY+H)/256);
  var needed={};
  for(var ty=y0;ty<=y1;ty++){ for(var tx=x0;tx<=x1;tx++){
    if(ty<0||ty>maxTile) continue;
    var wrapped=((tx%(maxTile+1))+(maxTile+1))%(maxTile+1);
    var key=zoom+'/'+wrapped+'/'+ty;
    needed[key]=true;
    var el=tileEls[key];
    if(!el){
      el=document.createElement('img');
      el.className='tile'; el.alt=''; el.draggable=false;
      el.onload=function(){ tilesLoaded++; statusEl.style.display='none';
        bridge('onTileResult',true); };
      el.onerror=function(){
        // CARTO failed for this tile: retry once from OSM tile server
        // (also intercepted, so offline cache still wins when present).
        if(!this.dataset.fallback){
          this.dataset.fallback='1';
          this.src='https://tile.openstreetmap.org/'+this.dataset.key+'.png';
          return;
        }
        tilesFailed++; this.style.display='none';
        if(tilesLoaded===0) statusEl.textContent='Map tiles unavailable';
        bridge('onTileResult',false); };
      el.dataset.key=key;
      el.src='https://'+'abcd'[(wrapped+ty)%4]+'.basemaps.cartocdn.com/light_all/'+key+'.png';
      tileEls[key]=el; map.appendChild(el);
    }
    el.style.left=(tx*256-originX)+'px';
    el.style.top=(ty*256-originY)+'px';
  }}
  for(var k in tileEls){
    if(!needed[k]){ map.removeChild(tileEls[k]); delete tileEls[k]; }
  }
  function px(lat,lng){var p=project(lat,lng,zoom);return [p[0]-originX,p[1]-originY];}
  var mpp=156543.03392*Math.cos(centreLat*Math.PI/180)/Math.pow(2,zoom);
  var s='';
  zones.forEach(function(z){var p=px(z.lat,z.lng);var r=Math.max(8,z.r/mpp);
    s+='<circle cx="'+p[0]+'" cy="'+p[1]+'" r="'+r+'" fill="rgba(13,148,136,.15)" stroke="#0d9488" stroke-width="2"/>'
      +'<text x="'+(p[0]+6)+'" y="'+(p[1]-6)+'" font-size="11" fill="#0b5563">'+z.name+'</text>';});
  if(trail.length>1){
    s+='<polyline fill="none" stroke="#e11d48" stroke-width="3" stroke-linejoin="round" points="'
      +trail.map(function(t){var p=px(t[0],t[1]);return p[0]+','+p[1];}).join(' ')+'"/>';
  }
  trail.forEach(function(t){var p=px(t[0],t[1]);
    s+='<circle cx="'+p[0]+'" cy="'+p[1]+'" r="3" fill="#e11d48"/>';});
  safePoints.forEach(function(sp){var p=px(sp.lat,sp.lng);
    s+='<circle cx="'+p[0]+'" cy="'+p[1]+'" r="11" fill="#16a34a" stroke="#fff" stroke-width="2.5"/>'
      +'<text x="'+p[0]+'" y="'+(p[1]+4)+'" font-size="11" font-weight="bold" fill="#fff" text-anchor="middle">&#10003;</text>'
      +'<text x="'+(p[0]+14)+'" y="'+(p[1]+4)+'" font-size="11" fill="#14532d">'+sp.label+'</text>';});
  var me=px(meLat,meLng);
  if(accuracyMeters>0){
    var ar=Math.max(10,Math.min(160,accuracyMeters/mpp));
    s+='<circle cx="'+me[0]+'" cy="'+me[1]+'" r="'+ar+'" fill="rgba(37,99,235,.12)" stroke="rgba(37,99,235,.5)"/>';
  }
  s+='<circle cx="'+me[0]+'" cy="'+me[1]+'" r="16" fill="rgba(13,148,136,.25)"/>'
    +'<circle cx="'+me[0]+'" cy="'+me[1]+'" r="7" fill="#0d9488" stroke="#fff" stroke-width="2.5"/>'
    +'<text x="'+(me[0]+12)+'" y="'+(me[1]+4)+'" font-size="12" font-weight="bold" fill="#0b5563">You</text>';
  svg.setAttribute('viewBox','0 0 '+W+' '+H);
  svg.innerHTML=s;
}
function panBy(dx,dy){ follow=false;
  var c=project(centreLat,centreLng,zoom); var n=Math.pow(2,zoom)*256;
  var nx=c[0]-dx, ny=Math.max(0,Math.min(n,c[1]-dy));
  centreLng=((nx/n*360-180+540)%360)-180;
  var yy=0.5-ny/n;
  centreLat=Math.max(-85.0511,Math.min(85.0511,
    90-360*Math.atan(Math.exp(-yy*2*Math.PI))/Math.PI));
  render();
}
var drag=null, pinchDist=0;
function touchDist(e){
  var a=e.touches[0], b=e.touches[1];
  return Math.sqrt(Math.pow(a.clientX-b.clientX,2)+Math.pow(a.clientY-b.clientY,2));
}
map.addEventListener('touchstart',function(e){
  if(e.touches.length===2){ pinchDist=touchDist(e); drag=null; }
  else if(e.touches.length===1){ drag=[e.touches[0].clientX,e.touches[0].clientY]; }
},{passive:true});
map.addEventListener('touchmove',function(e){
  e.preventDefault();
  if(e.touches.length===2){
    var d=touchDist(e);
    if(pinchDist>0){
      if(d/pinchDist>1.25){ pinchDist=d; setZoom(zoom+1); }
      else if(d/pinchDist<0.8){ pinchDist=d; setZoom(zoom-1); }
    } else pinchDist=d;
    return;
  }
  if(!drag||e.touches.length!==1) return;
  var t=e.touches[0];
  panBy(t.clientX-drag[0],t.clientY-drag[1]);
  drag=[t.clientX,t.clientY];
},{passive:false});
map.addEventListener('touchend',function(e){
  if(e.touches.length===0){ drag=null; pinchDist=0; }
  else if(e.touches.length===1){ drag=[e.touches[0].clientX,e.touches[0].clientY]; pinchDist=0; }
});
var mouseDrag=null;
map.addEventListener('mousedown',function(e){ mouseDrag=[e.clientX,e.clientY]; });
window.addEventListener('mousemove',function(e){
  if(!mouseDrag) return;
  panBy(e.clientX-mouseDrag[0],e.clientY-mouseDrag[1]);
  mouseDrag=[e.clientX,e.clientY];
});
window.addEventListener('mouseup',function(){ mouseDrag=null; });
map.addEventListener('wheel',function(e){
  e.preventDefault(); setZoom(zoom+(e.deltaY<0?1:-1));
},{passive:false});
window.onresize=render;
render(); setTimeout(render,150); setTimeout(render,600);
</script></body></html>
""".trimIndent()
    }
}

// ------------------------------------------------------------ take control
enum class CallMode { DIRECT_CALL, DIAL_FALLBACK }

/**
 * Iris take-control calling: with CALL_PHONE permission AND explicit
 * in-app consent, Iris places the call to guardian 1 itself
 * (ACTION_CALL). Without either, it only opens the dialer pre-filled
 * (ACTION_DIAL) — the user taps call. WhatsApp has no public API to
 * place a call or auto-send, so the fallback is a wa.me chat link with
 * the alert pre-filled; sending/calling inside WhatsApp is one user tap.
 */
object TakeControlLogic {
    fun callMode(callPermissionGranted: Boolean, directCallConsent: Boolean): CallMode =
        if (callPermissionGranted && directCallConsent) CallMode.DIRECT_CALL
        else CallMode.DIAL_FALLBACK

    /** wa.me link with pre-filled alert text (digits only, country code kept). */
    fun whatsAppUrl(rawPhone: String, message: String): String {
        val digits = rawPhone.filter { it.isDigit() }
        val intl = when {
            digits.length == 10 -> "91$digits"
            digits.startsWith("0") && digits.length == 11 -> "91" + digits.drop(1)
            else -> digits
        }
        val encoded = java.net.URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        return "https://wa.me/$intl?text=$encoded"
    }
}
