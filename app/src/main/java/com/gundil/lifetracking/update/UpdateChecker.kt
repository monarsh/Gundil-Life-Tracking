package com.gundil.lifetracking.update

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class AppRelease(
    val version: SemVer,
    val tag: String,
    val apkUrl: String,
    val apkName: String,
    val sizeBytes: Long,
    val sha256: String?,     // from GitHub asset "digest", if given
    val notes: String,
    val pageUrl: String,
)

/** Finds the newest APK release on GitHub (public API, no token). */
object UpdateChecker {
    const val REPO = "monarsh/Gundil-Life-Tracking"

    /** Parses the GitHub releases JSON; skips drafts and releases without an APK. */
    fun parseReleases(json: String, includePreReleases: Boolean): List<AppRelease> {
        val arr = JSONArray(json)
        val out = mutableListOf<AppRelease>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            if (r.optBoolean("draft")) continue
            if (r.optBoolean("prerelease") && !includePreReleases) continue
            val version = SemVer.parse(r.optString("tag_name")) ?: continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val name = a.optString("name")
                if (!name.endsWith(".apk")) continue
                val digest = a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
                out += AppRelease(version, r.optString("tag_name"), a.optString("browser_download_url"), name,
                    a.optLong("size"), digest, r.optString("body"), r.optString("html_url"))
                break
            }
        }
        return out
    }

    /** Newest release above [current], or null. */
    fun newest(releases: List<AppRelease>, current: SemVer): AppRelease? =
        releases.filter { it.version > current }.maxByOrNull { it.version }

    /** Network call: run on a background dispatcher. */
    fun fetch(includePreReleases: Boolean): List<AppRelease> {
        val conn = URL("https://api.github.com/repos/$REPO/releases?per_page=50").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "GundilLifeTracking-updater")
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        try {
            if (conn.responseCode != 200) error("GitHub answered ${conn.responseCode}")
            return parseReleases(conn.inputStream.bufferedReader().readText(), includePreReleases)
        } finally {
            conn.disconnect()
        }
    }
}
