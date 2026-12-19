package com.vaishnav.safenet.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.data.SafetyZone
import com.vaishnav.safenet.data.TileCache
import com.vaishnav.safenet.domain.MapHtml
import com.vaishnav.safenet.domain.MapPoint
import com.vaishnav.safenet.domain.MapZone
import com.vaishnav.safenet.domain.TileLogic
import java.io.FileInputStream

/**
 * In-app OpenStreetMap (no paid keys, no Google Maps SDK): a WebView running
 * the inline Leaflet-equivalent HTML from [MapHtml]. Tile requests are
 * intercepted and served from the offline [TileCache] when present, so a
 * downloaded area works without network; otherwise tiles load online.
 * Only tile.openstreetmap.org is allowed — everything else is blocked.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SafeNetMap(
    fix: LocationFix,
    trail: List<LocationFix>,
    zones: List<SafetyZone>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tileCache = remember { TileCache(context) }
    // Rebuild only when the centre moves meaningfully or overlays change,
    // so panning/zooming in the WebView is not reset on every GPS tick.
    val centreKey = "${"%.3f".format(fix.lat)},${"%.3f".format(fix.lng)}"
    val html = remember(centreKey, trail.size, zones.size) {
        MapHtml.build(
            centreLat = fix.lat,
            centreLng = fix.lng,
            zoom = 15,
            trail = trail.map { MapPoint(it.lat, it.lng) },
            zones = zones.map { MapZone(it.lat, it.lng, it.radiusMeters, it.name) }
        )
    }
    AndroidView(
        modifier = modifier.fillMaxWidth().height(300.dp),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                settings.setSupportZoom(false)
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val url = request?.url ?: return null
                        if (url.host != "tile.openstreetmap.org") {
                            // Block everything that is not an OSM tile.
                            return WebResourceResponse(
                                "text/plain", "UTF-8", 403, "Blocked",
                                emptyMap(), "".byteInputStream()
                            )
                        }
                        val tile = TileLogic.parseTilePath(url.path ?: "")
                            ?: return null
                        val cached = tileCache.cachedFile(tile) ?: return null
                        return WebResourceResponse(
                            "image/png", null, FileInputStream(cached)
                        )
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = true // never navigate away from the map
                }
            }
        },
        update = { webView ->
            if (webView.tag != html) {
                webView.tag = html
                webView.loadDataWithBaseURL(
                    "https://tile.openstreetmap.org/", html, "text/html", "UTF-8", null
                )
            }
        }
    )
}
