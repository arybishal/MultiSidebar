package com.arybishal.multisidebar

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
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
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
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
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * One account = one activity in its own process (see App.kt). This screen
 * is only a shell: top bar + sidebar drawer + a WebView showing the
 * official site. The app injects no script, reads no page content, and
 * never sees credentials — sign-in happens on the official pages.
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

    private val clearReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra("slot", -1) == slot) clearAndClose()
        }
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
        buildUi(account)
        Updater.check(this, manual = false)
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
        drawerBox.animate().translationX(0f).setDuration(180).start()
        drawerOpen = true
    }

    private fun closeDrawer() {
        drawerBox.animate().translationX(-drawerBox.width.toFloat()).setDuration(160)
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
        wv.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            download(url, contentDisposition, mimeType)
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
            if (view === webView) {
                updateDomainBar(url)
                loading = true
                progress.visibility = View.VISIBLE
                updateNavButtons()
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            CookieManager.getInstance().flush()
            if (view === webView) {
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

    private fun download(url: String, contentDisposition: String?, mimeType: String?) {
        if (!url.startsWith("https://")) {
            Toast.makeText(this, "This download type is not supported here", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                mimeType?.let { setMimeType(it) }
            }
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            Toast.makeText(this, "Downloading $name", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Download failed to start", Toast.LENGTH_SHORT).show()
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
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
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
        // Keep profile WebViews warm behind Home (no reload on
        // return); sessions are flushed in onPause.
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
            goHome()
        } else refreshTabs(force = true)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBackOrHome()

    override fun onPause() {
        super.onPause()
        // Persistence: flush the session and remember this tab's page so
        // closing the app loses nothing and reopening is still logged in.
        CookieManager.getInstance().flush()
        if (::webView.isInitialized) {
            webView.url?.let { Store.setLastUrl(this, slot, it) }
            webView.onPause()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) rehideBars(this)
    }

    override fun onResume() {
        super.onResume()
        rehideBars(this)
        AppLock.check(this)
        if (::webView.isInitialized) webView.onResume()
        refreshTabs()
        updateNavButtons()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized) webView.saveState(outState)
    }

    override fun onDestroy() {
        try { unregisterReceiver(clearReceiver) } catch (e: Exception) { }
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
                Toast.makeText(this, "Cleared \u2014 sign in again when ready", Toast.LENGTH_SHORT).show()
            }))
    }

    /** Wipe only this profile's session/data, then close its process. */
    fun clearAndClose() {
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
