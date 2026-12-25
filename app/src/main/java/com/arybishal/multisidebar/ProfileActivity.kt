package com.arybishal.multisidebar

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.MediaScannerConnection
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.os.Process
import android.provider.MediaStore
import android.util.Base64
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * One account = one activity in its own process (see App.kt). This screen
 * is only a shell: top bar + sidebar drawer + a WebView showing the
 * official site. No script runs for browsing or tracking and the app
 * never reads page content or sees credentials — sign-in happens on
 * the official pages. The only injected helper is a tiny download
 * preserver: it keeps generated-media blob files (video/photo/audio
 * the site creates in-page) available until the user saves them,
 * because sites often revoke the file link the instant a download
 * starts. The download saver bridge itself only accepts chunks for a
 * native-initiated, token-guarded session after a user download tap.
 */
abstract class ProfileActivity : Activity() {
    abstract val slot: Int

    private fun category(): Category {
        val acc = Store.account(this, slot)
        return if (acc != null) Store.categoryFor(this, acc)
               else Store.defaultCategory()
    }
    private fun account(): Account? = Store.account(this, slot)
    private fun isMuse(): Boolean =
        UrlPolicy.isMuseHost(UrlPolicy.hostOf(homeUrl()))
    /** This account opens only its own URL (category URL for legacy). */
    private fun homeUrl(): String =
        account()?.url?.ifBlank { category().url } ?: category().url
    private fun viewMode(): String = account()?.viewMode ?: "Mobile"

    /** Per-account Mobile/PC view: UA + viewport for this account only. */
    private fun applyViewMode(wv: WebView) {
        val pc = viewMode() == "PC"
        wv.settings.userAgentString = if (pc)
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
            else null // system mobile UA
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = pc
    }

    private lateinit var webView: WebView
    private lateinit var drawerBox: FrameLayout
    private lateinit var scrim: View
    private lateinit var progress: ProgressBar
    private lateinit var tabStrip: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var backBtn: View
    private lateinit var forwardBtn: View
    private lateinit var reloadBtn: View
    private lateinit var reloadIcon: IconView
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView
    private var loading = false
    private lateinit var domainText: TextView

    private fun updateDomainBar(url: String?) {
        if (!::domainText.isInitialized) return
        val acc = Store.account(this, slot)
        val cat = category()
        val host = url?.let { Uri.parse(it).host } ?: UrlPolicy.hostOf(cat.url) ?: ""
        domainText.text = "${cat.name} \u00b7 ${acc?.name ?: "Space"}  \u00b7  $host \u2713"
    }
    private var drawerOpen = false

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermission: PermissionRequest? = null

    // v3.3.1: DM download completion -> record file WITH uri in the
    // Media Library index (also registered in MainActivity).
    private var downloadReceiver: BroadcastReceiver? = null

    private val clearReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra("slot", -1) == slot) clearAndClose()
        }
    }

    // v3.3.0 live WebView budget: non-warm/closed spaces release their
    // WebView + process. Login, cookies, storage, slot and generation
    // are NEVER touched by a release (unlike clearAndClose).
    @Volatile private var resumedFlag = false
    @Volatile private var releasing = false
    // QA fix (foreground kill race): every pending release carries a
    // generation; onResume/onNewIntent bump it, cancelling the pending
    // destroy+kill even if this same space is reopened inside the
    // grace window. The kill itself re-checks generation + resumed.
    @Volatile private var releaseGen = 0L
    private var lastReleaseToken = 0L
    private val perfHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var overlay: FrameLayout? = null
    private var overlayProgress: ProgressBar? = null
    private var overlayShownAt = 0L
    private var pageLoadedOnce = false
    private var lastSnapshotAt = 0L

    private val releaseReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val slots = intent.getIntArrayExtra("slots") ?: return
            if (slot !in slots) return
            val token = intent.getLongExtra("token", 0)
            if (token < lastReleaseToken) return // stale enforcement
            lastReleaseToken = token
            scheduleReleaseCheck()
        }
    }

    /** Release only if still background and still outside the budget
     *  after a delay — a space being opened (resumed / back inside the
     *  kept set) is never killed by a stale enforcement. */
    /** True while the user is mid-flow that pauses this activity but
     *  expects to return: file picker/upload, permission prompt, or an
     *  in-progress blob/data download. Release checks defer while busy
     *  (QA fix: trim/broadcast must not kill a picker-paused space). */
    private fun busyExpectingReturn(): Boolean =
        fileCallback != null || pendingPermission != null ||
            downloadSessions.isNotEmpty()

    private fun scheduleReleaseCheck() {
        perfHandler.postDelayed({
            if (resumedFlag || releasing) return@postDelayed
            if (busyExpectingReturn()) { scheduleReleaseCheck(); return@postDelayed }
            val acc = Store.account(this, slot)
            if (acc == null || acc.closed || !Store.isKeptWarm(this, slot))
                releaseAndKill()
        }, 900)
    }

    /** Cancel any pending release: this space is being opened again. */
    private fun cancelPendingRelease() {
        releaseGen++
        releasing = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        cancelPendingRelease()
    }

    /** Free this space's WebView/process memory, keeping the login.
     *  Cookies are flushed and the last page saved first, so reopening
     *  returns to the same page still signed in. */
    fun releaseAndKill() {
        if (releasing || resumedFlag || busyExpectingReturn()) return
        releasing = true
        val gen = ++releaseGen
        try {
            captureSnapshot(force = true)
            CookieManager.getInstance().flush()
            if (::webView.isInitialized) {
                webView.url?.let { Store.setLastUrl(this, slot, it) }
            }
            Store.flushWrites(this)
        } catch (e: Exception) {}
        // Grace window BEFORE destroying anything: if the user reopens
        // this same space meanwhile, onResume/onNewIntent bump
        // releaseGen and this release is cancelled with the WebView
        // fully intact. Only after the window, still background and
        // still outside the kept set, do we destroy + finish + kill.
        perfHandler.postDelayed({
            if (gen != releaseGen || resumedFlag) { releasing = false; return@postDelayed }
            if (busyExpectingReturn()) { releasing = false; scheduleReleaseCheck(); return@postDelayed }
            val acc = Store.account(this, slot)
            if (acc != null && !acc.closed && Store.isKeptWarm(this, slot)) {
                releasing = false; return@postDelayed
            }
            try {
                CookieManager.getInstance().flush()
                if (::webView.isInitialized) {
                    webView.url?.let { Store.setLastUrl(this, slot, it) }
                    Store.flushWrites(this)
                    try { webView.stopLoading() } catch (e: Exception) {}
                    try { webView.onPause() } catch (e: Exception) {}
                    try { (webView.parent as? ViewGroup)?.removeView(webView) }
                    catch (e: Exception) {}
                    try { webView.destroy() } catch (e: Exception) {}
                }
            } catch (e: Exception) {}
            try { finish() } catch (e: Exception) {}
            // Process must die to actually return WebView/renderer
            // memory; data directory (login) on disk is untouched.
            // Final re-check immediately before kill: a reopen inside
            // this last window cancels the kill (new activity keeps
            // the process; only the old WebView was destroyed).
            Thread {
                Thread.sleep(300)
                if (gen == releaseGen && !resumedFlag)
                    Process.killProcess(Process.myPid())
            }.start()
        }, 700)
    }

    private fun captureSnapshot(force: Boolean = false) {
        if (!::webView.isInitialized || !pageLoadedOnce) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSnapshotAt < 5000) return
        lastSnapshotAt = now
        val gen = Store.account(this, slot)?.gen ?: return
        Snapshot.capture(this, slot, gen, webView)
    }

    private fun hideOverlay() {
        val o = overlay ?: return
        if (o.visibility != View.VISIBLE) return
        val ms = animMs(this, 200)
        if (ms == 0L) { o.visibility = View.GONE; return }
        o.animate().alpha(0f).setDuration(ms)
            .withEndAction { o.visibility = View.GONE; o.alpha = 1f }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val account = Store.account(this, slot)
        if (account == null) { // slot was removed; nothing to show
            finish(); return
        }
        Store.setLastSlot(this, slot)
        registerReceiver(
            clearReceiver, IntentFilter(Store.ACTION_CLEAR_PROFILE),
            Context.RECEIVER_NOT_EXPORTED
        )
        registerReceiver(
            releaseReceiver, IntentFilter(Store.ACTION_RELEASE_PROFILE),
            Context.RECEIVER_NOT_EXPORTED
        )
        downloadReceiver = Media.registerDownloadReceiver(this)
        buildUi(account)
        // Startup deferral: update check after first frame / page start.
        perfHandler.postDelayed({
            try { Updater.check(this, manual = false) } catch (e: Exception) {}
        }, 1500)
        // Never leave the switch overlay stuck on a slow/error page.
        perfHandler.postDelayed({ hideOverlay() }, 8000)
        if (savedInstanceState == null) {
            // Return to this tab's last muse.ai page; the saved login in
            // this profile's own storage makes it open already signed in.
            webView.loadUrl(Store.lastUrl(this, slot) ?: homeUrl())
        } else {
            webView.restoreState(savedInstanceState)
        }
        if (!Store.welcomeSeen(this)) showWelcome(this)
    }

    private fun buildUi(account: Account) {
        val p = pal(this)
        val root = FrameLayout(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.setBackgroundColor(p.bg)

        // Top = tab bar only: account tabs (each with X close,
        // login kept) + plus for a new isolated tab in this
        // category. Back/forward/reload/switch/menu live ONCE in
        // the bottom toolbar below — no duplicate top toolbar.
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(p.bg)
            setPadding(dp(this@ProfileActivity, 2), dp(this@ProfileActivity, 2),
                dp(this@ProfileActivity, 2), dp(this@ProfileActivity, 2))
        }
        // v2.2.5: no URL pill/bar shown at all (user: hide URL at top).
        // One compact row: account tab strip + plus.
        // Allowlist/external-link safety unchanged internally.
        tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tabStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@ProfileActivity, 4), dp(this@ProfileActivity, 2),
                dp(this@ProfileActivity, 4), dp(this@ProfileActivity, 2))
        }
        tabScroll.addView(tabStrip)
        topBar.addView(tabScroll)
        topBar.addView(FrameLayout(this).apply {
            background = gradient(this@ProfileActivity, 999)
            layoutParams = LinearLayout.LayoutParams(
                dp(this@ProfileActivity, 38), dp(this@ProfileActivity, 38))
            pressable(this)
            contentDescription = "Plus: add a new space tab in this category"
            setOnClickListener { haptic(this)
                // Inside a category: + = new isolated tab, same
                // category URL only, tab name asked, no manual URL.
                addSpaceInCategoryDialog(this@ProfileActivity, category()) {
                    refreshTabs() } }
            addView(iconView(this@ProfileActivity, Icon.PLUS, Color.WHITE, 26).apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(this@ProfileActivity, 26), dp(this@ProfileActivity, 26),
                    Gravity.CENTER)
            })
        })
        content.addView(topBar)
        // Verified domain bar: the real host is always visible before login.
        val domainBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(this@ProfileActivity, 16,
                Color.parseColor("#17181C"))
            setPadding(dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 7),
                dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(this@ProfileActivity, 10), 0,
                dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 6)) }
        }
        domainText = label(this, "", 12.5f, Color.WHITE, medium = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        domainBar.addView(iconView(this, Icon.LOCK, Color.WHITE, 14))
        domainBar.addView(domainText.apply {
            setPadding(dp(this@ProfileActivity, 6), 0, 0, 0) })
        content.addView(domainBar)
        updateDomainBar(null)

        // Find-in-page bar (hidden until used).
        findBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(this@ProfileActivity, 16, p.card, p.line)
            setPadding(dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 2),
                dp(this@ProfileActivity, 2), dp(this@ProfileActivity, 2))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(this@ProfileActivity, 12), 0,
                dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 8)) }
        }
        findInput = EditText(this).apply {
            hint = "Find in page"; textSize = 15f; maxLines = 1
            setTextColor(p.ink); setHintTextColor(p.sub); background = null
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, _, _ ->
                webView.findAllAsync(text.toString()); true }
        }
        findCount = label(this, "", 13f, p.sub).apply {
            setPadding(dp(this@ProfileActivity, 6), 0, dp(this@ProfileActivity, 2), 0)
        }
        findBar.addView(findInput); findBar.addView(findCount)
        findBar.addView(iconButton(this, Icon.UP, "Previous match", p.ink) {
            webView.findNext(false) })
        findBar.addView(iconButton(this, Icon.DOWN, "Next match", p.ink) {
            webView.findNext(true) })
        findBar.addView(iconButton(this, Icon.CLOSE, "Close find", p.ink) { closeFind() })
        content.addView(findBar)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(PURPLE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(this@ProfileActivity, 3))
        }
        content.addView(progress)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(Color.WHITE)
        }
        setupWebView(webView)
        content.addView(webView)
        // Bottom toolbar (mockup v3): back / forward / reload / switch / menu.
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = rounded(this@ProfileActivity, 999, p.card, p.line)
            elevation = dp(this@ProfileActivity, 3).toFloat()
            setPadding(dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 4),
                dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 6),
                dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 10)) }
        }
        fun barBtn(icon: Icon, desc: String, click: () -> Unit): View =
            iconButton(this, icon, desc, p.ink, sizeDp = 48, onClick = click).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(this@ProfileActivity, 48), 1f) }
        backBtn = barBtn(Icon.BACK, "Back") { goBackOrHome() }
        bottomBar.addView(backBtn)
        forwardBtn = barBtn(Icon.FORWARD, "Forward") {
            if (webView.canGoForward()) webView.goForward() }
        bottomBar.addView(forwardBtn)
        reloadIcon = iconView(this, Icon.RELOAD, p.ink, 23)
        reloadBtn = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(this@ProfileActivity, 48), 1f)
            contentDescription = "Reload"; pressable(this)
            setOnClickListener { haptic(this)
                if (loading) webView.stopLoading() else webView.reload() }
            addView(reloadIcon.apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(this@ProfileActivity, 23), dp(this@ProfileActivity, 23),
                    Gravity.CENTER)
            })
        }
        bottomBar.addView(reloadBtn)
        bottomBar.addView(barBtn(Icon.GRID, "Switch space") {
            showOverview(this, slot,
                onPick = { acc -> if (acc.slot != slot) openProfile(this, acc.slot) },
                onChanged = { refreshTabs() }) })
        bottomBar.addView(barBtn(Icon.DOTS, "Menu") { showMenu() })
        content.addView(bottomBar)

        // v2.2.5: no bottom account dock — it duplicated the top tab
        // strip and ate browser space. WebView (weight 1) now extends
        // to the bottom edge; root insets keep only gesture-safe padding.
        refreshTabs()
        root.addView(content)
        applyFullscreen(this, root)

        // Instant switch screen (v3.3.0): identity + snapshot + progress
        // shown immediately while the page (re)loads underneath, so
        // switching never shows a blank white WebView. Hidden on page
        // finish / high progress / error / timeout. Snapshot is skipped
        // entirely when app lock is on (privacy).
        overlayShownAt = System.currentTimeMillis()
        val cat0 = category()
        val ov = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        val ovCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(this@ProfileActivity, 24), dp(this@ProfileActivity, 48),
                dp(this@ProfileActivity, 24), dp(this@ProfileActivity, 24))
        }
        ovCol.addView(faviconTile(this, cat0, 56))
        ovCol.addView(label(this, account.name, 20f, p.ink, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(this@ProfileActivity, 14), 0, 0); maxLines = 1
        })
        ovCol.addView(label(this,
            cat0.name + " \u00b7 " + (UrlPolicy.hostOf(homeUrl()) ?: ""),
            13f, p.sub).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(this@ProfileActivity, 4), 0, 0); maxLines = 1
        })
        overlayProgress = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 5
            progressTintList = android.content.res.ColorStateList.valueOf(PURPLE)
            layoutParams = LinearLayout.LayoutParams(
                dp(this@ProfileActivity, 180), dp(this@ProfileActivity, 4)
            ).apply { topMargin = dp(this@ProfileActivity, 18) }
        }
        ovCol.addView(overlayProgress)
        ovCol.addView(label(this, "Opening ${account.name}\u2026", 12.5f, p.sub).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(this@ProfileActivity, 10), 0, 0)
        })
        val snapImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(this@ProfileActivity, 380)
            ).apply { topMargin = dp(this@ProfileActivity, 20) }
        }
        ovCol.addView(snapImg)
        ov.addView(ovCol, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(ov, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay = ov
        Snapshot.load(this, slot, account.gen) { bmp ->
            if (bmp != null && overlay?.visibility == View.VISIBLE) {
                snapImg.setImageBitmap(bmp); snapImg.visibility = View.VISIBLE
            }
        }

        scrim = View(this).apply {
            setBackgroundColor(Color.argb(120, 22, 20, 46))
            visibility = View.GONE
            setOnClickListener { closeDrawer() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        drawerBox = FrameLayout(this).apply {
            setBackgroundColor(p.bg)
            elevation = dp(this@ProfileActivity, 8).toFloat()
            visibility = View.GONE
        }
        val drawerWidth = minOf(dp(this, 330),
            (resources.displayMetrics.widthPixels * 0.86f).toInt())
        root.addView(drawerBox, FrameLayout.LayoutParams(
            drawerWidth, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))

        setContentView(root)
        fadeIn(content)
    }

    /** Rebuild the tab strip. Each tab is unmistakably a separate browser
     *  with a different Muse account: black avatar, readable name, saved-
     *  login status. Active tab is black-filled. Tap = switch (login kept);
     *  long-press = rename / pin / remove that tab only. */
    private var tabsSignature = ""
    private fun refreshTabs(force: Boolean = false) {
        if (!::tabStrip.isInitialized) return
        val sig = Store.accounts(this).joinToString("|") {
            "${it.slot}:${it.name}:${it.pinned}:${it.closed}:${Store.lastUrl(this, it.slot) != null}"
        } + "#" + slot
        if (!force && sig == tabsSignature && tabStrip.childCount > 0) return
        tabsSignature = sig
        tabStrip.removeAllViews()
        var activeTab: View? = null
        // Only open tabs show in the strip. A closed (X) space stays
        // saved with its login and reopens from Home/Spaces/overview.
        for (acc in Store.accounts(this).filter { !it.closed || it.slot == slot }) {
            val active = acc.slot == slot
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (active) gradient(this@ProfileActivity, 999)
                             else rounded(this@ProfileActivity, 999, pal(this@ProfileActivity).card, pal(this@ProfileActivity).line)
                setPadding(dp(this@ProfileActivity, 6), dp(this@ProfileActivity, 4),
                    dp(this@ProfileActivity, 4), dp(this@ProfileActivity, 4))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(this@ProfileActivity, 10) }
                isClickable = true
                contentDescription = acc.name + " account browser" +
                    if (active) ", open now" else ", tap to open"
                setOnClickListener { haptic(this); if (!active) openProfile(this@ProfileActivity, acc.slot) }
                setOnLongClickListener {
                    accountMenu(this@ProfileActivity, acc, slot) {
                        refreshTabs(force = true)
                    }
                    true
                }
            }
            tab.addView(avatarView(this, acc, 28, inverted = active))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@ProfileActivity, 8), 0, 0, 0)
            }
            texts.addView(TextView(this).apply {
                text = acc.name + if (acc.pinned) " · pinned" else ""
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (active) Color.WHITE else pal(this@ProfileActivity).ink)
                maxLines = 1
            })
            tab.addView(texts)
            // X = close this tab/space only, NO logout: login, session
            // and last page are kept; reopen it any time from Home.
            tab.addView(iconButton(this@ProfileActivity, Icon.CLOSE,
                "Close ${acc.name} tab, login kept",
                if (active) Color.WHITE else pal(this@ProfileActivity).sub,
                null, 30) { closeSpace(acc) })
            if (active) activeTab = tab
            tabStrip.addView(tab)
        }
        activeTab?.let { t ->
            tabScroll.post { tabScroll.smoothScrollTo(maxOf(0, t.left - dp(this, 16)), 0) }
        }
    }

    private fun updateNavButtons() {
        if (!::webView.isInitialized) return
        if (::backBtn.isInitialized) backBtn.alpha = 1f // back always works: page back, else Home
        if (::forwardBtn.isInitialized) forwardBtn.alpha = if (webView.canGoForward()) 1f else 0.3f
        if (::reloadIcon.isInitialized) { reloadIcon.icon = if (loading) Icon.CLOSE else Icon.RELOAD; reloadIcon.invalidate() }
    }

    private fun openFind() {
        findBar.visibility = View.VISIBLE
        findInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE)
            as android.view.inputmethod.InputMethodManager
        imm.showSoftInput(findInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        if (findInput.text.isNotBlank()) webView.findAllAsync(findInput.text.toString())
    }

    private fun closeFind() {
        findBar.visibility = View.GONE
        webView.clearMatches()
        findCount.text = ""
    }

    private fun refreshDrawer() {
        drawerBox.removeAllViews()
        drawerBox.addView(buildSidebar(
            this,
            activeSlot = slot,
            onPick = { acc ->
                closeDrawer()
                if (acc.slot != slot) openProfile(this, acc.slot)
            },
            onChanged = {
                refreshDrawer(); refreshTabs(force = true)
            },
            onOverview = {
                closeDrawer()
                showOverview(this, slot,
                    onPick = { acc -> if (acc.slot != slot) openProfile(this, acc.slot) },
                    onChanged = { refreshTabs() })
            }
        ))
    }

    private fun openDrawer() {
        refreshDrawer()
        drawerBox.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        drawerBox.translationX = -drawerBox.width.toFloat().coerceAtLeast(dp(this, 320).toFloat())
        drawerBox.animate().translationX(0f).setDuration(animMs(this, 220)).start()
        drawerOpen = true
    }

    private fun closeDrawer() {
        drawerBox.animate().translationX(-drawerBox.width.toFloat()).setDuration(animMs(this, 200))
            .withEndAction { drawerBox.visibility = View.GONE }.start()
        scrim.visibility = View.GONE
        drawerOpen = false
    }

    private fun showMenu() {
        showSheet(this, Store.account(this, slot)?.name ?: "Account",
            "This space's browser · " + (webView.url?.let { Uri.parse(it).host }
                ?: UrlPolicy.hostOf(category().url) ?: "") +
                " · " + (Store.account(this, slot)?.let {
                    if (it.lastActive > 0) "Opened " + relTimeLabel(it.lastActive)
                    else "Not opened yet" } ?: "") +
                " · Keep-Alive " + (if (Store.flag(this, "bgWatch")) "ON" else "OFF"),
            listOf(
                SheetItem("All account browsers", "See every tab and its saved login", Icon.GRID) {
                    showOverview(this, slot,
                        onPick = { acc -> if (acc.slot != slot) openProfile(this, acc.slot) },
                        onChanged = { refreshTabs() })
                },
                SheetItem("Home (${UrlPolicy.hostOf(homeUrl()) ?: category().name})", icon = Icon.HOME) { webView.loadUrl(homeUrl()) },
                SheetItem("Find in page", icon = Icon.SEARCH) { openFind() },
                SheetItem("Text size", "Current ${Store.textZoom(this)}%", Icon.TEXT) { showTextSize() },
                SheetItem("View: ${viewMode()} view",
                    "Mobile or PC view for this account only", if (viewMode() == "PC") Icon.MONITOR else Icon.PHONE) {
                    account()?.let { acc ->
                        viewModeDialog(this, acc) {
                            applyViewMode(webView); webView.reload()
                        }
                    }
                },
                SheetItem("Copy link", icon = Icon.COPY) {
                    val url = webView.url ?: homeUrl()
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("link", url))
                    Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
                },
                SheetItem("Share link", icon = Icon.SHARE) {
                    val url = webView.url ?: homeUrl()
                    try {
                        startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, url)
                            }, "Share link"))
                    } catch (e: Exception) {
                        Toast.makeText(this, "No app to share with", Toast.LENGTH_SHORT).show()
                    }
                },
                SheetItem("Usage & subscription",
                    if (isMuse()) "Opens muse.ai subscriptions in this space"
                    else "Only for Muse spaces", Icon.STAR) {
                    if (isMuse()) webView.loadUrl("https://muse.ai/subscriptions")
                    else Toast.makeText(this, "This is a ${category().name} space",
                        Toast.LENGTH_SHORT).show()
                },
                SheetItem("Settings · App lock", "Text size, app lock, updates", Icon.GEAR) {
                    showSettings(this,
                        onTextZoom = { zoom -> webView.settings.textZoom = zoom })
                },
                SheetItem("Edit this tab", "Rename tab / view — website from category, login untouched", Icon.EDIT) {
                    Store.account(this, slot)?.let { acc ->
                        val oldUrl = homeUrl(); val oldMode = viewMode()
                        renameAccountDialog(this, acc) {
                            refreshTabs(force = true); updateDomainBar(webView.url)
                            if (viewMode() != oldMode) applyViewMode(webView)
                            if (homeUrl() != oldUrl) webView.loadUrl(homeUrl())
                            else if (viewMode() != oldMode) webView.reload()
                        }
                    }
                },
                SheetItem("How spaces work", "Each space = its own isolated login", Icon.PEOPLE) {
                    showWelcome(this)
                },
                SheetItem("Check for updates", icon = Icon.DOWNLOAD) { Updater.check(this, manual = true) },
                SheetItem("Close this tab", "Login kept — reopen from Home/Spaces, no logout", Icon.CLOSE) {
                    account()?.let { closeSpace(it) }
                },
                SheetItem("Clear this tab's data & sign out",
                    "Only this account tab is cleared; others stay logged in",
                    Icon.TRASH, danger = true) {
                    confirmClearData()
                }
            ))
    }

    private fun showTextSize() {
        val labels = listOf("Smaller · 85%", "Default · 100%", "Larger · 115%", "Extra large · 130%")
        val zooms = listOf(85, 100, 115, 130)
        showSheet(this, "Text size", "Applies to pages in this space",
            labels.mapIndexed { i, l ->
                SheetItem(l, icon = Icon.TEXT, checked = zooms[i] == Store.textZoom(this)) {
                    Store.setTextZoom(this, zooms[i])
                    webView.settings.textZoom = zooms[i]
                }
            })
    }

    private fun setupWebView(wv: WebView) {
        val s: WebSettings = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        @Suppress("DEPRECATION")
        s.allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        s.allowUniversalAccessFromFileURLs = false
        s.setGeolocationEnabled(false)
        if (Build.VERSION.SDK_INT >= 26) s.safeBrowsingEnabled = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.mediaPlaybackRequiresUserGesture = false
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.textZoom = Store.textZoom(this)
        applyViewMode(wv)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
        // Renderer important while visible, waived in background so
        // warm tabs do not hold memory pressure (API 26+).
        try {
            wv.setRendererPriorityPolicy(
                WebView.RENDERER_PRIORITY_IMPORTANT, true)
        } catch (e: Exception) { }
        wv.webViewClient = ShellClient()
        wv.webChromeClient = ShellChrome()
        // Download saver bridge: present but inert — it only accepts
        // chunks for a token-guarded session native code initiated
        // after the user tapped a blob:/data: download.
        try { wv.addJavascriptInterface(downloadBridge, "MultiSidebarDownload") }
        catch (e: Exception) {}
        wv.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            download(wv, url, contentDisposition, mimeType)
        }
        if (wv === webView) {
            wv.setFindListener { active, total, _ ->
                runOnUiThread {
                    findCount.text = if (total == 0) "0/0" else "${active + 1}/$total"
                }
            }
        }
    }

    private inner class ShellClient : WebViewClient() {
        /**
         * muse.ai-only lock: muse.ai loads inside; official login hosts
         * load only as part of a sign-in flow; every other site is offered
         * to the system browser and never opens inside the app.
         */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            val scheme = uri.scheme?.lowercase()
            val cat = category()
            val domain = UrlPolicy.domainOf(homeUrl())
            if (scheme == "http") { // https only: upgrade, then re-check policy
                val upgraded = uri.buildUpon().scheme("https").build().toString()
                return if (UrlPolicy.decide(upgraded, view.url, domain, cat.policy)
                        == UrlPolicy.ASK_EXTERNAL) {
                    offerExternal(upgraded); true
                } else {
                    view.loadUrl(upgraded); true
                }
            }
            return when (UrlPolicy.decide(uri.toString(), view.url, domain, cat.policy)) {
                UrlPolicy.ALLOW -> false
                UrlPolicy.BLOCK_NAV -> true
                else -> { // EXTERNAL
                    when (scheme) {
                        "tel", "mailto", "sms", "smsto", "geo", "market" -> {
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (e: Exception) {
                                Toast.makeText(this@ProfileActivity,
                                    "No app can open this link", Toast.LENGTH_SHORT).show()
                            }
                        }
                        "https" -> if (request.isForMainFrame) offerExternal(uri.toString())
                        else -> { /* intent:, whatsapp:, etc. stay out */ }
                    }
                    true
                }
            }
        }

        private fun offerExternal(url: String) {
            val host = UrlPolicy.hostOf(url) ?: url
            val cat = category()
            showSheet(this@ProfileActivity, "Leave ${cat.name}?",
                "$host is outside this account (${UrlPolicy.hostOf(homeUrl())}). " +
                    "Navigation policy: ${cat.policy}.",
                listOf(
                    SheetItem("Open in this space", host, Icon.GLOBE) {
                        webView.loadUrl(url)
                    },
                    SheetItem("Open in system browser", host, Icon.SHARE) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (e: Exception) {
                            Toast.makeText(this@ProfileActivity,
                                "No browser found", Toast.LENGTH_SHORT).show()
                        }
                    },
                    SheetItem("Copy link", url, Icon.COPY) {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE)
                                as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("link", url))
                        Toast.makeText(this@ProfileActivity, "Link copied",
                            Toast.LENGTH_SHORT).show()
                    },
                    SheetItem("Cancel", "Stay in ${cat.name}", Icon.SHIELD) {}))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            installBlobHook(view)
            if (view === webView) {
                updateDomainBar(url)
                loading = true
                progress.visibility = View.VISIBLE
                updateNavButtons()
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            installBlobHook(view)
            CookieManager.getInstance().flush()
            if (view === webView) {
                pageLoadedOnce = true
                hideOverlay()
                loading = false
                progress.visibility = View.GONE
                updateDomainBar(url)
                // Remember this space's page for next open.
                Store.setLastUrl(this@ProfileActivity, slot, url)
                updateNavButtons()
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            // SPA navigation: make sure the download preserver is in.
            installBlobHook(view)
            if (view === webView) {
                Store.setLastUrl(this@ProfileActivity, slot, url)
                updateNavButtons()
            }
        }

        override fun onReceivedError(
            view: WebView, request: WebResourceRequest, error: WebResourceError
        ) {
            super.onReceivedError(view, request, error)
            if (view === webView && request.isForMainFrame) {
                hideOverlay()
                loading = false
                progress.visibility = View.GONE
                updateNavButtons()
                Toast.makeText(this@ProfileActivity,
                    "Connection problem \u2014 check internet, then tap reload",
                    Toast.LENGTH_LONG).show()
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel() // never proceed past a certificate error
            Toast.makeText(
                this@ProfileActivity,
                "Secure connection problem \u2014 page not loaded", Toast.LENGTH_LONG
            ).show()
        }
    }

    private inner class ShellChrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            // Progress never jumps backward on the switch overlay.
            overlayProgress?.let {
                if (newProgress > it.progress) it.progress = newProgress
            }
            if (newProgress >= 85) hideOverlay()
            progress.progress = newProgress
            progress.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
        }

        override fun onShowFileChooser(
            view: WebView, callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            val intent = params.createIntent()
            // Offer the camera as well when images are accepted.
            val acceptsImage = params.acceptTypes.any {
                it.contains("image") || it == "*/*" || it.isEmpty()
            }
            if (acceptsImage) {
                cameraIntent()?.let { cam ->
                    intent.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(cam))
                }
            }
            return try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_FILE)
                true
            } catch (e: Exception) {
                fileCallback = null
                callback.onReceiveValue(null)
                false
            }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            // Voice notes / photos: pass the site's request through the
            // normal Android runtime-permission prompt, then grant only
            // what the user allowed.
            val needed = mutableListOf<String>()
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            ) needed.add(Manifest.permission.RECORD_AUDIO)
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources &&
                checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            ) needed.add(Manifest.permission.CAMERA)
            if (needed.isEmpty()) {
                request.grant(request.resources)
            } else {
                pendingPermission = request
                requestPermissions(needed.toTypedArray(), REQ_MEDIA)
            }
        }

        override fun onCreateWindow(
            view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
        ): Boolean {
            // Auth/pop-up windows stay inside this profile's session.
            val popup = WebView(this@ProfileActivity)
            setupWebView(popup)
            val dialog = AlertDialog.Builder(this@ProfileActivity)
                .setView(popup)
                .setNegativeButton("Close", null)
                .create()
            popup.webChromeClient = object : WebChromeClient() {
                override fun onCloseWindow(window: WebView) { dialog.dismiss() }
            }
            dialog.setOnDismissListener { popup.destroy() }
            dialog.show()
            val transport = resultMsg.obj as WebView.WebViewTransport
            transport.webView = popup
            resultMsg.sendToTarget()
            return true
        }
    }

    private var cameraUri: Uri? = null

    private fun cameraIntent(): Intent? {
        return try {
            val dir = File(cacheDir, "captures").apply { mkdirs() }
            val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(
                this, "com.arybishal.multisidebar.fileprovider", file
            )
            cameraUri = uri
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (e: Exception) {
            null
        }
    }


    // ---- Downloads: every space download saves to Downloads/MultiSidebar ----
    // https/http -> DownloadManager with this space's cookies + UA.
    // blob:/data: -> token-guarded JS bridge streams the file in 256KB
    // base64 chunks to MediaStore (API 29+, Download/MultiSidebar) or a
    // legacy public Downloads/MultiSidebar file (API 28, permission).
    private class DlRequest(val wv: WebView, val url: String,
                            val cd: String?, val mime: String?)
    private var pendingDownload: DlRequest? = null

    private class DlSession(val token: String, var name: String,
                            var mime: String?, val wv: WebView? = null) {
        var out: OutputStream? = null
        var uri: Uri? = null          // MediaStore entry (API 29+)
        var file: File? = null        // legacy file (API 28)
        var expected: Long = -1
        var written: Long = 0
        @Volatile var lastActivity: Long = System.currentTimeMillis()
    }
    private val downloadSessions =
        java.util.concurrent.ConcurrentHashMap<String, DlSession>()

    private fun toastDl(msg: String, long: Boolean = false) {
        runOnUiThread {
            try { Toast.makeText(this, msg,
                if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }
            catch (e: Exception) {}
        }
    }

    private fun sanitizeName(raw: String): String {
        var n = raw.substringAfterLast('/').substringAfterLast('\\')
            .map { c -> if (c in "\\/:*?\"<>|" || c.code < 32) '_' else c }
            .joinToString("")
            .trim().trim('.')
        if (n.isBlank()) n = "download"
        if (n.length > 120) {
            val ext = n.substringAfterLast('.', "")
            n = n.take(110) + if (ext.isNotBlank() && ext.length <= 8) ".$ext" else ""
        }
        return n
    }

    private fun extForMime(mime: String?): String? {
        val m = mime?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return MimeTypeMap.getSingleton().getExtensionFromMimeType(m) ?: when (m) {
            "video/mp4" -> "mp4"; "video/webm" -> "webm"
            "video/quicktime" -> "mov"; "image/png" -> "png"
            "image/jpeg" -> "jpg"; "image/webp" -> "webp"
            "image/gif" -> "gif"; "audio/mpeg" -> "mp3"
            "audio/wav", "audio/x-wav" -> "wav"; "application/pdf" -> "pdf"
            "text/plain" -> "txt"; "application/zip" -> "zip"
            else -> null
        }
    }

    /** Filename: Content-Disposition wins, else URL guess, else a
     *  timestamped name; extension filled from mime when missing/generic. */
    private fun downloadName(url: String, cd: String?, mime: String?): String {
        var name: String? = null
        if (!cd.isNullOrBlank()) {
            val star = Regex("""filename\*\s*=\s*(?:UTF-8'')?"?([^";]+)"?""",
                RegexOption.IGNORE_CASE).find(cd)
            val plain = Regex("""filename\s*=\s*"?([^";]+)"?""",
                RegexOption.IGNORE_CASE).find(cd)
            name = (star ?: plain)?.groupValues?.get(1)?.trim()
            name = try { java.net.URLDecoder.decode(name ?: "", "UTF-8") }
                   catch (e: Exception) { name }
        }
        if (name.isNullOrBlank() && (url.startsWith("http://") ||
                url.startsWith("https://"))) {
            name = try { URLUtil.guessFileName(url, cd, mime) }
                   catch (e: Exception) { null }
        }
        val generic = name.isNullOrBlank() ||
            name.equals("download", true) || name.equals("download.bin", true) ||
            name.equals("blob", true)
        if (generic) {
            val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            name = "multisidebar-$ts"
        }
        name = sanitizeName(name!!)
        val ext = extForMime(mime)
        val hasExt = name.contains('.') &&
            name.substringAfterLast('.').length in 1..8 &&
            !name.endsWith(".bin", true)
        if (!hasExt && ext != null)
            name = name.removeSuffix(".bin") + "." + ext
        return name
    }

    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT <= 28 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED

    private fun download(wv: WebView, url: String,
                         contentDisposition: String?, mimeType: String?) {
        val scheme = try { Uri.parse(url).scheme?.lowercase() }
                     catch (e: Exception) { null }
            ?: url.substringBefore(':', "").lowercase()
        when (scheme) {
            "https", "http" -> {
                if (needsStoragePermission()) {
                    pendingDownload = DlRequest(wv, url, contentDisposition, mimeType)
                    requestPermissions(
                        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        REQ_STORAGE)
                    return
                }
                downloadHttp(wv, url, contentDisposition, mimeType)
            }
            "blob", "data" -> {
                if (needsStoragePermission()) {
                    pendingDownload = DlRequest(wv, url, contentDisposition, mimeType)
                    requestPermissions(
                        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        REQ_STORAGE)
                    return
                }
                downloadBlob(wv, url, contentDisposition, mimeType)
            }
            else -> toastDl(
                "Downloads of type \"$scheme:\" can't be saved here", true)
        }
    }

    private fun downloadHttp(wv: WebView, url: String,
                             cd: String?, mimeType: String?) {
        try {
            val name = downloadName(url, cd, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(name)
                setDescription("MultiSidebar download")
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                // Dedicated app folder, visible in the file manager.
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, "MultiSidebar/$name")
                @Suppress("DEPRECATION")
                allowScanningByMediaScanner()
                mimeType?.substringBefore(';')?.trim()
                    ?.takeIf { it.isNotBlank() }?.let { setMimeType(it) }
                // Authenticated downloads: this space's cookies + UA,
                // so the server returns the file, not a login page.
                try {
                    CookieManager.getInstance().getCookie(url)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { addRequestHeader("Cookie", it) }
                } catch (e: Exception) {}
                try {
                    val ua = wv.settings.userAgentString
                        ?: WebSettings.getDefaultUserAgent(this@ProfileActivity)
                    if (!ua.isNullOrBlank()) addRequestHeader("User-Agent", ua)
                } catch (e: Exception) {}
            }
            val downloadId =
                (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager)
                    .enqueue(request)
            toastDl("Downloading $name to Downloads/MultiSidebar…")
            // Pending index record with the DM id; completion receiver
            // (or Library's DM backfill) records the finished file
            // WITH uri so it always lists in Library (v3.3.1).
            Media.recordPendingDownload(this, downloadId, name,
                account()?.name ?: "Space", mimeType)
        } catch (e: Exception) {
            toastDl("Download failed to start: ${e.message ?: "error"}", true)
        }
    }

    /** Download preserver hook (v3.3.2). Sites like muse.ai create a
     *  blob: URL for generated media and often revoke it the instant
     *  the download starts, so fetching it afterwards fails with
     *  "Failed to fetch" (Bishal's phone, v3.3.1). This tiny hook
     *  wraps URL.createObjectURL/revokeObjectURL to retain Blob
     *  objects (last 10, <=500 MB each) and delay revocation by
     *  10 minutes, so a download tap can still save the file.
     *  Preservation only: no page content/credential reading, no
     *  network, no tracking; original behavior/return values kept,
     *  everything try/catch, idempotent. */
    private fun installBlobHook(wv: WebView) {
        try {
            wv.evaluateJavascript(BLOB_HOOK_JS, null)
        } catch (e: Exception) {}
    }

    /** blob:/data: — multi-strategy save in page context (the only
     *  place the blob exists), streamed to native in chunks:
     *  (a) retained blob from the preserver hook, (b) fetch,
     *  (c) XMLHttpRequest, (d) DOM media element fallback (retained
     *  blob, blob fetch/xhr, or https media URL handed to native
     *  downloadHttp via bridge httpFallback), (e) data: decode.
     *  Only when every strategy fails does the user see a failure. */
    private fun downloadBlob(wv: WebView, url: String,
                             cd: String?, mimeType: String?) {
        val name = downloadName(url, cd, mimeType)
        val token = UUID.randomUUID().toString()
        val session = DlSession(token, name, mimeType, wv)
        downloadSessions[token] = session
        toastDl("Downloading $name to Downloads/MultiSidebar…")
        // Watchdog: a session with no activity for 2 minutes fails loudly
        // and cleans its partial file instead of hanging forever.
        perfHandler.postDelayed(object : Runnable {
            override fun run() {
                val s = downloadSessions[token] ?: return
                if (System.currentTimeMillis() - s.lastActivity > 120_000)
                    failSession(s, "timed out")
                else perfHandler.postDelayed(this, 30_000)
            }
        }, 30_000)
        val js = """
            (async () => {
              const B = window.MultiSidebarDownload;
              const TOKEN = ${JSONObject.quote(token)};
              const URL0 = ${JSONObject.quote(url)};
              let lastErr = "";
              async function save(b) {
                if (!b || !(b.size > 0)) return false;
                if (!B.begin(TOKEN, b.size, b.type || "")) return false;
                const CH = 262144;
                for (let off = 0; off < b.size; off += CH) {
                  const buf = await b.slice(off, off + CH).arrayBuffer();
                  const bytes = new Uint8Array(buf);
                  let bin = "";
                  for (let i = 0; i < bytes.length; i += 32768)
                    bin += String.fromCharCode.apply(null,
                      bytes.subarray(i, i + 32768));
                  if (!B.chunk(TOKEN, btoa(bin))) return false;
                }
                B.finish(TOKEN);
                return true;
              }
              function xhrBlob(u) {
                return new Promise((res, rej) => {
                  try {
                    const x = new XMLHttpRequest();
                    x.open("GET", u, true);
                    x.responseType = "blob";
                    x.onload = () => x.response ? res(x.response)
                      : rej(new Error("empty response"));
                    x.onerror = () => rej(new Error("xhr failed"));
                    x.send();
                  } catch (e) { rej(e); }
                });
              }
              function retained(u) {
                try {
                  const r = window.__msBlobs && window.__msBlobs[u];
                  return (r && r.blob) ? r.blob : null;
                } catch (e) { return null; }
              }
              function mediaUrls() {
                const out = [], seen = new Set();
                function scan(root) {
                  try {
                    root.querySelectorAll("video,audio,img,source")
                      .forEach(el => {
                        [el.currentSrc, el.src].forEach(v => {
                          if (v && !seen.has(v)) { seen.add(v); out.push(v); }
                        });
                      });
                    root.querySelectorAll("*").forEach(el => {
                      if (el.shadowRoot) scan(el.shadowRoot);
                    });
                  } catch (e) {}
                }
                try { scan(document); } catch (e) {}
                return out;
              }
              try {
                // (e) data: decode directly.
                if (URL0.startsWith("data:")) {
                  try {
                    const r = await fetch(URL0);
                    if (await save(await r.blob())) return;
                  } catch (e) { lastErr = String((e && e.message) || e); }
                }
                // (a) retained blob from the preserver hook.
                try {
                  const b = retained(URL0);
                  if (b && await save(b)) return;
                } catch (e) { lastErr = String((e && e.message) || e); }
                // (b) fetch the blob URL.
                if (!URL0.startsWith("data:")) {
                  try {
                    const r = await fetch(URL0);
                    if (await save(await r.blob())) return;
                  } catch (e) { lastErr = String((e && e.message) || e); }
                  // (c) XMLHttpRequest.
                  try {
                    if (await save(await xhrBlob(URL0))) return;
                  } catch (e) { lastErr = String((e && e.message) || e); }
                }
                // (d) DOM media fallback: the playing/shown media is
                // usually the same file the download meant.
                const urls = mediaUrls();
                for (const u of urls) {
                  try {
                    const b = retained(u);
                    if (b && await save(b)) return;
                  } catch (e) { lastErr = String((e && e.message) || e); }
                }
                for (const u of urls) {
                  if (!u.startsWith("blob:")) continue;
                  try {
                    const r = await fetch(u);
                    if (await save(await r.blob())) return;
                  } catch (e) { lastErr = String((e && e.message) || e); }
                  try {
                    if (await save(await xhrBlob(u))) return;
                  } catch (e) { lastErr = String((e && e.message) || e); }
                }
                for (const u of urls) {
                  if (/^https?:/i.test(u)) {
                    try { B.httpFallback(TOKEN, u); return; }
                    catch (e) { lastErr = String((e && e.message) || e); }
                  }
                }
                try { B.fail(TOKEN, lastErr || "file link closed"); }
                catch (_) {}
              } catch (e) {
                try { B.fail(TOKEN, String((e && e.message) || e)); }
                catch (_) {}
              }
            })();
        """.trimIndent()
        try {
            wv.evaluateJavascript(js, null)
        } catch (e: Exception) {
            failSession(session, e.message ?: "could not start")
        }
    }

    /** Open the destination for a blob/data session once its real
     *  mime/size are known; corrects the extension from the real mime. */
    @Synchronized
    private fun openSessionOutput(s: DlSession, size: Long,
                                  realMime: String?): Boolean {
        if (size > MAX_DOWNLOAD_BYTES) {
            failSessionLocked(s, "file is larger than 500 MB")
            return false
        }
        s.expected = size
        val mime = realMime?.substringBefore(';')?.trim()
            ?.takeIf { it.isNotBlank() } ?: s.mime
        s.mime = mime
        val ext = extForMime(mime)
        if (ext != null && !s.name.endsWith(".$ext", true)) {
            val base = s.name.substringBeforeLast('.', s.name)
            // Only rewrite generic/missing extensions, keep real names.
            if (!s.name.contains('.') || s.name.endsWith(".bin", true))
                s.name = sanitizeName("$base.$ext")
        }
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, s.name)
                    mime?.let { put(MediaStore.Downloads.MIME_TYPE, it) }
                    put(MediaStore.Downloads.RELATIVE_PATH,
                        "Download/MultiSidebar")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(
                    MediaStore.Downloads.getContentUri(
                        MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: throw IllegalStateException("MediaStore refused the file")
                s.uri = uri
                s.out = contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("could not open the file")
            } else {
                // API 28 legacy public Downloads/MultiSidebar (permission
                // was checked/requested before the download started).
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "MultiSidebar")
                if (!dir.exists() && !dir.mkdirs())
                    throw IllegalStateException("could not create Downloads/MultiSidebar")
                var f = File(dir, s.name)
                var i = 1
                while (f.exists()) {
                    val base = s.name.substringBeforeLast('.', s.name)
                    val e = s.name.substringAfterLast('.', "")
                    f = File(dir, if (e.isBlank()) "$base ($i)"
                                  else "$base ($i).$e")
                    i++
                }
                s.file = f; s.name = f.name
                s.out = f.outputStream()
            }
            s.lastActivity = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            failSessionLocked(s, e.message ?: "could not create the file")
            false
        }
    }

    @Synchronized
    private fun finishSessionLocked(s: DlSession) {
        if (downloadSessions.remove(s.token) == null) return
        try {
            s.out?.flush(); s.out?.close(); s.out = null
            if (s.expected > 0 && s.written != s.expected)
                throw IllegalStateException(
                    "incomplete file (${s.written}/${s.expected} bytes)")
            if (Build.VERSION.SDK_INT >= 29) {
                s.uri?.let { uri ->
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, values, null, null)
                }
            } else {
                s.file?.let { f ->
                    MediaScannerConnection.scanFile(
                        this, arrayOf(f.absolutePath),
                        arrayOf(s.mime), null)
                }
            }
            toastDl("Saved to Downloads/MultiSidebar/${s.name}", true)
            val savedUri = s.uri ?: s.file?.let { f ->
                try {
                    FileProvider.getUriForFile(this,
                        "com.arybishal.multisidebar.fileprovider", f)
                } catch (e: Exception) { Uri.fromFile(f) }
            }
            Media.recordSource(this, s.name, account()?.name ?: "Space",
                "downloaded", savedUri?.toString(), s.mime, s.written)
        } catch (e: Exception) {
            cleanupSessionOutput(s)
            toastDl("Download failed: ${e.message ?: "error"}", true)
        }
    }

    private fun cleanupSessionOutput(s: DlSession) {
        try { s.out?.close() } catch (e: Exception) {}
        s.out = null
        try { s.uri?.let { contentResolver.delete(it, null, null) } }
        catch (e: Exception) {}
        try { s.file?.delete() } catch (e: Exception) {}
    }

    @Synchronized
    private fun failSessionLocked(s: DlSession, reason: String) {
        if (downloadSessions.remove(s.token) == null) return
        cleanupSessionOutput(s)
        // Plain words for the revoked-blob-link case (all strategies
        // already tried); technical reason kept in parentheses.
        val low = reason.lowercase()
        val msg = if ("fetch" in low || "closed" in low || "xhr" in low ||
                "empty" in low || "could not read" in low)
            "Download failed: the site closed the file link before it " +
                "could be saved. Play the video once, then tap " +
                "download again. ($reason)"
        else "Download failed: $reason"
        toastDl(msg, true)
    }

    private fun failSession(s: DlSession, reason: String) =
        failSessionLocked(s, reason)

    /** Bridge exposed to pages as MultiSidebarDownload. Inert without a
     *  live native-initiated token; unknown/expired tokens are refused,
     *  so a page cannot write files on its own. */
    private val downloadBridge = object {
        @JavascriptInterface
        fun begin(token: String, size: Long, mime: String): Boolean {
            val s = downloadSessions[token] ?: return false
            return openSessionOutput(s, size, mime.ifBlank { null })
        }

        @JavascriptInterface
        fun chunk(token: String, base64: String): Boolean {
            val s = downloadSessions[token] ?: return false
            synchronized(this@ProfileActivity) {
                if (!downloadSessions.containsKey(token)) return false
                return try {
                    val bytes = Base64.decode(base64, Base64.DEFAULT)
                    if (s.written + bytes.size > MAX_DOWNLOAD_BYTES) {
                        failSessionLocked(s, "file is larger than 500 MB")
                        return false
                    }
                    val out = s.out ?: run {
                        failSessionLocked(s, "file was not opened")
                        return false
                    }
                    out.write(bytes)
                    s.written += bytes.size
                    s.lastActivity = System.currentTimeMillis()
                    true
                } catch (e: Exception) {
                    failSessionLocked(s, e.message ?: "write failed")
                    false
                }
            }
        }

        @JavascriptInterface
        fun finish(token: String) {
            val s = downloadSessions[token] ?: return
            finishSessionLocked(s)
        }

        /** DOM media fallback found an https media URL: hand it to
         *  the normal DownloadManager path (cookies + UA, same
         *  filename, Downloads/MultiSidebar, Library index). */
        @JavascriptInterface
        fun httpFallback(token: String, httpsUrl: String) {
            val s = downloadSessions.remove(token) ?: return
            cleanupSessionOutput(s)
            val wv = s.wv ?: return
            if (!httpsUrl.startsWith("https://") &&
                !httpsUrl.startsWith("http://")) {
                toastDl("Download failed: the site closed the file " +
                    "link before it could be saved. Play the video " +
                    "once, then tap download again.", true)
                return
            }
            runOnUiThread {
                downloadHttp(wv, httpsUrl,
                    "attachment; filename=\"" + s.name + "\"", s.mime)
            }
        }

        @JavascriptInterface
        fun fail(token: String, reason: String) {
            val s = downloadSessions[token] ?: return
            failSessionLocked(s, reason.ifBlank { "page could not read the file" })
        }
    }


    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE) {
            var result = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            if (result == null && resultCode == RESULT_OK && cameraUri != null) {
                result = arrayOf(cameraUri!!)
            }
            fileCallback?.onReceiveValue(result)
            fileCallback = null
            cameraUri = null
            // Media Library: copy picked/camera files to
            // Downloads/MultiSidebar/Uploads (async, after the upload
            // result is delivered — never blocks or breaks the upload).
            result?.forEach { uri ->
                try { Media.recordUploadAsync(this, uri,
                    account()?.name ?: "Space") } catch (e: Exception) {}
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            val pending = pendingDownload; pendingDownload = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED &&
                pending != null) {
                download(pending.wv, pending.url, pending.cd, pending.mime)
            } else {
                Toast.makeText(this,
                    "Storage permission denied — download not saved. " +
                        "Allow it to save into Downloads/MultiSidebar.",
                    Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode == REQ_MEDIA) {
            val req = pendingPermission ?: return
            pendingPermission = null
            val granted = req.resources.filter { res ->
                when (res) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    else -> true
                }
            }.toTypedArray()
            if (granted.isEmpty()) req.deny() else req.grant(granted)
        }
    }

    // Left-edge swipe opens the sidebar; swipe left on the open drawer closes it.
    private var touchStartX = 0f
    private var touchStartY = 0f
    private var edgeSwipe = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStartX = ev.x; touchStartY = ev.y
                edgeSwipe = !drawerOpen && ev.x < dp(this, 28)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - touchStartX
                val dy = kotlin.math.abs(ev.y - touchStartY)
                if (edgeSwipe && dx > dp(this, 64) && dy < dp(this, 80)) {
                    edgeSwipe = false; openDrawer(); return true
                }
                if (drawerOpen && dx < -dp(this, 64) && dy < dp(this, 80) &&
                    touchStartX < dp(this, 340)
                ) {
                    closeDrawer(); return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** Back navigation: drawer/find first, then page history, then
     *  Home. Back never logs out and never dead-ends on the first page. */
    fun goBackOrHome() {
        when {
            drawerOpen -> closeDrawer()
            ::findBar.isInitialized && findBar.visibility == View.VISIBLE -> closeFind()
            ::webView.isInitialized && webView.canGoBack() -> webView.goBack()
            else -> goHome()
        }
    }

    fun goHome() {
        // Budget (v3.3.0): at most the configured warm spaces stay
        // alive behind Home; MainActivity enforces on resume and
        // excess/closed processes release without logout.
        captureSnapshot()
        Store.flushWrites(this)
        startActivity(Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
    }

    /** X close: close the tab/space WITHOUT logout. Cookies, session,
     *  last page, slot and generation are all kept; the space stays
     *  saved and reopens (still logged in) from Home/Spaces/overview.
     *  This is deliberately different from Remove / Clear & sign out. */
    fun closeSpace(acc: Account) {
        Store.setClosed(this, acc.slot, true)
        Toast.makeText(this,
            "${acc.name} closed — login kept, reopen from Home",
            Toast.LENGTH_SHORT).show()
        if (acc.slot == slot) {
            CookieManager.getInstance().flush()
            if (::webView.isInitialized)
                webView.url?.let { Store.setLastUrl(this, slot, it) }
            Store.flushWrites(this)
            goHome()
            // Closed spaces always release WebView/process (login kept).
            scheduleReleaseCheck()
        } else {
            Store.enforceWarmBudget(this, slot)
            refreshTabs(force = true)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBackOrHome()

    override fun onPause() {
        resumedFlag = false
        captureSnapshot()
        super.onPause()
        // Persistence: flush the session and remember this tab's page so
        // closing the app loses nothing and reopening is still logged in.
        CookieManager.getInstance().flush()
        if (::webView.isInitialized) {
            webView.url?.let { Store.setLastUrl(this, slot, it) }
            webView.onPause()
        }
        Store.flushWrites(this)
        // Self-enforce: if we fell out of the warm budget (or were
        // closed) while switching away, release after a grace delay.
        scheduleReleaseCheck()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Favicon.clearMemory()
        // QA fix: never release immediately on trim — a warm space
        // paused for file picker/permission/upload/download must
        // survive. Route through the delayed kept-set recheck (which
        // also defers while busy); MainActivity trim enforcement
        // clears the kept set so genuinely excess spaces still go.
        if (!resumedFlag) scheduleReleaseCheck()
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            Store.enforceWarmBudget(this, slot, budgetOverride = 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        Favicon.clearMemory()
        if (!resumedFlag) scheduleReleaseCheck()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) rehideBars(this)
    }

    override fun onResume() {
        super.onResume()
        cancelPendingRelease()
        resumedFlag = true
        // This space is active now: move to front, release excess warm.
        try { Store.enforceWarmBudget(this, slot) } catch (e: Exception) {}
        rehideBars(this)
        AppLock.check(this)
        if (::webView.isInitialized) {
            webView.onResume()
            // Already-open page (e.g. first resume after an update):
            // install the download preserver without a reload.
            installBlobHook(webView)
        }
        refreshTabs()
        updateNavButtons()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized) webView.saveState(outState)
    }

    override fun onDestroy() {
        try { unregisterReceiver(clearReceiver) } catch (e: Exception) { }
        try { unregisterReceiver(releaseReceiver) } catch (e: Exception) { }
        try { downloadReceiver?.let { unregisterReceiver(it) } }
        catch (e: Exception) { }
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    private fun confirmClearData() {
        showSheet(this, "Clear this account's data?",
            "Signs this account out in this app and deletes only this " +
                "tab's saved session and browsing data. The tab stays in " +
                "the strip; other account tabs are not touched.",
            listOf(SheetItem("Clear & sign out", "Only this tab's login is cleared", Icon.TRASH, danger = true) {
                webView.stopLoading()
                webView.clearHistory(); webView.clearCache(true); webView.clearFormData()
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                    runOnUiThread { webView.loadUrl(homeUrl()) }
                }
                Store.clearLastUrl(this, slot)
                account()?.let { Snapshot.delete(this, slot, it.gen) }
                Toast.makeText(this, "Cleared \u2014 sign in again when ready", Toast.LENGTH_SHORT).show()
            }))
    }

    /** Wipe only this profile's session/data, then close its process. */
    fun clearAndClose() {
        account()?.let { Snapshot.delete(this, slot, it.gen) }
        Store.removeFromWarm(this, slot)
        try {
            if (::webView.isInitialized) {
                webView.stopLoading()
                webView.clearHistory(); webView.clearCache(true)
                webView.clearFormData()
            }
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        } catch (e: Exception) { }
        finishAndRemoveTask()
        // Process must die so a later re-add of this slot starts fresh with
        // the new data-directory generation.
        Thread { Thread.sleep(300); Process.killProcess(Process.myPid()) }.start()
    }

    companion object {
        private const val REQ_FILE = 1001
        private const val REQ_MEDIA = 1002
        private const val REQ_STORAGE = 1003
        private const val MAX_DOWNLOAD_BYTES = 500L * 1024 * 1024

        /** Download preserver hook JS (see installBlobHook). Retains
         *  the last 10 Blob objects (<=500 MB each) created via
         *  URL.createObjectURL and delays URL.revokeObjectURL for
         *  retained blobs by 10 minutes. Idempotent, try/catch,
         *  original return values preserved, no console output. */
        private const val BLOB_HOOK_JS = """
            (function(){try{
              if(window.__msHook)return;window.__msHook=1;
              var oc=URL.createObjectURL.bind(URL);
              var orv=URL.revokeObjectURL.bind(URL);
              window.__msBlobs=window.__msBlobs||{};
              var order=[];
              function evict(){while(order.length>10){var k=order.shift();
                try{delete window.__msBlobs[k];orv(k);}catch(e){}}}
              URL.createObjectURL=function(obj){
                var u=oc(obj);
                try{
                  if(obj&&typeof obj.size==="number"&&
                      obj.size<=500*1024*1024){
                    window.__msBlobs[u]={blob:obj,time:Date.now()};
                    order.push(u);evict();
                  }
                }catch(e){}
                return u;
              };
              URL.revokeObjectURL=function(u){
                try{
                  if(window.__msBlobs&&window.__msBlobs[u]){
                    setTimeout(function(){
                      try{delete window.__msBlobs[u];orv(u);}catch(e){}
                    },600000);
                    return;
                  }
                }catch(e){}
                return orv(u);
              };
            }catch(e){}})();
        """
    }
}

class ProfileActivity1 : ProfileActivity() { override val slot = 1 }
class ProfileActivity2 : ProfileActivity() { override val slot = 2 }
class ProfileActivity3 : ProfileActivity() { override val slot = 3 }
class ProfileActivity4 : ProfileActivity() { override val slot = 4 }
class ProfileActivity5 : ProfileActivity() { override val slot = 5 }
class ProfileActivity6 : ProfileActivity() { override val slot = 6 }
class ProfileActivity7 : ProfileActivity() { override val slot = 7 }
class ProfileActivity8 : ProfileActivity() { override val slot = 8 }
class ProfileActivity9 : ProfileActivity() { override val slot = 9 }
class ProfileActivity10 : ProfileActivity() { override val slot = 10 }
class ProfileActivity11 : ProfileActivity() { override val slot = 11 }
class ProfileActivity12 : ProfileActivity() { override val slot = 12 }
