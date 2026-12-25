package com.arybishal.multisidebar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Async favicon loader (v3.3.0 perf): capped LruCache memory cache
 * (~2 MB), capped disk cache (~5 MB, 30-day expiry, oldest pruned),
 * decode downscaled to <=96px, one in-flight request per host with
 * callback dedupe, negative cache with TTL so failed hosts are not
 * retried constantly. Letter tile stays visible until a logo arrives.
 */
object Favicon {
    private val pool = Executors.newFixedThreadPool(2)
    private const val MAX_PX = 96
    private const val DISK_CAP = 5L * 1024 * 1024
    private const val EXPIRY_MS = 30L * 24 * 3600 * 1000
    private const val NEG_TTL_MS = 6L * 3600 * 1000

    private val mem = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(1)
    }
    private val negative = mutableMapOf<String, Long>()
    private val inFlight = mutableMapOf<String, MutableList<(Bitmap?) -> Unit>>()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    fun clearMemory() {
        try { mem.evictAll() } catch (e: Exception) {}
        synchronized(negative) { negative.clear() }
    }

    fun load(ctx: Context, host: String, cb: (Bitmap?) -> Unit) {
        try { loadInner(ctx, host, cb) }
        catch (e: Exception) { try { cb(null) } catch (e2: Exception) {} }
    }

    private fun loadInner(ctx: Context, host: String, cb: (Bitmap?) -> Unit) {
        mem.get(host)?.let { cb(it); return }
        synchronized(negative) {
            val failedAt = negative[host]
            if (failedAt != null && System.currentTimeMillis() - failedAt < NEG_TTL_MS) {
                cb(null); return
            }
        }
        synchronized(inFlight) {
            val waiting = inFlight[host]
            if (waiting != null) { waiting.add(cb); return }
            inFlight[host] = mutableListOf(cb)
        }
        val appCtx = ctx.applicationContext
        pool.execute {
            var bmp: Bitmap? = null
            try {
                val dir = File(appCtx.filesDir, "favicons").apply { mkdirs() }
                val file = File(dir,
                    host.replace(Regex("[^A-Za-z0-9.-]"), "_") + ".png")
                if (file.exists() && file.length() > 0 &&
                    System.currentTimeMillis() - file.lastModified() < EXPIRY_MS) {
                    bmp = decodeDownscaled(file.readBytes())
                }
                if (bmp == null) {
                    val urls = listOf(
                        "https://www.google.com/s2/favicons?domain=$host&sz=64",
                        "https://$host/favicon.ico")
                    for (u in urls) {
                        try {
                            val c = URL(u).openConnection() as HttpURLConnection
                            c.connectTimeout = 4000; c.readTimeout = 4000
                            c.instanceFollowRedirects = true
                            c.setRequestProperty("User-Agent", "Mozilla/5.0")
                            if (c.responseCode in 200..299) {
                                val bytes = c.inputStream.use { it.readBytes() }
                                bmp = decodeDownscaled(bytes)
                                if (bmp != null) {
                                    try { file.writeBytes(bytes) } catch (e: Exception) {}
                                    break
                                }
                            }
                        } catch (e: Exception) {}
                    }
                    if (bmp != null) pruneDisk(dir)
                }
            } catch (e: Exception) {}
            if (bmp != null) mem.put(host, bmp)
            else synchronized(negative) {
                negative[host] = System.currentTimeMillis()
                if (negative.size > 128) negative.clear()
            }
            val callbacks = synchronized(inFlight) { inFlight.remove(host) } ?: emptyList()
            mainHandler.post { callbacks.forEach { try { it(bmp) } catch (e: Exception) {} } }
        }
    }

    private fun decodeDownscaled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_PX &&
            bounds.outHeight / (sample * 2) >= MAX_PX) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: return null
        return if (bmp.width > MAX_PX || bmp.height > MAX_PX) {
            val scale = MAX_PX.toFloat() / maxOf(bmp.width, bmp.height)
            val scaled = Bitmap.createScaledBitmap(bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1), true)
            if (scaled !== bmp) bmp.recycle()
            scaled
        } else bmp
    }

    private fun pruneDisk(dir: File) {
        try {
            val files = dir.listFiles()?.filter { it.isFile }
                ?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (f in files) {
                if (total <= DISK_CAP) break
                total -= f.length(); f.delete()
            }
        } catch (e: Exception) {}
    }
}
