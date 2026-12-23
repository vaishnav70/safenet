package com.vaishnav.safenet.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.data.SafetyZone
import com.vaishnav.safenet.data.TileCache
import com.vaishnav.safenet.domain.MapFallbackLogic
import com.vaishnav.safenet.domain.MapHtml
import com.vaishnav.safenet.domain.MapPoint
import com.vaishnav.safenet.domain.MapZone
import com.vaishnav.safenet.domain.TileLogic
import java.io.FileInputStream
import kotlinx.coroutines.delay

private val MapTeal = Color(0xFF0D9488)
private val MapDarkTeal = Color(0xFF0B5563)
private val MapBackground = Color(0xFFE8F0EE)
private val MapTrailRed = Color(0xFFE11D48)
private val MapSafeGreen = Color(0xFF16A34A)

/** JS -> Compose events from the inline map (tile results, pinch zoom). */
private class MapBridge(
    private val onTileResult: (Boolean) -> Unit,
    private val onZoomChanged: (Int) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onTileResult(loaded: Boolean) {
        mainHandler.post { onTileResult(loaded) }
    }

    @JavascriptInterface
    fun onZoomChanged(zoom: Int) {
        mainHandler.post { onZoomChanged(zoom) }
    }
}

/**
 * In-app OpenStreetMap (no paid keys, no Google Maps SDK, no CDN): a
 * WebView running the inline slippy-map HTML from [MapHtml]. Tile
 * requests are intercepted and served from the offline [TileCache] when
 * present, so a downloaded area works without network; otherwise tiles
 * load online. Only tile.openstreetmap.org is allowed.
 *
 * Reliability: tile load/error events come back over a JS bridge. If the
 * WebView dies or no tile ever arrives (offline, nothing cached), the
 * map swaps to [SafeNetMapCanvas] — grid, trail, zones, safe points and
 * your position still render — with a Retry button, instead of leaving
 * a blank box. Native +/- and centre buttons sit above both renderers;
 * pinch zoom inside the WebView syncs back into the same zoom state.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SafeNetMap(
    fix: LocationFix,
    trail: List<LocationFix>,
    zones: List<SafetyZone>,
    modifier: Modifier = Modifier,
    safePoints: List<MapPoint> = emptyList(),
    /**
     * Fixed map height for cards (Home uses a prominent 380dp). Pass null
     * for the full-screen map, where the caller sizes it with weight /
     * fillMaxSize through [modifier] instead.
     */
    mapHeight: Dp? = 340.dp
) {
    val context = LocalContext.current
    val tileCache = remember { TileCache(context) }

    var zoom by remember { mutableIntStateOf(TileLogic.DEFAULT_MAP_ZOOM) }
    var tilesLoaded by remember { mutableIntStateOf(0) }
    var tilesFailed by remember { mutableIntStateOf(0) }
    var webViewFailed by remember { mutableStateOf(false) }
    var waitedLongEnough by remember { mutableStateOf(false) }
    var retryKey by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Load the page ONCE per retry. Live GPS/trail updates are pushed
    // into the running page via __safenetUpdate below — rebuilding the
    // HTML on every GPS tick used to reload the WebView constantly, so
    // tiles never finished loading and the map looked dead.
    val initialFix = remember { fix }
    val html = remember(retryKey) {
        MapHtml.build(
            centreLat = initialFix.lat,
            centreLng = initialFix.lng,
            zoom = TileLogic.DEFAULT_MAP_ZOOM,
            trail = trail.map { MapPoint(it.lat, it.lng) },
            zones = zones.map { MapZone(it.lat, it.lng, it.radiusMeters, it.name) },
            safePoints = safePoints,
            accuracyMeters = initialFix.accuracyMeters.toDouble()
        )
    }
    val loadKey = "$retryKey"

    // Grace period for slow networks before declaring "no tiles".
    LaunchedEffect(retryKey) {
        delay(8_000)
        waitedLongEnough = true
    }

    val showFallback = MapFallbackLogic.shouldShowFallback(
        webViewFailed = webViewFailed,
        tilesLoaded = tilesLoaded,
        tilesFailed = tilesFailed,
        waitedLongEnough = waitedLongEnough
    )

    // Push live position + trail into the page without reloading it.
    LaunchedEffect(fix.atMs, trail.size, webViewRef, showFallback) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (showFallback) return@LaunchedEffect
        val trailJs = trail.takeLast(200)
            .joinToString(",", "[", "]") { "[${it.lat},${it.lng}]" }
        wv.evaluateJavascript(
            "window.__safenetUpdate && window.__safenetUpdate(" +
                "${fix.lat},${fix.lng},${fix.accuracyMeters},$trailJs)",
            null
        )
    }

    fun changeZoom(delta: Int) {
        zoom = TileLogic.clampZoom(zoom + delta)
        webViewRef?.evaluateJavascript(
            "window.__safenetSetZoom && window.__safenetSetZoom($zoom)", null
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (mapHeight != null) Modifier.height(mapHeight)
                else Modifier.fillMaxHeight()
            )
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, GlassBorderStrong, RoundedCornerShape(20.dp))
            .background(MapBackground)
    ) {
        if (showFallback) {
            SafeNetMapCanvas(
                fix = fix,
                trail = trail,
                zones = zones,
                safePoints = safePoints,
                zoom = zoom,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.94f))
                    .border(1.dp, Color(0xFFB9D6D0), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "Offline view — map tiles unavailable",
                    fontWeight = FontWeight.Bold,
                    color = MapDarkTeal,
                    fontSize = 13.sp
                )
                Text(
                    "You, your trail, zones and safe points are still shown. " +
                        "Download this area while online for offline tiles.",
                    fontSize = 12.sp,
                    color = Color(0xFF444444)
                )
                Button(onClick = {
                    tilesLoaded = 0
                    tilesFailed = 0
                    webViewFailed = false
                    waitedLongEnough = false
                    retryKey++
                }) { Text("Retry map") }
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.loadsImagesAutomatically = true
                        settings.blockNetworkImage = false
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = false
                        settings.setSupportZoom(false) // pinch handled in JS
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        // OSM tile policy: identify the app. The default
                        // WebView UA does not, and tile servers may refuse it.
                        settings.userAgentString =
                            "SafeNet-Android/1.5.1 (women-safety app; in-app map, OSM data via CARTO)"
                        addJavascriptInterface(
                            MapBridge(
                                onTileResult = { loaded ->
                                    if (loaded) tilesLoaded++ else tilesFailed++
                                },
                                onZoomChanged = { z -> zoom = TileLogic.clampZoom(z) }
                            ),
                            "SafeNetMapBridge"
                        )
                        setOnTouchListener { v, _ ->
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            false
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                view?.evaluateJavascript(
                                    "window.__safenetUpdate && " +
                                        "window.__safenetUpdate(${initialFix.lat},${initialFix.lng}," +
                                        "${initialFix.accuracyMeters},null)",
                                    null
                                )
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                // NEVER intercept the main frame: the page is
                                // loaded with base URL https://basemaps.cartocdn.com/
                                // and blocking it produced the raw WebView
                                // "Web page not available / ERR_HTTP_RESPONSE_CODE_FAILURE"
                                // page on Vaishnav's phone (1.5.0 test, 2026-12-23).
                                if (request?.isForMainFrame == true) return null
                                val url = request?.url ?: return null
                                val host = url.host ?: ""
                                if (!host.endsWith(".basemaps.cartocdn.com") &&
                                    host != "basemaps.cartocdn.com" &&
                                    host != "tile.openstreetmap.org") {
                                    // Block everything that is not a map tile.
                                    return WebResourceResponse(
                                        "text/plain", "UTF-8", 403, "Blocked",
                                        emptyMap(), "".byteInputStream()
                                    )
                                }
                                val tile = TileLogic.parseTilePath(url.path ?: "")
                                    ?: return WebResourceResponse(
                                        "text/plain", "UTF-8", 403, "Blocked",
                                        emptyMap(), "".byteInputStream()
                                    )
                                // Offline cached tile serving (preserved).
                                val cached = tileCache.cachedFile(tile) ?: return null
                                return try {
                                    WebResourceResponse(
                                        "image/png", null, 200, "OK",
                                        mapOf("Cache-Control" to "public, max-age=604800"),
                                        FileInputStream(cached)
                                    )
                                } catch (e: Exception) {
                                    null // fall through to the network tile
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = true // never navigate away from the map

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                // Tile subresource errors are counted via the
                                // JS bridge; only a main-frame failure (or a
                                // dead render process) forces the fallback.
                                if (request?.isForMainFrame == true) webViewFailed = true
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                if (request?.isForMainFrame == true) webViewFailed = true
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                webViewFailed = true
                                return true
                            }
                        }
                    }
                },
                update = { webView ->
                    runCatching {
                    webViewRef = webView
                    if (webView.tag != loadKey) {
                        webView.tag = loadKey
                        webView.loadDataWithBaseURL(
                            "https://basemaps.cartocdn.com/", html,
                            "text/html", "UTF-8", null
                        )
                    }
                    }
                },
                onRelease = { webView ->
                    runCatching {
                        if (webViewRef === webView) webViewRef = null
                        webView.removeJavascriptInterface("SafeNetMapBridge")
                        webView.stopLoading()
                        webView.destroy()
                    }
                }
            )
            if (tilesLoaded > 0) {
                // Dark glass live chip, matching the prototype cards.
                Text(
                    "● Live map · OSM · CARTO",
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NavyDeep.copy(alpha = 0.82f))
                        .border(1.dp, GlassLine, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Mint
                )
            } else {
                Text(
                    if (tilesFailed > 0) "Map tiles not loading…" else "Loading map…",
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.92f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    fontSize = 12.sp,
                    color = Color(0xFF555555)
                )
            }
        }

        // Native controls above both the WebView and the canvas fallback.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapControlButton("+", "Zoom in") { changeZoom(+1) }
            MapControlButton("−", "Zoom out") { changeZoom(-1) }
            MapControlButton("◎", "Centre on me") {
                webViewRef?.evaluateJavascript(
                    "window.__safenetRecentre && window.__safenetRecentre()", null
                )
            }
        }
        Text(
            "Zoom $zoom",
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            fontSize = 10.sp,
            color = Color(0xFF333333)
        )
    }
}

@Composable
private fun MapControlButton(label: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.95f))
            .border(1.dp, MapTeal.copy(alpha = 0.45f), CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MapDarkTeal)
    }
}

/**
 * Native fallback map, drawn with Compose Canvas when tiles cannot load.
 * Same Web-Mercator projection as the tile map ([MapFallbackLogic]), so
 * the grid, trail, zone circles, safe points and centre marker stay in
 * the right places relative to each other at the current zoom.
 */
@Composable
fun SafeNetMapCanvas(
    fix: LocationFix,
    trail: List<LocationFix>,
    zones: List<SafetyZone>,
    modifier: Modifier = Modifier,
    safePoints: List<MapPoint> = emptyList(),
    zoom: Int = TileLogic.DEFAULT_MAP_ZOOM
) {
    val textMeasurer = rememberTextMeasurer()
    val safeZoom = TileLogic.clampZoom(zoom)
    Box(modifier = modifier.background(MapBackground)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width.toDouble()
            val h = size.height.toDouble()
            if (w <= 0 || h <= 0) return@Canvas
            val metersPerPixel = TileLogic.metersPerPixel(fix.lat, safeZoom)

            fun project(lat: Double, lng: Double): Offset {
                val (x, y) = MapFallbackLogic.projectToViewport(
                    lat, lng, fix.lat, fix.lng, safeZoom, w, h
                )
                return Offset(x.toFloat(), y.toFloat())
            }
            val label: (String, Offset, Color, Boolean) -> Unit = { text, at, color, bold ->
                if (text.isNotBlank()) drawText(
                    textMeasurer = textMeasurer,
                    text = text,
                    topLeft = at,
                    style = TextStyle(
                        color = color,
                        fontSize = 11.sp,
                        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
                    )
                )
            }

            // Tile-boundary grid (256px tiles) over a finer 64px grid.
            val (centreWorldX, centreWorldY) =
                TileLogic.projectToWorldPx(fix.lat, fix.lng, safeZoom)
            val originX = centreWorldX - w / 2.0
            val originY = centreWorldY - h / 2.0
            var gx = ((64.0 - originX.mod(64.0)) % 64.0).toFloat()
            while (gx < size.width) {
                drawLine(Color.White.copy(alpha = 0.55f), Offset(gx, 0f), Offset(gx, size.height), 1f)
                gx += 64f
            }
            var gy = ((64.0 - originY.mod(64.0)) % 64.0).toFloat()
            while (gy < size.height) {
                drawLine(Color.White.copy(alpha = 0.55f), Offset(0f, gy), Offset(size.width, gy), 1f)
                gy += 64f
            }
            gx = ((256.0 - originX.mod(256.0)) % 256.0).toFloat()
            while (gx < size.width) {
                drawLine(Color(0xFFC4DAD4), Offset(gx, 0f), Offset(gx, size.height), 2f)
                gx += 256f
            }
            gy = ((256.0 - originY.mod(256.0)) % 256.0).toFloat()
            while (gy < size.height) {
                drawLine(Color(0xFFC4DAD4), Offset(0f, gy), Offset(size.width, gy), 2f)
                gy += 256f
            }

            // Safety zones.
            zones.filter { TileLogic.isValidLatLng(it.lat, it.lng) }.forEach { zone ->
                val centre = project(zone.lat, zone.lng)
                val radius = (zone.radiusMeters / metersPerPixel).toFloat().coerceAtLeast(8f)
                drawCircle(MapTeal.copy(alpha = 0.15f), radius, centre)
                drawCircle(MapTeal, radius, centre, style = Stroke(width = 2f))
                label(zone.name, centre + Offset(6f, -18f), MapDarkTeal, false)
            }

            // Trail.
            val trailPoints = trail
                .filter { TileLogic.isValidLatLng(it.lat, it.lng) }
                .map { project(it.lat, it.lng) }
            if (trailPoints.size > 1) {
                val path = Path().apply {
                    moveTo(trailPoints.first().x, trailPoints.first().y)
                    trailPoints.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(path, MapTrailRed, style = Stroke(width = 4f, cap = StrokeCap.Round))
            }
            trailPoints.forEach { drawCircle(MapTrailRed, 3.5f, it) }

            // Safe points.
            safePoints.filter { TileLogic.isValidLatLng(it.lat, it.lng) }.forEach { point ->
                val centre = project(point.lat, point.lng)
                drawCircle(MapSafeGreen, 11f, centre)
                drawCircle(Color.White, 11f, centre, style = Stroke(width = 2.5f))
                val tick = Path().apply {
                    moveTo(centre.x - 5f, centre.y)
                    lineTo(centre.x - 1.5f, centre.y + 4f)
                    lineTo(centre.x + 5f, centre.y - 4f)
                }
                drawPath(tick, Color.White, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
                label(
                    point.label.ifBlank { "Safe point" },
                    centre + Offset(14f, -7f),
                    Color(0xFF14532D), false
                )
            }

            // You: accuracy circle, halo, centre dot, label.
            val me = project(fix.lat, fix.lng)
            if (fix.accuracyMeters > 0f) {
                val accuracyRadius = (fix.accuracyMeters / metersPerPixel)
                    .toFloat().coerceIn(12f, 180f)
                drawCircle(Color(0xFF2563EB).copy(alpha = 0.12f), accuracyRadius, me)
                drawCircle(
                    Color(0xFF2563EB).copy(alpha = 0.5f), accuracyRadius, me,
                    style = Stroke(width = 1.5f)
                )
            }
            drawCircle(MapTeal.copy(alpha = 0.25f), 18f, me)
            drawCircle(MapTeal, 8f, me)
            drawCircle(Color.White, 8f, me, style = Stroke(width = 2.5f))
            label("You", me + Offset(13f, -8f), MapDarkTeal, true)
            label("N ↑", Offset(size.width - 34f, size.height - 30f), MapDarkTeal, true)
        }
        Text(
            "© OpenStreetMap contributors © CARTO",
            modifier = Modifier
                .align(Alignment.BottomStart)
                .background(Color.White.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            fontSize = 10.sp,
            color = Color(0xFF333333)
        )
    }
}
