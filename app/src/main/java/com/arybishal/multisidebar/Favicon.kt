package com.arybishal.multisidebar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Async favicon loader, disk-cached in filesDir/favicons. Never blocks UI;
 *  letter tile stays visible until a logo arrives or when offline. */
object Favicon {
    private val pool = Executors.newFixedThreadPool(2)
    private val mem = mutableMapOf<String, Bitmap?>()

    fun load(ctx: Context, host: String, cb: (Bitmap?) -> Unit) {
        try { loadInner(ctx, host, cb) } catch (e: Exception) { try { cb(null) } catch (e2: Exception) {} }
    }
    private fun loadInner(ctx: Context, host: String, cb: (Bitmap?) -> Unit) {
        synchronized(mem) { if (mem.containsKey(host)) { cb(mem[host]); return } }
        val dir = File(ctx.filesDir, "favicons").apply { mkdirs() }
        val file = File(dir, host.replace(Regex("[^A-Za-z0-9.-]"), "_") + ".png")
        pool.execute {
            var bmp: Bitmap? = null
            try {
                if (file.exists() && file.length() > 0)
                    bmp = BitmapFactory.decodeFile(file.path)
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
                                val bytes = c.inputStream.readBytes()
                                bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                if (bmp != null) { file.writeBytes(bytes); break }
                            }
                        } catch (e: Exception) {}
                    }
                }
            } catch (e: Exception) {}
            synchronized(mem) { mem[host] = bmp }
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(bmp) }
        }
    }
}
