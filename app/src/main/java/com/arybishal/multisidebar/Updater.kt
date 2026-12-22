package com.arybishal.multisidebar

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * In-app updates from the public GitHub repo arybishal/MultiSidebar.
 *
 * Checks the GitHub Releases "latest" endpoint (public API, no token in
 * the app), shows the new version with the release-notes feature list,
 * downloads the APK in-app with progress and opens the Android install
 * prompt. Every release uses the same package name and signing key, so
 * the update installs over the old app with no uninstall and no data
 * loss (account logins are kept). Android still asks the user to
 * confirm the install — that is normal outside a store.
 */
object Updater {
    private const val LATEST_URL =
        "https://api.github.com/repos/arybishal/MultiSidebar/releases/latest"
    private const val CHECK_THROTTLE_MS = 6 * 60 * 60 * 1000L // 6 hours

    data class Release(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String
    )

    fun currentVersion(ctx: Context): String = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    } catch (e: Exception) {
        "0"
    }

    private fun stateFile(ctx: Context) = File(ctx.filesDir, "update_check.txt")

    /** Background check on launch (throttled) or manual check from Settings. */
    fun check(activity: Activity, manual: Boolean) {
        val ctx = activity.applicationContext
        if (!manual) {
            val last = try {
                stateFile(ctx).readText().substringBefore(":").toLongOrNull() ?: 0L
            } catch (e: Exception) {
                0L
            }
            if (System.currentTimeMillis() - last < CHECK_THROTTLE_MS) return
        }
        if (manual) {
            Toast.makeText(activity, "Checking for updates…", Toast.LENGTH_SHORT).show()
        }
        thread {
            val release = try {
                fetchLatest()
            } catch (e: Exception) {
                null
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (release == null) {
                    if (manual) Toast.makeText(
                        activity,
                        "Could not check for updates. Check your internet and try again.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@runOnUiThread
                }
                val notified = try {
                    stateFile(ctx).readText().substringAfter(":", "")
                } catch (e: Exception) {
                    ""
                }
                try {
                    stateFile(ctx).writeText(
                        "${System.currentTimeMillis()}:${release.version}"
                    )
                } catch (e: Exception) { /* throttle file is best-effort */ }

                val current = currentVersion(ctx)
                when {
                    isNewer(release.version, current) -> {
                        // Background check: only announce each version once.
                        if (manual || notified != release.version) {
                            showUpdateDialog(activity, current, release)
                        }
                    }
                    manual -> Toast.makeText(
                        activity,
                        "You are on the latest version (v$current)",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun fetchLatest(): Release? {
        val conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "MultiSidebar-Android")
        }
        try {
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
            val version = json.optString("tag_name").trim().removePrefix("v")
            if (version.isBlank()) return null
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    return Release(
                        version = version,
                        notes = json.optString("body"),
                        apkUrl = a.optString("browser_download_url"),
                        apkName = name
                    )
                }
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    /** Numeric dotted-version compare: is [candidate] newer than [current]? */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.split(".").map {
            it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0
        }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Release notes as a clean numbered feature list. */
    fun numberedNotes(notes: String): String {
        val lines = notes.lines()
            .map { it.trim().trimStart('#', '-', '*', '•', ' ').replace("**", "") }
            .map { it.replace(Regex("^\\d+[.)]\\s*"), "") }
            .filter { it.isNotBlank() && !it.startsWith("http") }
        if (lines.isEmpty()) return "Improvements and fixes."
        return lines.mapIndexed { i, line -> "${i + 1}. $line" }.joinToString("\n")
    }

    private fun showUpdateDialog(activity: Activity, current: String, release: Release) {
        AlertDialog.Builder(activity)
            .setTitle("Update available: v${release.version}")
            .setMessage(
                "You have v$current.\n\nWhat's new:\n" +
                    numberedNotes(release.notes) +
                    "\n\nThe update installs over this app — no uninstall, " +
                    "your accounts and logins stay as they are."
            )
            .setPositiveButton("Download & install") { _, _ ->
                downloadAndInstall(activity, release)
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun downloadAndInstall(activity: Activity, release: Release) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            AlertDialog.Builder(activity)
                .setTitle("Allow installs from Multi Sidebar")
                .setMessage(
                    "Android needs your permission once so Multi Sidebar can " +
                        "install its own updates. Turn on \"Allow from this " +
                        "source\", come back, and tap Check for updates again."
                )
                .setPositiveButton("Open settings") { _, _ ->
                    try {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}")
                            )
                        )
                    } catch (e: Exception) {
                        Toast.makeText(
                            activity,
                            "Open phone Settings → Apps → Multi Sidebar → " +
                                "Install unknown apps",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        @Suppress("DEPRECATION")
        val progress = ProgressDialog(activity).apply {
            setTitle("Downloading v${release.version}")
            setMessage("Please wait…")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            max = 100
            setCancelable(false)
            show()
        }
        thread {
            try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "MultiSidebar-v${release.version}.apk")
                val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "MultiSidebar-Android")
                }
                try {
                    if (conn.responseCode !in 200..299) {
                        throw IllegalStateException("HTTP ${conn.responseCode}")
                    }
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        out.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                done += read
                                if (total > 0) {
                                    val pct = (done * 100 / total).toInt()
                                    activity.runOnUiThread { progress.progress = pct }
                                }
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                if (out.length() == 0L) throw IllegalStateException("Empty download")
                activity.runOnUiThread {
                    progress.dismiss()
                    install(activity, out)
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    progress.dismiss()
                    Toast.makeText(
                        activity,
                        "Download failed. Check your internet and try again.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun install(activity: Activity, apk: File) {
        try {
            val uri = FileProvider.getUriForFile(
                activity, "${activity.packageName}.fileprovider", apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            activity.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                activity,
                "Could not open the installer. Try again from Settings → " +
                    "Check for updates.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
