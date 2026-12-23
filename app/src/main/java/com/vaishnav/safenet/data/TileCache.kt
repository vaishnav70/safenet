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
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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
class TileCache(private val appContext: Context) {
    private val context get() = appContext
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
                setRequestProperty("User-Agent", "SafeNet-Android/1.7 (women-safety app; in-app map)")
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

    /** Export downloaded tiles as zip pack to share/save in Drive. */
    fun exportPack(): File? {
        val st = status(); if (st.tileCount == 0) return null
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val out = File(dir, "safenet-offline-map.zip")
        ZipOutputStream(out.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("{\"app\":\"SafeNet\",\"tiles\":${st.tileCount},\"bytes\":${st.bytes}}".toByteArray())
            zip.closeEntry()
            root.walkTopDown().filter { it.isFile && it.name.endsWith(".png") }.forEach { f ->
                val rel = f.relativeTo(root).path.replace('\\', '/')
                zip.putNextEntry(ZipEntry("tiles/$rel"))
                f.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
        }
        return out
    }

    /** Import tile pack zip (from Drive/file picker). Validates paths+PNG. */
    fun importPack(input: InputStream): TileCacheStatus {
        var total = 0L
        ZipInputStream(input).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (!e.isDirectory &&
                    com.vaishnav.safenet.domain.DiscreetLogic.isSafeTilePackEntry(e.name) &&
                    total < com.vaishnav.safenet.domain.TileLogic.MAX_CACHE_BYTES) {
                    val bytes = zip.readBytes(); total += bytes.size
                    val isPng = bytes.size > 4 && bytes[0] == 0x89.toByte() &&
                        bytes[1] == 'P'.code.toByte()
                    if (isPng) {
                        val target = File(root, e.name.removePrefix("tiles/"))
                        target.parentFile?.mkdirs(); target.writeBytes(bytes)
                    }
                }
                zip.closeEntry(); e = zip.nextEntry
            }
        }
        return status()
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
                        setRequestProperty("User-Agent", "SafeNet-Android/1.7 (women-safety app; offline area cache)")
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
