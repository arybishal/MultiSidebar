package com.arybishal.multisidebar

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.Toast

/** Home dashboard: accounts, settings, more (video-matched structure). */
class MainActivity : Activity() {
    private lateinit var container: FrameLayout
    private val home = HomeUi(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = FrameLayout(this)
        setContentView(container)
        applyFullscreen(this, container)
        refresh()
        // Non-essential startup features are guarded individually so none
        // of them can ever crash launch (v2.2.1).
        try { if (!Store.welcomeSeen(this)) showWelcome(this) }
        catch (e: Exception) { }
        try { Updater.check(this, manual = false) } catch (e: Exception) { }
        try { KeepAliveService.sync(this) } catch (e: Exception) { }
        try {
            if (Store.flag(this, "fastPreload"))
                Store.accounts(this).forEach { Store.genForSlot(this, it.slot) }
        } catch (e: Exception) { }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) rehideBars(this)
    }

    override fun onResume() {
        super.onResume()
        rehideBars(this)
        AppLock.check(this)
        refresh()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // One back never exits (HomeUi decides); double-back on Home exits.
        if (!home.handleBack()) finish()
    }

    fun refresh() {
        if (!::container.isInitialized) return
        container.removeAllViews()
        container.addView(home.root())
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            when (requestCode) {
                REQ_EXPORT -> {
                    contentResolver.openOutputStream(uri)?.use {
                        it.write(Store.exportJson(this).toByteArray())
                    }
                    Toast.makeText(this, "Backup exported (no logins included)",
                        Toast.LENGTH_LONG).show()
                }
                REQ_IMPORT -> {
                    val text = contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText() ?: ""
                    val ok = Store.importJson(this, text)
                    Toast.makeText(this,
                        if (ok) "Backup imported" else "That file is not a Multi Sidebar backup",
                        Toast.LENGTH_LONG).show()
                    refresh()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Backup failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object { const val REQ_EXPORT = 7001; const val REQ_IMPORT = 7002 }
}
