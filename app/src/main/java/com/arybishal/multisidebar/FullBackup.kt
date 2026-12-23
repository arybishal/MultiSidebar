package com.arybishal.multisidebar

import android.app.ActivityManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Encrypted FULL backup (v2.2.7): account metadata/settings/prompts/
 * library PLUS each profile's WebView data directory (cookies, local
 * storage, IndexedDB, cache) so import restores logged-in accounts.
 * The file is AES-GCM encrypted with a user-set password (PBKDF2) —
 * plaintext cookies are never written. Password never stored/logged.
 *
 * Honest limits: profile processes are asked to close before copy
 * (killBackgroundProcesses) so cookie/storage DBs are flushed; files
 * that are locked or vanish mid-copy are skipped and counted in the
 * result. Restore replaces profile dirs + accounts.json (gens kept,
 * so each slot maps to its own data dir) and needs an app restart.
 */
object FullBackup {
    data class Result(val profiles: Int, val files: Int,
                      val skipped: Int, val bytes: Long)

    private fun killProfiles(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE)
                as ActivityManager
            am.killBackgroundProcesses(ctx.packageName)
            Thread.sleep(600)
        } catch (e: Exception) { /* best effort flush/close */ }
    }

    /** WebView data dirs under app data root + cache root. */
    private fun webViewDirs(ctx: Context): List<Pair<String, File>> {
        val out = mutableListOf<Pair<String, File>>()
        val dataRoot = ctx.filesDir.parentFile
        dataRoot?.listFiles()?.forEach { f ->
            if (f.isDirectory && f.name.contains("webview", true))
                out.add("data/${f.name}" to f)
        }
        ctx.cacheDir.listFiles()?.forEach { f ->
            if (f.isDirectory && (f.name.contains("webview", true) ||
                    f.name.contains("profile", true)))
                out.add("cache/${f.name}" to f)
        }
        return out
    }

    private fun skipFile(f: File): Boolean {
        val n = f.name
        return n.startsWith("Singleton") || n.endsWith(".lock") ||
            n == "LOCK" || n.contains("Crashpad", true)
    }

    fun export(ctx: Context, password: CharArray, dest: OutputStream): Result {
        killProfiles(ctx)
        val tmp = File(ctx.cacheDir, "full-backup.zip.tmp")
        var files = 0; var skipped = 0
        val dirs = webViewDirs(ctx)
        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { z ->
                val meta = JSONObject().apply {
                    put("app", "MultiSidebar"); put("fullBackupVersion", 1)
                    put("created", System.currentTimeMillis())
                    put("accounts", JSONArray().apply {
                        Store.accounts(ctx).forEach { a ->
                            put(JSONObject().apply {
                                put("slot", a.slot); put("gen", a.gen)
                                put("name", a.name)
                            })
                        }
                    })
                    put("profileDirs", JSONArray().apply {
                        dirs.forEach { put(it.first) }
                    })
                }
                fun entry(name: String, bytes: ByteArray) {
                    z.putNextEntry(ZipEntry(name)); z.write(bytes)
                    z.closeEntry(); files++
                }
                entry("meta.json", meta.toString().toByteArray())
                entry("settings.json", Store.exportJson(ctx).toByteArray())
                val accountsFile = File(ctx.filesDir, "accounts.json")
                if (accountsFile.exists())
                    entry("accounts.json", accountsFile.readBytes())
                for ((prefix, dir) in dirs) {
                    dir.walkTopDown().forEach { f ->
                        if (!f.isFile) return@forEach
                        if (skipFile(f)) { skipped++; return@forEach }
                        try {
                            val rel = f.relativeTo(dir).path
                            z.putNextEntry(ZipEntry("$prefix/$rel"))
                            f.inputStream().use { it.copyTo(z) }
                            z.closeEntry(); files++
                        } catch (e: Exception) { skipped++ }
                    }
                }
            }
            tmp.inputStream().buffered().use { input ->
                FullBackupCrypto.encryptStream(input, dest, password)
            }
            return Result(dirs.size, files, skipped, tmp.length())
        } finally {
            tmp.delete()
        }
    }

    fun import(ctx: Context, password: CharArray, src: InputStream): Result {
        val stage = File(ctx.cacheDir, "full-backup-stage")
        stage.deleteRecursively(); stage.mkdirs()
        val tmp = File(ctx.cacheDir, "full-restore.zip.tmp")
        var files = 0; var skipped = 0
        try {
            src.buffered().use { input ->
                tmp.outputStream().buffered().use { out ->
                    FullBackupCrypto.decryptStream(input, out, password)
                }
            }
            // Unzip to staging with zip-slip guard; validate before touching live data.
            var totalBytes = 0L
            ZipInputStream(tmp.inputStream().buffered()).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    // Security limits vs zip bombs / hostile files.
                    require(files <= 20000) { "Backup has too many files" }
                    require(!e.name.startsWith("/") &&
                        !e.name.contains("\\")) { "Bad backup entry" }
                    if (!e.isDirectory) {
                        val target = File(stage, e.name)
                        require(target.canonicalPath.startsWith(
                            stage.canonicalPath + File.separator)) {
                            "Bad backup entry"
                        }
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = z.read(buf); if (n < 0) break
                                totalBytes += n
                                require(totalBytes <= 2_000_000_000L) {
                                    "Backup too large"
                                }
                                out.write(buf, 0, n)
                            }
                        }
                        files++
                    }
                    e = z.nextEntry
                }
            }
            val metaFile = File(stage, "meta.json")
            require(metaFile.exists()) { "Not a full backup file" }
            val meta = JSONObject(metaFile.readText())
            require(meta.optString("app") == "MultiSidebar" &&
                meta.optInt("fullBackupVersion") == 1) {
                "Not a Multi Sidebar full backup file"
            }
            val profiles = meta.optJSONArray("profileDirs")?.length() ?: 0

            killProfiles(ctx)
            // Replace live WebView dirs with staged ones (same names =>
            // same slot/gen mapping), then accounts.json (gens preserved).
            val dataRoot = ctx.filesDir.parentFile!!
            webViewDirs(ctx).forEach { (prefix, dir) ->
                if (!File(stage, prefix).exists()) dir.deleteRecursively()
            }
            for (rootName in listOf("data", "cache")) {
                val stagedRoot = File(stage, rootName)
                val liveRoot = if (rootName == "data") dataRoot else ctx.cacheDir
                stagedRoot.listFiles()?.forEach { stagedDir ->
                    val liveDir = File(liveRoot, stagedDir.name)
                    liveDir.deleteRecursively()
                    try {
                        stagedDir.copyRecursively(liveDir, overwrite = true)
                    } catch (e: Exception) { skipped++ }
                }
            }
            val stagedAccounts = File(stage, "accounts.json")
            if (stagedAccounts.exists()) {
                val live = File(ctx.filesDir, "accounts.json")
                stagedAccounts.copyTo(live, overwrite = true)
            }
            return Result(profiles, files, skipped, tmp.length())
        } finally {
            tmp.delete(); stage.deleteRecursively()
        }
    }
}
