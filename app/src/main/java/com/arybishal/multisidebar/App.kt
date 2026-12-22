package com.arybishal.multisidebar

import android.app.Application
import android.webkit.WebView

/**
 * Profile isolation: each account runs in its own process
 * (:profile1 .. :profile12, declared in the manifest) and, before any
 * WebView exists in that process, gets its own WebView data directory
 * via setDataDirectorySuffix. Cookies, local storage, cache and history
 * therefore live in a separate directory per account and can never mix.
 * The generation number in the suffix changes when a slot is removed and
 * re-added, so a new account never inherits a removed account's session.
 * The main process never creates a WebView at all.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            val process = getProcessName() ?: return
            val marker = ":profile"
            val idx = process.indexOf(marker)
            if (idx >= 0) {
                val slot = process.substring(idx + marker.length).toIntOrNull() ?: return
                val gen = Store.genForSlot(this, slot)
                WebView.setDataDirectorySuffix("profile${slot}_g$gen")
            } else {
                WebView.disableWebView()
            }
        } catch (e: Exception) { /* never crash process start */ }
    }
}
