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
    val url: String get() = "https://tile.openstreetmap.org/$zoom/$x/$y.png"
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
     * (all its words, in order). A blank/short phrase never matches, so a
     * mis-set phrase cannot fire on ordinary speech.
     */
    fun matches(recognised: String, phrase: String): Boolean {
        val p = normalize(phrase)
        if (p.length < 4) return false
        val heard = " ${normalize(recognised)} "
        return heard.contains(" $p ") || heard.trim() == p ||
            normalize(recognised).contains(p)
    }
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

    /** Index of the first step that still needs action, or -1 when finished. */
    fun nextActionableIndex(steps: List<DispatchStep>): Int =
        steps.indexOfFirst {
            it.state == DispatchState.QUEUED || it.state == DispatchState.FALLBACK_DIAL ||
                it.state == DispatchState.NO_ANSWER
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

object MapHtml {
    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("'", "\\'")
        .replace("<", "\\u003c").replace(">", "\\u003e").replace("\n", " ")

    /**
     * Self-contained Leaflet-equivalent slippy map: inline JS only (no CDN,
     * no paid key), OpenStreetMap raster tiles, current-location marker,
     * trail polyline and safety-zone circles. Tile <img> requests are
     * intercepted by the WebView and served from the offline cache when
     * present, so a downloaded area keeps working without network.
     */
    fun build(
        centreLat: Double,
        centreLng: Double,
        zoom: Int = 15,
        trail: List<MapPoint> = emptyList(),
        zones: List<MapZone> = emptyList()
    ): String {
        val trailJs = trail.joinToString(",") { "[${it.lat},${it.lng}]" }
        val zonesJs = zones.joinToString(",") {
            "{lat:${it.lat},lng:${it.lng},r:${it.radiusMeters},name:'${esc(it.name)}'}"
        }
        return """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
 html,body{margin:0;height:100%;overflow:hidden;font-family:sans-serif;background:#e8f0ee}
 #map{position:absolute;inset:0;touch-action:none}
 .tile{position:absolute;width:256px;height:256px}
 #overlay{position:absolute;inset:0;pointer-events:none}
 .btn{position:absolute;right:10px;width:40px;height:40px;border-radius:10px;border:1px solid #bbb;
   background:#fff;font-size:20px;line-height:40px;text-align:center;z-index:5}
 #zin{top:10px}#zout{top:56px}#centre{top:102px;font-size:16px}
 #attr{position:absolute;left:0;bottom:0;background:rgba(255,255,255,.85);font-size:10px;
   padding:2px 6px;z-index:5;color:#333}
 #label{position:absolute;left:10px;top:10px;background:rgba(255,255,255,.9);border-radius:8px;
   font-size:12px;padding:4px 8px;z-index:5;color:#0b5563;font-weight:bold}
</style></head><body>
<div id="map"></div><svg id="overlay"></svg>
<div id="label">SafeNet map</div>
<div class="btn" id="zin">+</div><div class="btn" id="zout">-</div>
<div class="btn" id="centre">&#9673;</div>
<div id="attr">&copy; OpenStreetMap contributors</div>
<script>
var centreLat=$centreLat, centreLng=$centreLng, zoom=$zoom;
var meLat=$centreLat, meLng=$centreLng;
var trail=[$trailJs];
var zones=[$zonesJs];
var map=document.getElementById('map'), svg=document.getElementById('overlay');
function project(lat,lng,z){
  var n=Math.pow(2,z)*256;
  var x=(lng+180)/360*n;
  var s=Math.sin(Math.max(-85.0511,Math.min(85.0511,lat))*Math.PI/180);
  var y=(0.5-Math.log((1+s)/(1-s))/(4*Math.PI))*n;
  return [x,y];
}
function render(){
  var W=window.innerWidth,H=window.innerHeight;
  var c=project(centreLat,centreLng,zoom);
  var originX=c[0]-W/2, originY=c[1]-H/2;
  var maxTile=Math.pow(2,zoom)-1;
  var x0=Math.floor(originX/256), x1=Math.floor((originX+W)/256);
  var y0=Math.floor(originY/256), y1=Math.floor((originY+H)/256);
  var html='';
  for(var ty=y0;ty<=y1;ty++){ for(var tx=x0;tx<=x1;tx++){
    if(ty<0||ty>maxTile) continue;
    var wrapped=((tx%(maxTile+1))+(maxTile+1))%(maxTile+1);
    html+='<img class="tile" src="https://tile.openstreetmap.org/'+zoom+'/'+wrapped+'/'+ty+'.png" '
      +'style="left:'+(tx*256-originX)+'px;top:'+(ty*256-originY)+'px" onerror="this.style.display=\'none\'">';
  }}
  map.innerHTML=html;
  function px(lat,lng){var p=project(lat,lng,zoom);return [p[0]-originX,p[1]-originY];}
  var mpp=156543.03392*Math.cos(centreLat*Math.PI/180)/Math.pow(2,zoom);
  var s='';
  zones.forEach(function(z){var p=px(z.lat,z.lng);var r=Math.max(8,z.r/mpp);
    s+='<circle cx="'+p[0]+'" cy="'+p[1]+'" r="'+r+'" fill="rgba(13,148,136,.15)" stroke="#0d9488" stroke-width="2"/>'
      +'<text x="'+(p[0]+6)+'" y="'+(p[1]-6)+'" font-size="11" fill="#0b5563">'+z.name+'</text>';});
  if(trail.length>1){
    s+='<polyline fill="none" stroke="#e11d48" stroke-width="3" points="'
      +trail.map(function(t){var p=px(t[0],t[1]);return p[0]+','+p[1];}).join(' ')+'"/>';
  }
  var me=px(meLat,meLng);
  s+='<circle cx="'+me[0]+'" cy="'+me[1]+'" r="16" fill="rgba(13,148,136,.25)"/>'
    +'<circle cx="'+me[0]+'" cy="'+me[1]+'" r="7" fill="#0d9488" stroke="#fff" stroke-width="2.5"/>';
  svg.setAttribute('viewBox','0 0 '+W+' '+H);
  svg.innerHTML=s;
}
var drag=null;
map.addEventListener('touchstart',function(e){drag=[e.touches[0].clientX,e.touches[0].clientY];});
map.addEventListener('touchmove',function(e){
  if(!drag)return; var t=e.touches[0];
  var dx=t.clientX-drag[0], dy=t.clientY-drag[1]; drag=[t.clientX,t.clientY];
  var c=project(centreLat,centreLng,zoom); var n=Math.pow(2,zoom)*256;
  var nx=c[0]-dx, ny=c[1]-dy;
  centreLng=nx/n*360-180;
  var yy=0.5-ny/n; centreLat=90-360*Math.atan(Math.exp(-yy*2*Math.PI))/Math.PI;
  render();
});
map.addEventListener('touchend',function(){drag=null;});
document.getElementById('zin').onclick=function(){if(zoom<18){zoom++;render();}};
document.getElementById('zout').onclick=function(){if(zoom>11){zoom--;render();}};
document.getElementById('centre').onclick=function(){centreLat=meLat;centreLng=meLng;render();};
window.onresize=render;
render();
</script></body></html>
""".trimIndent()
    }
}
