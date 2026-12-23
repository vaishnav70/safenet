package com.vaishnav.safenet.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.data.SafetyZone
import com.vaishnav.safenet.data.TileCache
import com.vaishnav.safenet.domain.MapFallbackLogic
import com.vaishnav.safenet.domain.MapPoint
import com.vaishnav.safenet.domain.TileCoord
import com.vaishnav.safenet.domain.TileLogic
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

private val MapTeal = Color(0xFF0D9488)
private val MapDarkTeal = Color(0xFF0B5563)
private val MapBackground = Color(0xFFE8F0EE)
private val MapTrailRed = Color(0xFFE11D48)
private val MapSafeGreen = Color(0xFF16A34A)

/**
 * Native map (1.6.0): NO WebView. CARTO/OSM tiles are drawn directly on
 * Compose Canvas from the offline cache first, then network. The 1.5.0
 * WebView showed a raw "Web page not available / data:text/html" error
 * page on Vaishnav's phone even with 99 offline tiles cached; a native
 * renderer cannot show a browser error page, and cached tiles always
 * draw. If no tile loads, a clean fallback panel offers Retry/Open Maps.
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
    val tileCache = remember { TileCache(context) }
    var zoom by remember { mutableIntStateOf(TileLogic.DEFAULT_MAP_ZOOM) }
    var retryKey by remember { mutableIntStateOf(0) }
    var tileBitmaps by remember { mutableStateOf<Map<TileCoord, ImageBitmap>>(emptyMap()) }
    var loadState by remember { mutableStateOf("loading") } // loading|ok|none

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth()
            .then(if (mapHeight != null) Modifier.height(mapHeight) else Modifier.fillMaxHeight())
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, GlassBorderStrong, RoundedCornerShape(20.dp))
            .background(MapBackground)
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.toDouble()
        val heightPx = with(density) { maxHeight.toPx() }.toDouble()
        val centreTile = TileLogic.latLngToTile(fix.lat, fix.lng, zoom)

        LaunchedEffect(centreTile, zoom, retryKey, widthPx.toInt(), heightPx.toInt()) {
            if (widthPx <= 0 || heightPx <= 0) return@LaunchedEffect
            loadState = "loading"
            val visible = TileLogic.visibleTiles(fix.lat, fix.lng, zoom, widthPx, heightPx)
            val loaded = coroutineScope {
                visible.map { vt ->
                    async { vt.coord to tileCache.loadTileBitmap(vt.coord)?.asImageBitmap() }
                }.awaitAll()
            }.mapNotNull { (c, b) -> b?.let { c to it } }.toMap()
            tileBitmaps = loaded
            loadState = if (loaded.isNotEmpty()) "ok" else "none"
        }

        SafeNetMapCanvas(fix, trail, zones, Modifier.fillMaxSize(), safePoints, zoom, tileBitmaps)

        Text(
            when (loadState) {
                "ok" -> "● Map · OSM · CARTO (${tileBitmaps.size} tiles)"
                "none" -> "Map tiles unavailable"
                else -> "Loading map…"
            },
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(NavyDeep.copy(alpha = 0.82f))
                .border(1.dp, GlassLine, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Mint
        )

        if (loadState == "none") {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.95f))
                    .border(1.dp, Color(0xFFB9D6D0), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Map tiles could not load", fontWeight = FontWeight.Bold, color = MapDarkTeal)
                Text("Your position, trail and zones are still shown. " +
                    "Check internet, or download this area once for offline tiles.",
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

        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapControlButton("+", "Zoom in") { zoom = TileLogic.clampZoom(zoom + 1) }
            MapControlButton("−", "Zoom out") { zoom = TileLogic.clampZoom(zoom - 1) }
            MapControlButton("◎", "Centre on me") { retryKey++ }
        }
        Text("Zoom $zoom", modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
            .clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.85f))
            .padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, color = Color(0xFF333333))
    }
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
