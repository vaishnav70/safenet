package com.vaishnav.safenet.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.data.SafetyZone
import com.vaishnav.safenet.domain.MapFallbackLogic
import com.vaishnav.safenet.domain.MapPoint
import com.vaishnav.safenet.domain.TileCoord
import com.vaishnav.safenet.domain.TileLogic
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private val MapTeal = Color(0xFF0D9488)
private val MapDarkTeal = Color(0xFF0B5563)
private val MapBackground = Color(0xFFE8F0EE)
private val MapTrailRed = Color(0xFFE11D48)
private val MapSafeGreen = Color(0xFF16A34A)

/** Free, no key, no billing: OpenFreeMap vector style (OSM data). */
const val SAFENET_MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
const val SAFENET_MAP_FALLBACK_STYLE_URL = "https://demotiles.maplibre.org/style.json"

/**
 * Real map (1.8.0): MapLibre Android SDK (open source, no API key, no
 * billing) + OpenFreeMap style. Google Maps offline data is proprietary
 * and cannot be reused, and the old raster tiles showed nothing on
 * Vaishnav's phone, so the primary map is now a proper vector map SDK.
 * If the style fails twice, a clean fallback panel + canvas position
 * view + Open in Google Maps is shown instead of a blank box.
 */
@Composable
fun SafeNetMap(
    fix: LocationFix,
    trail: List<LocationFix>,
    zones: List<SafetyZone>,
    modifier: Modifier = Modifier,
    safePoints: List<MapPoint> = emptyList(),
    mapHeight: Dp? = 340.dp
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var loadState by remember { mutableStateOf("loading") } // loading|ok|none
    var retryKey by remember { mutableIntStateOf(0) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleRef by remember { mutableStateOf<Style?>(null) }
    var zoomLabel by remember { mutableIntStateOf(TileLogic.DEFAULT_MAP_ZOOM) }

    val mapView = remember(retryKey) {
        runCatching { MapLibre.getInstance(context) }
        MapView(context).apply { onCreate(null) }
    }
    DisposableEffect(mapView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            runCatching {
                when (event) {
                    Lifecycle.Event.ON_START -> mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                    else -> Unit
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause(); mapView.onStop(); mapView.onDestroy() }
        }
    }

    fun applyOverlays(style: Style) {
        runCatching {
            fun upsert(id: String, fc: FeatureCollection) {
                val existing = style.getSourceAs<GeoJsonSource>(id)
                if (existing != null) existing.setGeoJson(fc)
                else style.addSource(GeoJsonSource(id, fc))
            }
            upsert("safenet-trail", FeatureCollection.fromFeatures(
                if (trail.size > 1) listOf(Feature.fromGeometry(LineString.fromLngLats(
                    trail.filter { TileLogic.isValidLatLng(it.lat, it.lng) }
                        .map { Point.fromLngLat(it.lng, it.lat) })))
                else emptyList()))
            if (style.getLayer("safenet-trail-line") == null) style.addLayer(
                LineLayer("safenet-trail-line", "safenet-trail")
                    .withProperties(lineColor("#E11D48"), lineWidth(4f)))
            upsert("safenet-zones", FeatureCollection.fromFeatures(
                zones.filter { TileLogic.isValidLatLng(it.lat, it.lng) }
                    .map { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) }))
            if (style.getLayer("safenet-zones-circle") == null) style.addLayer(
                CircleLayer("safenet-zones-circle", "safenet-zones").withProperties(
                    circleRadius(26f), circleColor("#0D9488"),
                    circleStrokeColor("#0B5563"), circleStrokeWidth(2f)))
            upsert("safenet-safe", FeatureCollection.fromFeatures(
                safePoints.filter { TileLogic.isValidLatLng(it.lat, it.lng) }
                    .map { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) }))
            if (style.getLayer("safenet-safe-circle") == null) style.addLayer(
                CircleLayer("safenet-safe-circle", "safenet-safe").withProperties(
                    circleRadius(10f), circleColor("#16A34A"),
                    circleStrokeColor("#FFFFFF"), circleStrokeWidth(2.5f)))
            upsert("safenet-me", FeatureCollection.fromFeature(
                Feature.fromGeometry(Point.fromLngLat(fix.lng, fix.lat))))
            if (style.getLayer("safenet-me-circle") == null) style.addLayer(
                CircleLayer("safenet-me-circle", "safenet-me").withProperties(
                    circleRadius(11f), circleColor("#0D9488"),
                    circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f)))
        }
    }

    LaunchedEffect(mapView) {
        loadState = "loading"
        mapView.getMapAsync { map ->
            mapRef = map
            map.uiSettings.isCompassEnabled = true
            map.uiSettings.isAttributionEnabled = true
            map.uiSettings.isLogoEnabled = false
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(fix.lat, fix.lng))
                .zoom(TileLogic.DEFAULT_MAP_ZOOM.toDouble()).build()
            map.addOnCameraIdleListener {
                zoomLabel = map.cameraPosition.zoom.toInt()
            }
            var triedFallback = false
            mapView.addOnDidFailLoadingMapListener {
                if (!triedFallback) {
                    triedFallback = true
                    map.setStyle(Style.Builder().fromUri(SAFENET_MAP_FALLBACK_STYLE_URL)) { style ->
                        styleRef = style; loadState = "ok"; applyOverlays(style)
                    }
                } else loadState = "none"
            }
            map.setStyle(Style.Builder().fromUri(SAFENET_MAP_STYLE_URL)) { style ->
                styleRef = style; loadState = "ok"; applyOverlays(style)
            }
        }
    }
    // Keep marker/trail live and camera following fresh fixes.
    LaunchedEffect(fix, trail, zones, safePoints, styleRef) {
        styleRef?.let { applyOverlays(it) }
    }
    LaunchedEffect(fix) {
        mapRef?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(fix.lat, fix.lng)))
    }

    Box(
        modifier = modifier.fillMaxWidth()
            .then(if (mapHeight != null) Modifier.height(mapHeight) else Modifier.fillMaxHeight())
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, GlassBorderStrong, RoundedCornerShape(20.dp))
            .background(MapBackground)
    ) {
        if (loadState != "none") {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        } else {
            SafeNetMapCanvas(fix, trail, zones, Modifier.fillMaxSize(), safePoints)
            Column(
                modifier = Modifier.align(Alignment.Center).padding(16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.95f))
                    .border(1.dp, Color(0xFFB9D6D0), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Map could not load", fontWeight = FontWeight.Bold, color = MapDarkTeal)
                Text("Your position, trail and zones are still shown. " +
                    "Check internet once — the free map then works offline in this area.",
                    fontSize = 12.sp, color = Color(0xFF444444))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { retryKey++ }) { Text("Retry") }
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse("geo:${fix.lat},${fix.lng}?q=${fix.lat},${fix.lng}(My location)")))
                        }
                    }) { Text("Open in Maps") }
                }
            }
        }

        Text(
            when (loadState) {
                "ok" -> "● Map · OpenFreeMap · MapLibre"
                "none" -> "Map unavailable — position shown"
                else -> "Loading map…"
            },
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(NavyDeep.copy(alpha = 0.82f))
                .border(1.dp, GlassLine, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Mint
        )

        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapControlButton("+", "Zoom in") {
                mapRef?.animateCamera(CameraUpdateFactory.zoomIn())
            }
            MapControlButton("−", "Zoom out") {
                mapRef?.animateCamera(CameraUpdateFactory.zoomOut())
            }
            MapControlButton("◎", "Centre on me") {
                mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(
                    LatLng(fix.lat, fix.lng), TileLogic.DEFAULT_MAP_ZOOM.toDouble()))
            }
        }
        Text(com.vaishnav.safenet.domain.SafetyPolicyLogic.MAP_ATTRIBUTION,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                .clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, color = Color(0xFF333333))
        Text("Zoom $zoomLabel", modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
            .clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.85f))
            .padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, color = Color(0xFF333333))
    }
}

/**
 * Download this area into MapLibre's offline database (free style, no
 * billing) so the vector map keeps working without internet. The old
 * raster tile-pack export/import to Drive stays as a backup.
 */
fun downloadMapLibreOfflineRegion(
    context: Context, fix: LocationFix, onStatus: (String) -> Unit
) {
    runCatching {
        MapLibre.getInstance(context)
        val bounds = LatLngBounds.Builder()
            .include(LatLng(fix.lat - 0.03, fix.lng - 0.03))
            .include(LatLng(fix.lat + 0.03, fix.lng + 0.03))
            .build()
        val definition = OfflineTilePyramidRegionDefinition(
            SAFENET_MAP_STYLE_URL, bounds, 12.0, 16.0,
            context.resources.displayMetrics.density
        )
        OfflineManager.getInstance(context).createOfflineRegion(
            definition, "safenet-home-area".toByteArray(),
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(region: OfflineRegion) {
                    region.setObserver(object : OfflineRegion.OfflineRegionObserver {
                        override fun onStatusChanged(status: OfflineRegionStatus) {
                            val pct = if (status.requiredResourceCount > 0)
                                (100 * status.completedResourceCount /
                                    status.requiredResourceCount).toInt() else 0
                            if (status.isComplete) {
                                onStatus("Offline map saved ✓ (MapLibre, this area)")
                                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            } else onStatus("Downloading offline map… $pct%")
                        }
                        override fun onError(error: OfflineRegionError) {
                            onStatus("Offline map download paused: ${error.message}")
                        }
                        override fun mapboxTileCountLimitExceeded(limit: Long) {
                            onStatus("Offline map area too large — zoom area reduced next time.")
                        }
                    })
                    region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }
                override fun onError(error: String) {
                    onStatus("Offline map could not start: $error")
                }
            })
    }.onFailure { onStatus("Offline map could not start: ${it.message}") }
}

@Composable
private fun MapControlButton(label: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(44.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.95f))
            .border(1.dp, MapTeal.copy(alpha = 0.45f), CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MapDarkTeal) }
}

@Composable
fun SafeNetMapCanvas(
    fix: LocationFix,
    trail: List<LocationFix>,
    zones: List<SafetyZone>,
    modifier: Modifier = Modifier,
    safePoints: List<MapPoint> = emptyList(),
    zoom: Int = TileLogic.DEFAULT_MAP_ZOOM,
    tileBitmaps: Map<TileCoord, ImageBitmap> = emptyMap()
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

            // Real map tiles (cached offline or downloaded live).
            TileLogic.visibleTiles(fix.lat, fix.lng, safeZoom, w, h).forEach { vt ->
                tileBitmaps[vt.coord]?.let { bmp ->
                    drawImage(bmp, dstOffset = IntOffset(vt.leftPx.toInt(), vt.topPx.toInt()),
                        dstSize = IntSize(256, 256))
                }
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
            com.vaishnav.safenet.domain.SafetyPolicyLogic.MAP_ATTRIBUTION,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .background(Color.White.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            fontSize = 10.sp,
            color = Color(0xFF333333)
        )
    }
}
