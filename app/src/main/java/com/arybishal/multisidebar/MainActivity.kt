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
    private var firstResume = true
    private var downloadReceiver: android.content.BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = FrameLayout(this)
        setContentView(container)
        applyFullscreen(this, container)
        if (AppLock.enabled(this)) window.addFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE)
        // v3.3.1: record completed DM downloads in the Media index.
        downloadReceiver = Media.registerDownloadReceiver(this)
        refresh()
        // Non-essential startup deferred off the first frame (perf)
        // and guarded individually so none can crash launch (v2.2.1).
        container.postDelayed({
            try {
                // v3.2.2: never auto-open Settings/Permissions over a
                // screen the user already chose in the first moments
                // (looked like Settings opening/closing by itself).
                if (!home.hasUserNavigated() && home.currentScreen() == "Home") when {
                    !Store.welcomeSeen(this) -> showWelcome(this)
                    !Store.flag(this, "permSetupSeen") ->
                        home.openScreen("Permissions")
                }
            } catch (e: Exception) { }
            try { Updater.check(this, manual = false) }
            catch (e: Exception) { }
            try { KeepAliveService.sync(this) } catch (e: Exception) { }
            // Startup deferral: Library migration/indexing and preload
            // run off the first frame, on a background thread.
            Thread {
                try { Store.ensureLibrary(this) } catch (e: Exception) {}
                try {
                    if (Store.flag(this, "fastPreload"))
                        Store.accounts(this).forEach { Store.genForSlot(this, it.slot) }
                } catch (e: Exception) {}
            }.start()
            // Enforce warm budget for any profile processes left alive.
            try { Store.enforceWarmBudget(this, null) } catch (e: Exception) {}
        }, 700)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) rehideBars(this)
    }

    override fun onResume() {
        super.onResume()
        rehideBars(this)
        AppLock.check(this)
        // onCreate already rendered; rebuilding again on the first
        // resume replayed the entrance animation (open/close glitch).
        if (firstResume) firstResume = false else {
            refresh()
            // At Home only warm spaces may stay alive (Balanced: 1,
            // Low: 0, Performance: 2); excess/closed release, login kept.
            try { Store.enforceWarmBudget(this, null) } catch (e: Exception) {}
        }
    }

    override fun onDestroy() {
        try { downloadReceiver?.let { unregisterReceiver(it) } }
        catch (e: Exception) {}
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        try { Store.flushWrites(this) } catch (e: Exception) {}
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Favicon.clearMemory()
        // Memory pressure: drop all warm spaces, keep data/logins safe.
        try { Store.enforceWarmBudget(this, null, budgetOverride = 0) }
        catch (e: Exception) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        Favicon.clearMemory()
        try { Store.enforceWarmBudget(this, null, budgetOverride = 0) }
        catch (e: Exception) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // One back never exits (HomeUi decides); double-back on Home exits.
        if (!home.handleBack()) finish()
    }

    fun refresh() {
        if (!::container.isInitialized) return
        try {
            container.removeAllViews()
            container.addView(home.root())
        } catch (e: Exception) {
            // Never crash on bad saved data: show a plain fallback.
            try {
                container.removeAllViews()
                container.addView(android.widget.TextView(this).apply {
                    text = "MultiSidebar\n\nSomething in saved data could not be read. " +
                        "Your accounts and logins are kept. Please update the app."
                    textSize = 16f; setPadding(48, 96, 48, 48)
                })
            } catch (e2: Exception) { }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            when (requestCode) {
                REQ_EXPORT -> {
                    Toast.makeText(this, "Exporting backup\u2026",
                        Toast.LENGTH_SHORT).show()
                    Thread {
                        try {
                            Store.flushWrites(this)
                            contentResolver.openOutputStream(uri)?.use {
                                it.write(Store.exportJson(this).toByteArray())
                            }
                            runOnUiThread {
                                Toast.makeText(this,
                                    "Backup exported (no logins included)",
                                    Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            runOnUiThread {
                                Toast.makeText(this,
                                    "Backup failed: ${e.message}",
                                    Toast.LENGTH_LONG).show()
                            }
                        }
                    }.start()
                }
                REQ_IMPORT -> {
                    Thread {
                        val text = contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText() ?: ""
                        val ok = Store.importJson(this, text)
                        Store.flushWrites(this)
                        runOnUiThread {
                            Toast.makeText(this,
                                if (ok) "Backup imported" else "That file is not a Multi Sidebar backup",
                                Toast.LENGTH_LONG).show()
                            refresh()
                        }
                    }.start()
                }
                REQ_LIB_IMPORT -> {
                    Thread {
                        val text = contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText() ?: ""
                        val added = try { Store.importLibraryJson(this, text) }
                            catch (e: Exception) { -1 }
                        Store.flushWrites(this)
                        runOnUiThread {
                            Toast.makeText(this,
                                if (added >= 0) "Library imported: $added new items (nothing overwritten)"
                                else "That file is not a Library backup",
                                Toast.LENGTH_LONG).show()
                            refresh()
                        }
                    }.start()
                }
                REQ_FULL_EXPORT -> {
                    val pw = pendingBackupPassword
                    pendingBackupPassword = null
                    if (pw == null) return
                    Toast.makeText(this, "Making encrypted full backup…",
                        Toast.LENGTH_LONG).show()
                    Thread {
                        try {
                            val r = contentResolver.openOutputStream(uri)
                                ?.use { FullBackup.export(this, pw, it) }
                            runOnUiThread {
                                Toast.makeText(this,
                                    "Full backup exported: ${r?.profiles} " +
                                        "account spaces, ${r?.files} files" +
                                        if ((r?.skipped ?: 0) > 0)
                                            " (${r?.skipped} locked files skipped)"
                                        else "",
                                    Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            runOnUiThread {
                                Toast.makeText(this,
                                    "Full backup failed: ${e.message}",
                                    Toast.LENGTH_LONG).show()
                            }
                        } finally { pw.fill(' ') }
                    }.start()
                }
                REQ_FULL_IMPORT -> {
                    backupPasswordSheet(this, "Enter backup password",
                        "Type the password set when this backup was made. " +
                            "Import replaces current accounts and logins " +
                            "with the backup, then the app restarts.",
                        confirm = false, positive = "Import") { pw ->
                        Toast.makeText(this, "Restoring full backup…",
                            Toast.LENGTH_LONG).show()
                        Thread {
                            try {
                                val r = contentResolver.openInputStream(uri)
                                    ?.use { FullBackup.import(this, pw, it) }
                                runOnUiThread {
                                    Toast.makeText(this,
                                        "Restored ${r?.profiles} account " +
                                            "spaces — restarting app",
                                        Toast.LENGTH_LONG).show()
                                    restartApp()
                                }
                            } catch (e: Exception) {
                                runOnUiThread {
                                    Toast.makeText(this,
                                        "Import failed (wrong password or " +
                                            "bad file): ${e.message}",
                                        Toast.LENGTH_LONG).show()
                                }
                            } finally { pw.fill(' ') }
                        }.start()
                    }
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Backup failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun restartApp() {
        try {
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK)
            })
            finishAffinity()
            android.os.Process.killProcess(android.os.Process.myPid())
        } catch (e: Exception) { refresh() }
    }

    companion object {
        const val REQ_EXPORT = 7001; const val REQ_IMPORT = 7002
        const val REQ_FULL_EXPORT = 7003; const val REQ_FULL_IMPORT = 7004
        const val REQ_LIB_IMPORT = 7005
        /** In-memory only, cleared after use — never stored/logged. */
        @Volatile var pendingBackupPassword: CharArray? = null
    }
}
