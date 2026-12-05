// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.core.Versions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-updates from GitHub releases, or from HQ's own APK (handy on a hotspot with no internet).
 * Only APKs signed with the same key as the installed app can update it; Android enforces that.
 */
object Updater {
    const val REPO = "amruthwo/RoadTripHero"
    const val RELEASES_URL = "https://github.com/$REPO/releases"

    data class Release(val version: String, val notes: String, val apkUrl: String, val pageUrl: String)

    @Serializable private data class GhAsset(val name: String, val browser_download_url: String)
    @Serializable private data class GhRelease(
        val tag_name: String, val body: String? = null, val html_url: String,
        val draft: Boolean = false, val prerelease: Boolean = false, val assets: List<GhAsset> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** Returns the latest release if it is newer than this build, else null. Throws on network errors. */
    suspend fun checkGitHub(): Release? = withContext(Dispatchers.IO) {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "RoadTripHero-Updater")
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode == 404) return@withContext null // no releases yet
            val rel = json.decodeFromString(GhRelease.serializer(), conn.inputStream.bufferedReader().readText())
            val apk = rel.assets.firstOrNull { it.name.endsWith(".apk") && !it.name.contains("debug") }
                ?: return@withContext null
            if (!Versions.isNewer(rel.tag_name, BuildConfig.VERSION_NAME)) return@withContext null
            Release(rel.tag_name.removePrefix("v"), rel.body.orEmpty(), apk.browser_download_url, rel.html_url)
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads an APK into the cache, reporting progress 0..1. */
    suspend fun download(context: Context, url: String, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "RoadTripHero-update.apk")
        // Follow redirects by hand: GitHub sends release downloads to another host, which
        // HttpURLConnection won't follow on every Android version.
        var current = URL(url)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = current.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "RoadTripHero-Updater")
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            val code = conn.responseCode
            if (code !in 300..399) break
            val loc = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            if (++hops > 5) error("Download failed: too many redirects")
            current = URL(current, loc)
        }
        try {
            if (conn.responseCode !in 200..299) error("Download failed: HTTP ${conn.responseCode}")
            val total = conn.contentLength.toLong()
            conn.inputStream.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        out
    }

    /** True if the system will let us launch the installer (Android 8+ asks the user once). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
