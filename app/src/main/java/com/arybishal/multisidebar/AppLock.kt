package com.arybishal.multisidebar

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import java.io.File

/**
 * Optional app lock using the phone's own screen lock (PIN / pattern /
 * fingerprint via the system credential prompt). State is a small file so
 * every profile process sees the same setting. An unlock stays valid for
 * 5 minutes across account switches.
 */
object AppLock {
    private const val VALID_MS = 5 * 60 * 1000L
    private fun file(ctx: Context) = File(ctx.filesDir, "applock.txt")

    fun enabled(ctx: Context): Boolean = try {
        file(ctx).exists() && file(ctx).readText().startsWith("on")
    } catch (e: Exception) { false }

    fun setEnabled(ctx: Context, on: Boolean) {
        if (on) {
            file(ctx).writeText("on:${System.currentTimeMillis()}")
            // Privacy (QA fix): enabling app lock deletes every stored
            // page snapshot immediately; Snapshot's epoch guard also
            // stops queued async captures recreating them.
            try { Snapshot.clearAll(ctx) } catch (e: Exception) {}
        } else file(ctx).delete()
    }

    fun markUnlocked(ctx: Context) {
        if (enabled(ctx)) file(ctx).writeText("on:${System.currentTimeMillis()}")
    }

    fun needsUnlock(ctx: Context): Boolean {
        if (!enabled(ctx)) return false
        val ts = try {
            file(ctx).readText().substringAfter("on:", "0").toLongOrNull() ?: 0L
        } catch (e: Exception) { 0L }
        return System.currentTimeMillis() - ts > VALID_MS
    }

    fun check(activity: Activity) {
        if (needsUnlock(activity) && activity !is LockActivity) {
            activity.startActivity(Intent(activity, LockActivity::class.java))
        }
    }
}

class LockActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AppLock.needsUnlock(this)) { finish(); return }
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(pal(this@LockActivity).bg)
            setPadding(dp(this@LockActivity, 32), dp(this@LockActivity, 32),
                dp(this@LockActivity, 32), dp(this@LockActivity, 32))
        }
        root.addView(mascotView(this, 96).apply {
            (layoutParams as android.widget.LinearLayout.LayoutParams).gravity =
                android.view.Gravity.CENTER_HORIZONTAL
        })
        root.addView(label(this, "Multi Sidebar locked", 20f,
            pal(this).ink, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(this@LockActivity, 16), 0, 0)
        })
        root.addView(label(this, "Unlock to open your accounts", 13f,
            pal(this).sub).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(this@LockActivity, 6), 0, 0)
        })
        setContentView(root)
        applyFullscreen(this, root)
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        val intent = km.createConfirmDeviceCredentialIntent(
            "Multi Sidebar locked", "Unlock to open your accounts"
        )
        if (intent == null) {
            AppLock.markUnlocked(this); finish(); return
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, 2001)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK) {
            AppLock.markUnlocked(this)
            finish()
        } else {
            Toast.makeText(this, "Locked", Toast.LENGTH_SHORT).show()
            moveTaskToBack(true)
            finish()
        }
    }
}

/** Settings live in Sidebar.kt as a black/white bottom sheet. */
fun appSettingsDialog(activity: Activity) = showSettings(activity)
