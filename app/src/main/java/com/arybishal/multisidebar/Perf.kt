package com.arybishal.multisidebar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.provider.Settings
import android.webkit.WebView
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Performance helpers (v3.3.0): reduced-motion check, animation budget,
 * and capped privacy-aware space snapshots for the instant switch screen.
 * Snapshots are downscaled JPEGs in filesDir/snapshots, keyed by
 * slot+generation so a re-added slot never shows a removed account's page.
 * Never captured or shown while app lock is enabled.
 */
fun reducedMotion(ctx: Context): Boolean = try {
    Settings.Global.getFloat(ctx.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
        Store.memoryMode(ctx) == "Low"
} catch (e: Exception) { false }

/** Animation duration honouring reduced-motion / Low memory mode. */
fun animMs(ctx: Context, normalMs: Long): Long =
    if (reducedMotion(ctx)) 0L else normalMs.coerceIn(0L, 300L)

object Snapshot {
    private val pool = Executors.newSingleThreadExecutor()
    // QA fix: delete/clearAll bump this epoch; an async capture write
    // that started before a delete/lock/remove must not recreate the
    // snapshot afterwards.
    @Volatile private var epoch = 0L
    private const val MAX_W = 360
    private const val MAX_H = 640

    private fun dir(ctx: Context) = File(ctx.filesDir, "snapshots")
    fun file(ctx: Context, slot: Int, gen: Int) =
        File(dir(ctx), "slot${slot}_g$gen.jpg")

    private fun capBytes(ctx: Context): Long =
        if (Store.memoryMode(ctx) == "Low") 1024L * 1024 else 4L * 1024 * 1024

    /**
     * Capture a small snapshot of [wv]. Drawing happens on the calling
     * (UI) thread into a <=360px bitmap; JPEG compression, file write and
     * cache pruning run on a background thread. No-op when app lock is on
     * (privacy) — and any older snapshot is deleted in that case.
     */
    fun capture(ctx: Context, slot: Int, gen: Int, wv: WebView) {
        try {
            if (AppLock.enabled(ctx)) { delete(ctx, slot, gen); return }
            val vw = wv.width; val vh = wv.height
            if (vw <= 0 || vh <= 0) return
            val scale = MAX_W.toFloat() / vw
            val bh = (vh * scale).toInt().coerceIn(1, MAX_H)
            val bmp = Bitmap.createBitmap(MAX_W, bh, Bitmap.Config.RGB_565)
            val canvas = Canvas(bmp)
            canvas.scale(scale, scale)
            wv.draw(canvas)
            val appCtx = ctx.applicationContext
            val startEpoch = epoch
            pool.execute {
                try {
                    // Re-check privacy/existence right before writing:
                    // app lock may have been enabled, or the account
                    // removed/re-added (generation changed), while this
                    // capture was queued.
                    if (epoch != startEpoch || AppLock.enabled(appCtx) ||
                        Store.account(appCtx, slot)?.gen != gen) {
                        try { bmp.recycle() } catch (e: Exception) {}
                        return@execute
                    }
                    val d = dir(appCtx).apply { mkdirs() }
                    val tmp = File(d, "slot${slot}_g$gen.tmp")
                    FileOutputStream(tmp).use {
                        bmp.compress(Bitmap.CompressFormat.JPEG, 60, it)
                    }
                    if (epoch != startEpoch || AppLock.enabled(appCtx) ||
                        Store.account(appCtx, slot)?.gen != gen) {
                        tmp.delete(); return@execute
                    }
                    val dest = file(appCtx, slot, gen)
                    if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
                    prune(appCtx)
                } catch (e: Exception) {
                } finally { try { bmp.recycle() } catch (e: Exception) {} }
            }
        } catch (e: Exception) { /* snapshot is best-effort, never crash */ }
    }

    private fun prune(ctx: Context) {
        try {
            val files = dir(ctx).listFiles()?.filter { it.isFile }
                ?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            val cap = capBytes(ctx)
            for (f in files) {
                if (total <= cap) break
                total -= f.length(); f.delete()
            }
        } catch (e: Exception) {}
    }

    /** Load snapshot bitmap off the UI thread; callback on main thread. */
    fun load(ctx: Context, slot: Int, gen: Int, cb: (Bitmap?) -> Unit) {
        if (AppLock.enabled(ctx)) { cb(null); return }
        val f = file(ctx, slot, gen)
        if (!f.exists()) { cb(null); return }
        pool.execute {
            val bmp = try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                BitmapFactory.decodeFile(f.path, opts)
            } catch (e: Exception) { null }
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(bmp) }
        }
    }

    fun delete(ctx: Context, slot: Int, gen: Int) {
        epoch++
        try { file(ctx, slot, gen).delete() } catch (e: Exception) {}
    }

    fun clearAll(ctx: Context) {
        epoch++
        try { dir(ctx).listFiles()?.forEach { it.delete() } } catch (e: Exception) {}
    }
}
