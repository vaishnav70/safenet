package com.vaishnav.safenet.data

import com.vaishnav.safenet.domain.AppVersion
import com.vaishnav.safenet.domain.UpdateInfo
import com.vaishnav.safenet.domain.UpdateLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches version.json from GitHub (raw). Returns null on any failure —
 * an update check must never block or break the app, especially not in an
 * emergency. Only https://raw.githubusercontent.com is contacted.
 */
object UpdateChecker {
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(AppVersion.VERSION_JSON_URL).openConnection()
                as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "SafeNet-Android/${AppVersion.VERSION_NAME}")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != 200) {
                conn.disconnect()
                return@withContext null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            UpdateLogic.parseVersionJson(body)
        } catch (e: Exception) {
            null
        }
    }
}
