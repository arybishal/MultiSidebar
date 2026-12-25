package com.arybishal.multisidebar

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Media Library (v3.3.0): everything downloaded in a space lives in
 * Downloads/MultiSidebar and everything uploaded from a space is copied
 * to Downloads/MultiSidebar/Uploads, so both show in the file manager
 * and in Library -> Media. A tiny additive media.json remembers which
 * space a file came from (and records uploads whose copy failed).
 * Prompts data/features are untouched — they live under the Prompts tab.
 */
object Media {
    data class Entry(
        val uri: Uri, val name: String, val mime: String?,
        val size: Long, val dateMs: Long, val kind: String, // downloaded|uploaded
        val path: String, var sourceSpace: String? = null,
        val legacyFile: File? = null
    ) {
        val isVideo get() = mime?.startsWith("video/") == true
        val isImage get() = mime?.startsWith("image/") == true
    }

    private val pool = Executors.newFixedThreadPool(2)
    private val thumbCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val durationCache = mutableMapOf<String, Long>()

    // ---------- source records (media.json, additive) ----------
    private fun recordsFile(ctx: Context) = File(ctx.filesDir, "media.json")

    @Synchronized
    private fun readRecords(ctx: Context): JSONArray = try {
        val f = recordsFile(ctx)
        if (f.exists()) JSONObject(f.readText()).optJSONArray("records")
            ?: JSONArray() else JSONArray()
    } catch (e: Exception) { JSONArray() }

    @Synchronized
    private fun writeRecords(ctx: Context, arr: JSONArray) {
        try {
            // Cap history so media.json stays tiny.
            val capped = if (arr.length() > 500) {
                val out = JSONArray()
                for (i in arr.length() - 500 until arr.length()) out.put(arr.get(i))
                out
            } else arr
            val tmp = File(ctx.filesDir, "media.json.tmp." + android.os.Process.myPid())
            tmp.writeText(JSONObject().put("records", capped).toString())
            if (!tmp.renameTo(recordsFile(ctx))) {
                recordsFile(ctx).writeText(
                    JSONObject().put("records", capped).toString()); tmp.delete()
            }
        } catch (e: Exception) {}
    }

    /** Remember which space a download/upload came from. */
    fun recordSource(ctx: Context, name: String, space: String,
                     kind: String, uri: String? = null,
                     mime: String? = null, size: Long = 0) {
        pool.execute {
            try {
                val arr = readRecords(ctx)
                arr.put(JSONObject().apply {
                    put("name", name); put("space", space); put("kind", kind)
                    put("date", System.currentTimeMillis())
                    uri?.let { put("uri", it) }
                    mime?.let { put("mime", it) }
                    put("size", size)
                })
                writeRecords(ctx, arr)
            } catch (e: Exception) {}
        }
    }

    // ---------- query ----------
    /** All completed MultiSidebar downloads + uploads, newest first.
     *  Call off the UI thread. */
    fun query(ctx: Context): List<Entry> {
        val byKey = LinkedHashMap<String, Entry>()
        // 1) MediaStore Downloads collection (API 29+): the new download
        //    system and upload copies land here.
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val collection = MediaStore.Downloads.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val proj = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.MIME_TYPE,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.DATE_MODIFIED,
                    MediaStore.Downloads.RELATIVE_PATH)
                ctx.contentResolver.query(
                    collection, proj,
                    "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                    arrayOf("Download/MultiSidebar%"), null)?.use { c ->
                    val idI = c.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameI = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    val mimeI = c.getColumnIndex(MediaStore.Downloads.MIME_TYPE)
                    val sizeI = c.getColumnIndex(MediaStore.Downloads.SIZE)
                    val dateI = c.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
                    val pathI = c.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
                    while (c.moveToNext()) {
                        val rel = if (pathI >= 0) c.getString(pathI) ?: "" else ""
                        if (!rel.contains("MultiSidebar")) continue
                        val name = c.getString(nameI) ?: continue
                        val uri = ContentUris.withAppendedId(collection, c.getLong(idI))
                        val kind = if (rel.contains("Uploads")) "uploaded" else "downloaded"
                        val e = Entry(
                            uri, name,
                            if (mimeI >= 0) c.getString(mimeI) else mimeForName(name),
                            if (sizeI >= 0) c.getLong(sizeI) else 0,
                            if (dateI >= 0) c.getLong(dateI) * 1000 else 0,
                            kind, rel.trimEnd('/') + "/" + name)
                        byKey["${e.name}|${e.size}|$kind"] = e
                    }
                }
            } catch (e: Exception) {}
        }
        // 2) Public folder scan (API 28 + fallback/merge, deduped).
        try {
            @Suppress("DEPRECATION")
            val base = File(
                Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "MultiSidebar")
            for ((dir, kind) in listOf(base to "downloaded",
                    File(base, "Uploads") to "uploaded")) {
                dir.listFiles()?.filter { it.isFile }?.forEach { f ->
                    val key = "${f.name}|${f.length()}|$kind"
                    if (key !in byKey) {
                        val uri = try {
                            FileProvider.getUriForFile(ctx,
                                "com.arybishal.multisidebar.fileprovider", f)
                        } catch (e: Exception) { Uri.fromFile(f) }
                        byKey[key] = Entry(uri, f.name, mimeForName(f.name),
                            f.length(), f.lastModified(), kind,
                            "Download/MultiSidebar" +
                                if (kind == "uploaded") "/Uploads/${f.name}"
                                else "/${f.name}",
                            legacyFile = f)
                    }
                }
            }
        } catch (e: Exception) {}
        // 3) Record-only uploads (copy failed / API 28 no permission):
        //    still listed from their original URI.
        try {
            val arr = readRecords(ctx)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uriStr = o.optString("uri"); if (uriStr.isBlank()) continue
                val name = o.optString("name"); if (name.isBlank()) continue
                val kind = o.optString("kind", "uploaded")
                val key = "$name|${o.optLong("size")}|$kind"
                if (key in byKey) {
                    if (byKey[key]?.sourceSpace == null)
                        byKey[key]?.sourceSpace = o.optString("space").ifBlank { null }
                    continue
                }
                // Only surface record-only entries for uploads; download
                // records just annotate the real file above.
                if (kind != "uploaded") continue
                byKey[key] = Entry(Uri.parse(uriStr), name,
                    o.optString("mime").ifBlank { mimeForName(name) },
                    o.optLong("size"), o.optLong("date"), kind,
                    "Recorded upload", o.optString("space").ifBlank { null })
            }
            // Annotate source space by name+kind from records.
            val srcByName = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val space = o.optString("space")
                if (space.isNotBlank())
                    srcByName["${o.optString("name")}|${o.optString("kind")}"] = space
            }
            byKey.values.forEach { e ->
                if (e.sourceSpace == null)
                    e.sourceSpace = srcByName["${e.name}|${e.kind}"]
            }
        } catch (e: Exception) {}
        return byKey.values.sortedByDescending { it.dateMs }
    }

    fun mimeForName(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    // ---------- uploads ----------
    /** After a space file-chooser result is delivered to the WebView,
     *  copy each picked file into Downloads/MultiSidebar/Uploads so it
     *  persists in Library + file manager. Async, never blocks upload;
     *  failures fall back to a media.json record of the original URI. */
    fun recordUploadAsync(ctx: Context, uri: Uri, spaceName: String) {
        val appCtx = ctx.applicationContext
        pool.execute {
            var name = "upload-${System.currentTimeMillis()}"
            var mime: String? = null
            var size = 0L
            try {
                mime = appCtx.contentResolver.getType(uri)
                appCtx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (ni >= 0) c.getString(ni)?.let { name = it }
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
                if (mime == null) mime = mimeForName(name)
                // Already inside our folder: just annotate, no duplicate copy.
                if (uri.toString().contains("MultiSidebar")) {
                    recordSource(appCtx, name, spaceName, "uploaded",
                        uri.toString(), mime, size)
                    return@execute
                }
                // Dedupe: same name+size already in Uploads.
                val existing = query(appCtx).firstOrNull {
                    it.kind == "uploaded" && it.name == name &&
                        (size == 0L || it.size == size)
                }
                if (existing != null) {
                    recordSource(appCtx, name, spaceName, "uploaded",
                        existing.uri.toString(), mime, existing.size)
                    return@execute
                }
                val copied = copyToUploads(appCtx, uri, name, mime)
                if (copied != null) {
                    recordSource(appCtx, name, spaceName, "uploaded",
                        copied.toString(), mime, size)
                } else {
                    // Copy failed (e.g. API 28 without storage permission):
                    // record original URI + metadata so it still lists.
                    recordSource(appCtx, name, spaceName, "uploaded",
                        uri.toString(), mime, size)
                }
            } catch (e: Exception) {
                try {
                    recordSource(appCtx, name, spaceName, "uploaded",
                        uri.toString(), mime, size)
                } catch (e2: Exception) {}
            }
        }
    }

    private fun copyToUploads(ctx: Context, src: Uri, name: String,
                              mime: String?): Uri? {
        val input = ctx.contentResolver.openInputStream(src) ?: return null
        input.use { ins ->
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    mime?.let { put(MediaStore.Downloads.MIME_TYPE, it) }
                    put(MediaStore.Downloads.RELATIVE_PATH,
                        "Download/MultiSidebar/Uploads")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(
                    MediaStore.Downloads.getContentUri(
                        MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return null
                try {
                    val out = ctx.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("no output")
                    out.use { ins.copyTo(it, 256 * 1024) }
                    val done = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    ctx.contentResolver.update(uri, done, null, null)
                    return uri
                } catch (e: Exception) {
                    try { ctx.contentResolver.delete(uri, null, null) }
                    catch (e2: Exception) {}
                    return null
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS),
                    "MultiSidebar/Uploads")
                if (!dir.exists() && !dir.mkdirs()) return null
                var f = File(dir, name); var i = 1
                while (f.exists()) {
                    val base = name.substringBeforeLast('.', name)
                    val ext = name.substringAfterLast('.', "")
                    f = File(dir, if (ext.isBlank()) "$base ($i)" else "$base ($i).$ext")
                    i++
                }
                return try {
                    f.outputStream().use { ins.copyTo(it, 256 * 1024) }
                    MediaScannerConnection.scanFile(ctx,
                        arrayOf(f.absolutePath), arrayOf(mime), null)
                    try {
                        FileProvider.getUriForFile(ctx,
                            "com.arybishal.multisidebar.fileprovider", f)
                    } catch (e: Exception) { Uri.fromFile(f) }
                } catch (e: Exception) {
                    try { f.delete() } catch (e2: Exception) {}
                    null
                }
            }
        }
    }

    // ---------- thumbnails ----------
    /** Async downscaled thumbnail (image decode / video frame) with an
     *  8 MB memory cache; callback on main thread with duration for
     *  videos. Fallback icon is the caller's job when bitmap is null. */
    fun thumbnail(ctx: Context, e: Entry,
                  cb: (Bitmap?, Long?) -> Unit) {
        val key = e.uri.toString()
        thumbCache.get(key)?.let { cb(it, durationCache[key]); return }
        val appCtx = ctx.applicationContext
        pool.execute {
            var bmp: Bitmap? = null
            var duration: Long? = durationCache[key]
            try {
                when {
                    e.isImage -> {
                        val opts = BitmapFactory.Options()
                            .apply { inJustDecodeBounds = true }
                        appCtx.contentResolver.openInputStream(e.uri)?.use {
                            BitmapFactory.decodeStream(it, null, opts)
                        }
                        var sample = 1
                        while (opts.outWidth / sample > 360 ||
                               opts.outHeight / sample > 360) sample *= 2
                        val o2 = BitmapFactory.Options()
                            .apply { inSampleSize = sample }
                        bmp = appCtx.contentResolver.openInputStream(e.uri)?.use {
                            BitmapFactory.decodeStream(it, null, o2)
                        }
                    }
                    e.isVideo -> {
                        if (Build.VERSION.SDK_INT >= 29) {
                            bmp = try {
                                appCtx.contentResolver.loadThumbnail(
                                    e.uri, Size(360, 360), null)
                            } catch (ex: Exception) { null }
                        }
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(appCtx, e.uri)
                            duration = retriever.extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull()
                            if (bmp == null)
                                bmp = retriever.getFrameAtTime(
                                    0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        } catch (ex: Exception) {
                        } finally {
                            try { retriever.release() } catch (ex: Exception) {}
                        }
                        duration?.let { synchronized(durationCache) {
                            durationCache[key] = it } }
                    }
                }
            } catch (ex: Exception) {}
            bmp?.let { thumbCache.put(key, it) }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                cb(bmp, duration)
            }
        }
    }

    // ---------- delete ----------
    sealed class DeleteResult {
        object Deleted : DeleteResult()
        class NeedsConsent(val sender: IntentSender) : DeleteResult()
        class Failed(val reason: String) : DeleteResult()
    }

    fun delete(ctx: Context, e: Entry): DeleteResult {
        // Legacy own file: delete directly.
        e.legacyFile?.let { f ->
            val ok = try { f.delete() } catch (ex: Exception) { false }
            if (ok) {
                MediaScannerConnection.scanFile(ctx,
                    arrayOf(f.absolutePath), arrayOf(e.mime), null)
                removeRecord(ctx, e)
                return DeleteResult.Deleted
            }
        }
        return try {
            val rows = ctx.contentResolver.delete(e.uri, null, null)
            if (rows > 0) {
                removeRecord(ctx, e); DeleteResult.Deleted
            } else {
                // Record-only entry whose file is elsewhere/gone: drop
                // the Library record so it stops listing.
                removeRecord(ctx, e); DeleteResult.Deleted
            }
        } catch (ex: RecoverableSecurityException) {
            if (Build.VERSION.SDK_INT >= 29)
                DeleteResult.NeedsConsent(ex.userAction.actionIntent.intentSender)
            else DeleteResult.Failed(ex.message ?: "delete refused")
        } catch (ex: Exception) {
            DeleteResult.Failed(ex.message ?: "delete failed")
        }
    }

    @Synchronized
    private fun removeRecord(ctx: Context, e: Entry) {
        try {
            val arr = readRecords(ctx); val out = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("name") == e.name &&
                    o.optString("kind") == e.kind) continue
                out.put(o)
            }
            writeRecords(ctx, out)
        } catch (ex: Exception) {}
        thumbCache.remove(e.uri.toString())
    }

    fun formatSize(bytes: Long): String = when {
        bytes <= 0 -> "—"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        bytes < 1024L * 1024 * 1024 ->
            String.format("%.1f MB", bytes / 1048576.0)
        else -> String.format("%.2f GB", bytes / 1073741824.0)
    }

    fun formatDuration(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600,
            (s % 3600) / 60, s % 60)
        else String.format("%d:%02d", s / 60, s % 60)
    }
}
