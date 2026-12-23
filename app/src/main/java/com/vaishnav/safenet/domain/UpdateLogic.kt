package com.vaishnav.safenet.domain

/**
 * In-app update check (sideload / GitHub distribution).
 *
 * The app fetches version.json from the GitHub repo; if its versionCode is
 * newer than [AppVersion.VERSION_CODE], the user sees the changelog and a
 * Download button. Keep [AppVersion] in sync with app/build.gradle.kts
 * (versionCode / versionName) and with version.json at the repo root on
 * every release. Production Play Store builds should switch to Play
 * In-App Updates instead (see README).
 */
object AppVersion {
    const val VERSION_CODE = 14
    const val VERSION_NAME = "1.9.0"
    const val VERSION_JSON_URL =
        "https://raw.githubusercontent.com/vaishnav70/safenet/main/version.json"
    const val RELEASES_URL = "https://github.com/vaishnav70/safenet/releases"
}

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelog: String
) {
    val isNewerThanCurrent: Boolean get() = versionCode > AppVersion.VERSION_CODE

    /** Direct APK link when published, else the GitHub releases page. */
    val downloadUrl: String get() = apkUrl.ifBlank { AppVersion.RELEASES_URL }
}

object UpdateLogic {
    /** Minimal, dependency-free parse of version.json (unit-testable). */
    fun parseVersionJson(json: String): UpdateInfo? {
        val code = Regex(""""versionCode"\s*:\s*(\d+)""").find(json)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        fun stringField(name: String): String =
            Regex(""""$name"\s*:\s*"((?:\\.|[^"\\])*)"""").find(json)
                ?.groupValues?.get(1)
                ?.replace("\\n", "\n")?.replace("\\\"", "\"")?.replace("\\\\", "\\")
                ?: ""
        return UpdateInfo(
            versionCode = code,
            versionName = stringField("versionName").ifBlank { code.toString() },
            apkUrl = stringField("apkUrl").trim(),
            changelog = stringField("changelog")
        )
    }
}

/** Appearance choice persisted in LocalStore ("system" default). */
object ThemeModeLogic {
    val MODES = listOf("light", "dark", "system")
    fun normalize(mode: String?): String =
        mode?.lowercase()?.takeIf { it in MODES } ?: "system"
    /** True = dark UI. System follows the phone setting. */
    fun isDark(mode: String?, systemDark: Boolean): Boolean =
        when (normalize(mode)) {
            "light" -> false
            "dark" -> true
            else -> systemDark
        }
}
