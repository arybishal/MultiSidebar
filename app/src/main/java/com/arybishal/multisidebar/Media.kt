package com.arybishal.multisidebar

import android.app.DownloadManager
import android.app.RecoverableSecurityException
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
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
        val legacyFile: File? = null, var downloadId: Long? = null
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

    /** Remember which space a download/upload came from. The app's own
     *  media.json index is authoritative for Library (v3.3.1): completed
     *  downloads/uploads are recorded WITH their uri so they list even
     *  when MediaStore/scoped-storage queries cannot see the file. */
    fun recordSource(ctx: Context, name: String, space: String,
                     kind: String, uri: String? = null,
                     mime: String? = null, size: Long = 0,
                     downloadId: Long? = null) {
        val appCtx = ctx.applicationContext
        pool.execute {
            synchronized(this) {
                try {
                    val arr = readRecords(appCtx)
                    arr.put(JSONObject().apply {
                        put("name", name); put("space", space); put("kind", kind)
                        put("date", System.currentTimeMillis())
                        uri?.let { put("uri", it) }
                        mime?.let { put("mime", it) }
                        put("size", size)
                        downloadId?.let { put("downloadId", it) }
                    })
                    writeRecords(appCtx, arr)
                } catch (e: Exception) {}
            }
        }
    }

    /** At DownloadManager enqueue: remember id+space as pending, so the
     *  completion receiver (or the DM backfill in query) can record the
     *  finished file with its uri even if this process dies meanwhile. */
    fun recordPendingDownload(ctx: Context, downloadId: Long, name: String,
                              space: String, mime: String?) {
        val appCtx = ctx.applicationContext
        pool.execute {
            synchronized(this) {
                try {
                    val arr = readRecords(appCtx)
                    arr.put(JSONObject().apply {
                        put("name", name); put("space", space)
                        put("kind", "downloaded")
                        put("date", System.currentTimeMillis())
                        mime?.let { put("mime", it) }
                        put("size", 0); put("downloadId", downloadId)
                        put("pending", true)
                        put("path", "Download/MultiSidebar/$name")
                    })
                    writeRecords(appCtx, arr)
                } catch (e: Exception) {}
            }
        }
    }

    /** ACTION_DOWNLOAD_COMPLETE: resolve the finished DM download and
     *  record it WITH uri/name/mime/size/space, replacing its pending
     *  record. Safe to call for ids that are not ours / not successful. */
    fun recordDownloadComplete(ctx: Context, downloadId: Long) {
        val appCtx = ctx.applicationContext
        pool.execute {
            try {
                val e = dmEntry(appCtx, downloadId) ?: return@execute
                synchronized(this) {
                    val arr = readRecords(appCtx)
                    var space: String? = null
                    val out = JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        if (o.optLong("downloadId", -1) == downloadId) {
                            if (space == null)
                                space = o.optString("space").ifBlank { null }
                            continue // replaced by completed record below
                        }
                        out.put(o)
                    }
                    out.put(JSONObject().apply {
                        put("name", e.name)
                        put("space", space ?: e.sourceSpace ?: "Space")
                        put("kind", "downloaded")
                        put("date", if (e.dateMs > 0) e.dateMs
                            else System.currentTimeMillis())
                        put("uri", e.uri.toString())
                        e.mime?.let { put("mime", it) }
                        put("size", e.size); put("downloadId", downloadId)
                        put("path", e.path)
                    })
                    writeRecords(appCtx, out)
                }
            } catch (ex: Exception) {}
        }
    }

    /** Receiver for DM completion; register in Main + Profile activities.
     *  System broadcast: RECEIVER_EXPORTED on API 33+ (target 35). */
    fun downloadCompleteReceiver(): BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val id = intent.getLongExtra(
                    DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                if (id >= 0) recordDownloadComplete(context, id)
            }
        }

    fun registerDownloadReceiver(ctx: Context): BroadcastReceiver? = try {
        val r = downloadCompleteReceiver()
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33)
            ctx.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag")
            ctx.registerReceiver(r, filter)
        r
    } catch (e: Exception) { null }

    /** One successful DM download as an Entry, or null when it is not a
     *  completed MultiSidebar download. DM only returns this app's own
     *  downloads, so no broad media permission is involved. */
    private fun dmEntry(ctx: Context, onlyId: Long? = null): Entry? =
        dmEntries(ctx, onlyId).firstOrNull()

    private fun dmEntries(ctx: Context, onlyId: Long? = null): List<Entry> {
        val out = mutableListOf<Entry>()
        try {
            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE)
                as DownloadManager
            val q = DownloadManager.Query()
                .setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL)
            if (onlyId != null) q.setFilterById(onlyId)
            dm.query(q)?.use { c ->
                val idI = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleI = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val fileI = c.getColumnIndex(
                    DownloadManager.COLUMN_LOCAL_FILENAME)
                val uriI = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val mimeI = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                val sizeI = c.getColumnIndex(
                    DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val dateI = c.getColumnIndex(
                    DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                while (c.moveToNext()) {
                    val localName = if (fileI >= 0) c.getString(fileI) else null
                    val localUri = if (uriI >= 0) c.getString(uriI) else null
                    val probe = (localName ?: "") + " " + (localUri ?: "")
                    // Only our dedicated folder (also matches the
                    // already-downloaded v3.3.0 file: backfill).
                    if (!probe.contains("/Download/MultiSidebar/") &&
                        !probe.contains("Download%2FMultiSidebar") &&
                        !probe.contains("/MultiSidebar/")) continue
                    val id = if (idI >= 0) c.getLong(idI) else -1
                    val name = localName?.substringAfterLast('/')
                        ?.takeIf { it.isNotBlank() }
                        ?: (if (titleI >= 0) c.getString(titleI) else null)
                        ?: continue
                    val mime = (if (mimeI >= 0) c.getString(mimeI) else null)
                        ?.takeIf { it.isNotBlank() } ?: mimeForName(name)
                    val size = if (sizeI >= 0) c.getLong(sizeI) else 0
                    val date = if (dateI >= 0) c.getLong(dateI) else 0
                    // Prefer DM's content uri (readable by this app);
                    // fall back to the local file uri + FileProvider.
                    var uri: Uri? = null
                    var legacy: File? = null
                    if (id >= 0) uri = try { dm.getUriForDownloadedFile(id) }
                                      catch (e: Exception) { null }
                    if (uri == null && !localUri.isNullOrBlank())
                        uri = try { Uri.parse(localUri) }
                              catch (e: Exception) { null }
                    val filePath = localName?.takeIf { it.startsWith("/") }
                        ?: uri?.takeIf { it.scheme == "file" }?.path
                    if (filePath != null) {
                        legacy = File(filePath)
                        if (uri == null || uri.scheme == "file") {
                            uri = try {
                                FileProvider.getUriForFile(ctx,
                                    "com.arybishal.multisidebar.fileprovider",
                                    legacy)
                            } catch (e: Exception) { uri ?: Uri.fromFile(legacy) }
                        }
                    }
                    if (uri == null) continue
                    out.add(Entry(uri, name, mime, size, date, "downloaded",
                        "Download/MultiSidebar/$name",
                        legacyFile = legacy,
                        downloadId = if (id >= 0) id else null))
                }
            }
        } catch (e: Exception) {}
        return out
    }

    // ---------- query ----------
    /** All completed MultiSidebar downloads + uploads, newest first.
     *  Call off the UI thread. v3.3.1: the app's own index is
     *  authoritative — DownloadManager backfill + media.json records
     *  WITH uri surface files that MediaStore/scoped-storage queries
     *  cannot see (DM downloads are owned by the download provider).
     *  No broad READ_MEDIA permission is requested. */
    fun query(ctx: Context): List<Entry> {
        val byKey = LinkedHashMap<String, Entry>()
        val seenUris = mutableSetOf<String>()
        fun keyOf(name: String, size: Long, kind: String) =
            if (size > 0) "$name|$size|$kind" else "$name|0|$kind"
        fun add(e: Entry) {
            val uriStr = e.uri.toString()
            val key = keyOf(e.name, e.size, e.kind)
            // Zero-size records match a sized entry by name+kind.
            val altKey = byKey.keys.firstOrNull {
                it.startsWith("${e.name}|") && it.endsWith("|${e.kind}")
            }
            val existing = byKey[key] ?: altKey?.let { byKey[it] }
            if (existing != null || uriStr in seenUris) {
                val target = existing ?: byKey.values.firstOrNull {
                    it.uri.toString() == uriStr
                }
                if (target != null) {
                    if (target.sourceSpace == null)
                        target.sourceSpace = e.sourceSpace
                    if (target.downloadId == null)
                        target.downloadId = e.downloadId
                }
                return
            }
            seenUris.add(uriStr)
            byKey[key] = e
        }
        // 1) MediaStore collections (API 29+): Downloads plus the
        //    Files/Images/Video/Audio indexes, where scanned media in
        //    Download/MultiSidebar may actually be registered.
        if (Build.VERSION.SDK_INT >= 29) {
            val collections = listOf(
                MediaStore.Downloads.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaStore.Files.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaStore.Images.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaStore.Video.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaStore.Audio.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY))
            for (collection in collections) {
                try {
                    val proj = arrayOf(
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.MIME_TYPE,
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.MediaColumns.DATE_MODIFIED,
                        MediaStore.MediaColumns.RELATIVE_PATH)
                    ctx.contentResolver.query(
                        collection, proj,
                        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf("Download/MultiSidebar%"), null)?.use { c ->
                        val idI = c.getColumnIndexOrThrow(
                            MediaStore.MediaColumns._ID)
                        val nameI = c.getColumnIndexOrThrow(
                            MediaStore.MediaColumns.DISPLAY_NAME)
                        val mimeI = c.getColumnIndex(
                            MediaStore.MediaColumns.MIME_TYPE)
                        val sizeI = c.getColumnIndex(
                            MediaStore.MediaColumns.SIZE)
                        val dateI = c.getColumnIndex(
                            MediaStore.MediaColumns.DATE_MODIFIED)
                        val pathI = c.getColumnIndex(
                            MediaStore.MediaColumns.RELATIVE_PATH)
                        while (c.moveToNext()) {
                            val rel = if (pathI >= 0)
                                c.getString(pathI) ?: "" else ""
                            if (!rel.contains("MultiSidebar")) continue
                            val name = c.getString(nameI) ?: continue
                            val uri = ContentUris.withAppendedId(
                                collection, c.getLong(idI))
                            val kind = if (rel.contains("Uploads"))
                                "uploaded" else "downloaded"
                            add(Entry(
                                uri, name,
                                if (mimeI >= 0) c.getString(mimeI)
                                    ?: mimeForName(name)
                                else mimeForName(name),
                                if (sizeI >= 0) c.getLong(sizeI) else 0,
                                if (dateI >= 0) c.getLong(dateI) * 1000 else 0,
                                kind, rel.trimEnd('/') + "/" + name))
                        }
                    }
                } catch (e: Exception) {}
            }
        }
        // 2) DownloadManager backfill: every successful download this
        //    app enqueued into Downloads/MultiSidebar — including the
        //    file downloaded under v3.3.0, no re-download needed.
        val dmFound = dmEntries(ctx)
        dmFound.forEach { add(it) }
        // Persist backfilled downloads into media.json (once) so the
        // index stays authoritative even if DM history is cleared.
        try {
            synchronized(this) {
                val arr = readRecords(ctx)
                val knownIds = mutableSetOf<Long>()
                val knownNames = mutableSetOf<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.has("downloadId"))
                        knownIds.add(o.optLong("downloadId"))
                    if (o.optString("uri").isNotBlank())
                        knownNames.add(
                            "${o.optString("name")}|${o.optLong("size")}")
                }
                var changed = false
                for (e in dmFound) {
                    val id = e.downloadId
                    if ((id != null && id in knownIds) ||
                        "${e.name}|${e.size}" in knownNames) continue
                    arr.put(JSONObject().apply {
                        put("name", e.name)
                        put("space", e.sourceSpace ?: "Space")
                        put("kind", "downloaded")
                        put("date", if (e.dateMs > 0) e.dateMs
                            else System.currentTimeMillis())
                        put("uri", e.uri.toString())
                        e.mime?.let { put("mime", it) }
                        put("size", e.size)
                        id?.let { put("downloadId", it) }
                        put("path", e.path)
                    })
                    changed = true
                }
                if (changed) writeRecords(ctx, arr)
            }
        } catch (e: Exception) {}
        // 3) Public folder scan (API 28 + fallback/merge, deduped).
        try {
            @Suppress("DEPRECATION")
            val base = File(
                Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "MultiSidebar")
            for ((dir, kind) in listOf(base to "downloaded",
                    File(base, "Uploads") to "uploaded")) {
                dir.listFiles()?.filter { it.isFile }?.forEach { f ->
                    val uri = try {
                        FileProvider.getUriForFile(ctx,
                            "com.arybishal.multisidebar.fileprovider", f)
                    } catch (e: Exception) { Uri.fromFile(f) }
                    add(Entry(uri, f.name, mimeForName(f.name),
                        f.length(), f.lastModified(), kind,
                        "Download/MultiSidebar" +
                            if (kind == "uploaded") "/Uploads/${f.name}"
                            else "/${f.name}",
                        legacyFile = f))
                }
            }
        } catch (e: Exception) {}
        // 4) media.json records WITH uri — downloads AND uploads.
        //    This is the authoritative index: a completed blob/DM
        //    download or an upload copy lists here even when every
        //    MediaStore query above missed it. Pending DM records are
        //    skipped until completion/backfill confirms the file.
        try {
            val arr = readRecords(ctx)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name"); if (name.isBlank()) continue
                val kind = o.optString("kind", "uploaded")
                val space = o.optString("space").ifBlank { null }
                if (o.optBoolean("pending")) {
                    // Annotate the DM-backfilled entry, never surface
                    // a phantom for a download still running/failed.
                    byKey.values.firstOrNull {
                        it.downloadId != null &&
                            it.downloadId == o.optLong("downloadId", -1)
                    }?.let { if (it.sourceSpace == null) it.sourceSpace = space }
                    continue
                }
                val uriStr = o.optString("uri")
                if (uriStr.isBlank()) {
                    // Old v3.3.0 annotation-only record: source only.
                    byKey.values.firstOrNull {
                        it.name == name && it.kind == kind
                    }?.let { if (it.sourceSpace == null) it.sourceSpace = space }
                    continue
                }
                add(Entry(Uri.parse(uriStr), name,
                    o.optString("mime").ifBlank { mimeForName(name) },
                    o.optLong("size"), o.optLong("date"), kind,
                    o.optString("path").ifBlank {
                        if (kind == "uploaded")
                            "Download/MultiSidebar/Uploads/$name"
                        else "Download/MultiSidebar/$name"
                    }, space,
                    downloadId = if (o.has("downloadId"))
                        o.optLong("downloadId") else null))
            }
            // Annotate source space by name+kind from any record.
            val srcByName = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val space = o.optString("space")
                if (space.isNotBlank())
                    srcByName["${o.optString("name")}|${o.optString("kind")}"] =
                        space
            }
            byKey.values.forEach { e ->
                if (e.sourceSpace == null)
                    e.sourceSpace = srcByName["${e.name}|${e.kind}"]
            }
        } catch (e: Exception) {}
        return byKey.values.sortedByDescending { it.dateMs }
    }

    /** Uri safe to hand to other apps: file:// becomes FileProvider
     *  content:// (external-path Download/MultiSidebar is declared). */
    fun shareableUri(ctx: Context, e: Entry): Uri {
        if (e.uri.scheme != "file") return e.uri
        val f = e.legacyFile ?: e.uri.path?.let { File(it) } ?: return e.uri
        return try {
            FileProvider.getUriForFile(ctx,
                "com.arybishal.multisidebar.fileprovider", f)
        } catch (ex: Exception) { e.uri }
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
        // DownloadManager-owned file: remove via DM (deletes the file
        // in Downloads/MultiSidebar plus its DM history entry).
        e.downloadId?.let { id ->
            try {
                val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE)
                    as DownloadManager
                if (dm.remove(id) > 0) {
                    removeRecord(ctx, e)
                    return DeleteResult.Deleted
                }
            } catch (ex: Exception) {}
        }
        // file:// entry without a legacy File handle.
        if (e.legacyFile == null && e.uri.scheme == "file") {
            val f = e.uri.path?.let { File(it) }
            if (f != null && try { f.delete() } catch (ex: Exception) { false }) {
                MediaScannerConnection.scanFile(ctx,
                    arrayOf(f.absolutePath), arrayOf(e.mime), null)
                removeRecord(ctx, e)
                return DeleteResult.Deleted
            }
        }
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
                if (e.downloadId != null && o.has("downloadId") &&
                    o.optLong("downloadId") == e.downloadId) continue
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
