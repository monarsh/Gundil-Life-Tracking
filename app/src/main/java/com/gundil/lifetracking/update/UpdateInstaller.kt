package com.gundil.lifetracking.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Downloads a release APK, checks its SHA-256, and opens the Android installer. */
object UpdateInstaller {
    private fun dir(context: Context) = File(context.cacheDir, "updates").apply { mkdirs() }

    /** Blocking download; call on Dispatchers.IO. [progress] gets 0..1. Returns the verified file. */
    fun download(context: Context, release: AppRelease, progress: (Float) -> Unit): File {
        dir(context).listFiles()?.forEach { it.delete() }   // keep only one update file
        val file = File(dir(context), release.apkName)
        val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        val md = MessageDigest.getInstance("SHA-256")
        try {
            if (conn.responseCode != 200) error("Download failed: HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.sizeBytes
            var done = 0L
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); md.update(buf, 0, n)
                        done += n
                        if (total > 0) progress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256 != null && !hash.equals(release.sha256, ignoreCase = true)) {
            file.delete()
            error("Checksum mismatch. The download is damaged or changed. Nothing installed.")
        }
        return file
    }

    /** Android 8+: the user must allow this app to install apps once. */
    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Opens the system installer. Android checks that the APK has the same signing key. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
