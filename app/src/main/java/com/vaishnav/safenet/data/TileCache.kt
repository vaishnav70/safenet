package com.vaishnav.safenet.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.vaishnav.safenet.domain.TileCoord
import com.vaishnav.safenet.domain.TileLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class TileCacheStatus(val tileCount: Int, val bytes: Long) {
    val megabytes: Double get() = bytes / (1024.0 * 1024.0)
}

data class TileDownloadResult(
    val downloaded: Int,
    val alreadyCached: Int,
    val failed: Int,
    val status: TileCacheStatus,
    val message: String
)

/**
 * Offline OpenStreetMap tile cache in the app cache dir.
 *
 * Deliberately small and user-initiated only: one neighbourhood around the
 * current location, zooms 14–16, at most [TileLogic.MAX_TILES_PER_DOWNLOAD]
 * tiles and [TileLogic.MAX_CACHE_BYTES] total, with a proper User-Agent.
 * That keeps us inside the OSM tile usage policy — this is not bulk
 * downloading. Cached tiles are drawn by the native map in
 * [com.vaishnav.safenet.ui.SafeNetMap]; Android may clear the cache dir
 * under storage pressure, so the UI always shows the real status.
 */
class TileCache(context: Context) {
    private val root = File(context.cacheDir, "osm_tiles")

    fun fileFor(tile: TileCoord): File = File(root, tile.relativePath)

    fun cachedFile(tile: TileCoord): File? =
        fileFor(tile).takeIf { it.exists() && it.length() > 0 }

    fun status(): TileCacheStatus {
        var count = 0
        var bytes = 0L
        root.walkTopDown().forEach { f ->
            if (f.isFile && f.name.endsWith(".png")) { count++; bytes += f.length() }
        }
        return TileCacheStatus(count, bytes)
    }

    /** Native map tile: cached file first, else download+cache. Never throws. */
    suspend fun loadTileBitmap(tile: TileCoord): Bitmap? = withContext(Dispatchers.IO) {
        try {
            cachedFile(tile)?.let { BitmapFactory.decodeFile(it.absolutePath) }?.let { return@withContext it }
            val conn = (URL(tile.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000; readTimeout = 10_000
                setRequestProperty("User-Agent", "SafeNet-Android/1.6 (women-safety app; in-app map)")
            }
            if (conn.responseCode != 200) { conn.disconnect(); return@withContext null }
            val bytes = conn.inputStream.use { it.readBytes() }; conn.disconnect()
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
            runCatching {
                val target = fileFor(tile); target.parentFile?.mkdirs()
                if (status().bytes < TileLogic.MAX_CACHE_BYTES) target.writeBytes(bytes)
            }
            bmp
        } catch (e: Exception) { null }
    }

    fun clear(): TileCacheStatus {
        root.deleteRecursively()
        return status()
    }

    /** Download the current area (called only from an explicit UI tap). */
    suspend fun downloadCurrentArea(
        lat: Double, lng: Double,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): TileDownloadResult =
        withContext(Dispatchers.IO) {
            val tiles = TileLogic.tilesForArea(lat, lng)
            var downloaded = 0
            var already = 0
            var failed = 0
            for ((index, tile) in tiles.withIndex()) {
                onProgress?.invoke(index, tiles.size)
                if (cachedFile(tile) != null) { already++; continue }
                if (status().bytes >= TileLogic.MAX_CACHE_BYTES) {
                    failed += tiles.size - downloaded - already - failed
                    break
                }
                try {
                    val conn = (URL(tile.url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 15_000
                        // OSM tile policy: identify the app, no spoofed browser UA.
                        setRequestProperty("User-Agent", "SafeNet-Android/1.6 (women-safety app; offline area cache)")
                    }
                    if (conn.responseCode != 200) {
                        failed++
                    } else conn.inputStream.use { input ->
                        val target = fileFor(tile)
                        target.parentFile?.mkdirs()
                        val tmp = File(target.parentFile, target.name + ".tmp")
                        tmp.outputStream().use { input.copyTo(it) }
                        // Validate PNG magic so an error page is never
                        // cached as a "tile" that renders blank offline.
                        val head = ByteArray(4)
                        val isPng = tmp.inputStream().use { it.read(head) == 4 } &&
                            head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte()
                        if (isPng && tmp.length() > 0 && tmp.renameTo(target)) downloaded++
                        else { tmp.delete(); failed++ }
                    }
                    conn.disconnect()
                } catch (e: Exception) {
                    failed++
                }
            }
            val st = status()
            TileDownloadResult(
                downloaded, already, failed, st,
                when {
                    failed == 0 -> "Offline map ready: ${st.tileCount} tiles " +
                        "(${"%.1f".format(st.megabytes)} MB) around you, zooms 14–16."
                    downloaded + already > 0 -> "Partly downloaded: $downloaded new, " +
                        "$already already cached, $failed failed (network?). " +
                        "${st.tileCount} tiles cached."
                    else -> "Download failed — check internet and try again. " +
                        "The map still works online."
                }
            )
        }
}
