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

    private lateinit var webView: WebView
    private lateinit var drawerBox: FrameLayout
    private lateinit var scrim: View
    private lateinit var titleView: TextView
    private lateinit var hostView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var tabStrip: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var backBtn: View
    private lateinit var forwardBtn: View
    private lateinit var reloadBtn: View
    private lateinit var reloadIcon: IconView
    private lateinit var overviewBtn: View
    private lateinit var dockBox: LinearLayout
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView
    private var loading = false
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
            webView.loadUrl(Store.lastUrl(this, slot) ?: Store.HOME_URL)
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

        // Muse AI browser bar at TOP: back/forward/reload/home, lock pill, menu.
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(p.card)
            setPadding(dp(this@ProfileActivity, 4), dp(this@ProfileActivity, 6),
                dp(this@ProfileActivity, 4), dp(this@ProfileActivity, 6))
        }
        backBtn = iconButton(this, Icon.BACK, "Back", p.ink) {
            if (webView.canGoBack()) webView.goBack() }
        forwardBtn = iconButton(this, Icon.FORWARD, "Forward", p.ink) {
            if (webView.canGoForward()) webView.goForward() }
        reloadIcon = iconView(this, Icon.RELOAD, p.ink, 23)
        reloadBtn = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(this@ProfileActivity, 48), dp(this@ProfileActivity, 48))
            contentDescription = "Reload"; pressable(this)
            setOnClickListener { haptic(this)
                if (loading) webView.stopLoading() else webView.reload() }
            addView(reloadIcon.apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(this@ProfileActivity, 23), dp(this@ProfileActivity, 23),
                    Gravity.CENTER)
            })
        }
        val homeBtn = iconButton(this, Icon.HOME, "Home", p.ink) {
            webView.loadUrl(Store.HOME_URL) }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = rounded(this@ProfileActivity, 18, p.lav, p.line)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 5),
                dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 5))
            pressable(this)
            contentDescription = "Account and site — tap for accounts"
            setOnClickListener { haptic(this); openDrawer() }
        }
        titleView = label(this, account.name, 13f, p.ink, bold = true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val hostRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        }
        hostRow.addView(iconView(this, Icon.LOCK, GREEN, 12))
        hostView = label(this, " muse.ai", 12f, p.sub).apply {
            gravity = Gravity.CENTER; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        hostRow.addView(hostView)
        pill.addView(titleView); pill.addView(hostRow)
        overviewBtn = iconButton(this, Icon.GRID, "All account browsers", p.ink) {
            showOverview(this, slot,
                onPick = { acc -> if (acc.slot != slot) openProfile(this, acc.slot) },
                onChanged = { refreshTabs() })
        }
        val menuBtn = iconButton(this, Icon.DOTS, "Menu", p.ink) { showMenu() }
        for (b in listOf(backBtn, forwardBtn, reloadBtn, homeBtn)) topBar.addView(b)
        topBar.addView(pill); topBar.addView(overviewBtn); topBar.addView(menuBtn)
        content.addView(topBar)

        // Tab strip + sticky gradient + . Each tab = different Muse account.
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(p.bg)
            setPadding(0, dp(this@ProfileActivity, 8), dp(this@ProfileActivity, 12),
                dp(this@ProfileActivity, 4))
        }
        tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tabStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 2),
                dp(this@ProfileActivity, 4), dp(this@ProfileActivity, 2))
        }
        tabScroll.addView(tabStrip)
        tabRow.addView(tabScroll)
        tabRow.addView(FrameLayout(this).apply {
            background = gradient(this@ProfileActivity, 999)
            layoutParams = LinearLayout.LayoutParams(
                dp(this@ProfileActivity, 44), dp(this@ProfileActivity, 44))
            pressable(this); contentDescription = "Add account tab"
            setOnClickListener { haptic(this)
                addAccountDialog(this@ProfileActivity) { refreshTabs() } }
            addView(iconView(this@ProfileActivity, Icon.PLUS, Color.WHITE, 22).apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(this@ProfileActivity, 22), dp(this@ProfileActivity, 22),
                    Gravity.CENTER)
            })
        })
        content.addView(tabRow)

        // Honest local status chips.
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 4),
                dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 8))
        }
        val watch = Store.flag(this, "bgWatch")
        for ((text, on) in listOf(
            (if (watch) "Keep-Alive ON" else "Keep-Alive OFF") to watch,
            (if (watch) "Background Watch ON" else "Background Watch OFF") to watch,
            (if (Store.lastUrl(this, slot) != null) "Session Saved"
             else "Not signed in yet") to (Store.lastUrl(this, slot) != null))) {
            chips.addView(label(this, text, 11f, if (on) GREEN else p.sub, bold = true)
                .apply {
                    background = rounded(this@ProfileActivity, 999,
                        if (on) GREEN_BG else p.card, if (on) null else p.line)
                    setPadding(dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 5),
                        dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 5))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(this@ProfileActivity, 8) }
                })
        }
        content.addView(chips)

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

        dockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(p.bg)
        }
        content.addView(dockBox)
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
    private fun refreshTabs() {
        if (!::tabStrip.isInitialized) return
        tabStrip.removeAllViews()
        var activeTab: View? = null
        for (acc in Store.accounts(this)) {
            val active = acc.slot == slot
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (active) gradient(this@ProfileActivity, 999)
                             else rounded(this@ProfileActivity, 999, pal(this@ProfileActivity).card, pal(this@ProfileActivity).line)
                setPadding(dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 8),
                    dp(this@ProfileActivity, 16), dp(this@ProfileActivity, 8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(this@ProfileActivity, 10) }
                isClickable = true
                contentDescription = acc.name + " account browser" +
                    if (active) ", open now" else ", tap to open"
                setOnClickListener { haptic(this); if (!active) openProfile(this@ProfileActivity, acc.slot) }
                setOnLongClickListener {
                    accountMenu(this@ProfileActivity, acc, slot) {
                        Store.account(this@ProfileActivity, slot)?.let { titleView.text = it.name }
                        refreshTabs()
                    }
                    true
                }
            }
            tab.addView(avatarView(this, acc, 34, inverted = active))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(this@ProfileActivity, 10), 0, 0, 0)
            }
            texts.addView(TextView(this).apply {
                text = acc.name + if (acc.pinned) " · pinned" else ""
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (active) Color.WHITE else pal(this@ProfileActivity).ink)
                maxLines = 1
            })
            texts.addView(TextView(this).apply {
                text = if (active) "Open now" else if (isConnected(this@ProfileActivity, acc)) "Login saved" else "Not signed in"
                textSize = 11f
                setTextColor(if (active) Color.WHITE else if (isConnected(this@ProfileActivity, acc)) GREEN else pal(this@ProfileActivity).sub)
                maxLines = 1
            })
            tab.addView(texts)
            if (active) activeTab = tab
            tabStrip.addView(tab)
        }
        refreshDock()
        activeTab?.let { t ->
            tabScroll.post { tabScroll.smoothScrollTo(maxOf(0, t.left - dp(this, 16)), 0) }
        }
    }

    private fun refreshDock() {
        if (!::dockBox.isInitialized) return
        dockBox.removeAllViews()
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 8),
                dp(this@ProfileActivity, 10), dp(this@ProfileActivity, 10))
        }
        for (acc in Store.accounts(this)) {
            val active = acc.slot == slot
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = if (active) rounded(this@ProfileActivity, 18, pal(this@ProfileActivity).lav, PURPLE)
                             else rounded(this@ProfileActivity, 18, pal(this@ProfileActivity).card, pal(this@ProfileActivity).line)
                elevation = dp(this@ProfileActivity, 2).toFloat()
                setPadding(dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 8),
                    dp(this@ProfileActivity, 12), dp(this@ProfileActivity, 8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(this@ProfileActivity, 10) }
                isClickable = true
                contentDescription = acc.name + " account" + if (active) ", open now" else ""
                setOnClickListener { haptic(this); if (!active) openProfile(this@ProfileActivity, acc.slot) }
                setOnLongClickListener {
                    accountMenu(this@ProfileActivity, acc, slot) { refreshTabs(); refreshDock() }; true
                }
            }
            item.addView(avatarView(this, acc, 42))
            item.addView(TextView(this).apply {
                text = acc.name; textSize = 12f
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) PURPLE else pal(this@ProfileActivity).ink); gravity = Gravity.CENTER; maxLines = 1
                setPadding(0, dp(this@ProfileActivity, 5), 0, 0)
            })
            row.addView(item)
        }
        val more = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = rounded(this@ProfileActivity, 18, pal(this@ProfileActivity).card, pal(this@ProfileActivity).line)
            setPadding(dp(this@ProfileActivity, 16), dp(this@ProfileActivity, 12),
                dp(this@ProfileActivity, 16), dp(this@ProfileActivity, 12))
            isClickable = true; contentDescription = "All account browsers"
            setOnClickListener {
                showOverview(this@ProfileActivity, slot,
                    onPick = { acc -> if (acc.slot != slot) openProfile(this@ProfileActivity, acc.slot) },
                    onChanged = { refreshTabs(); refreshDock() })
            }
        }
        more.addView(iconView(this, Icon.GRID, PURPLE, 22))
        more.addView(label(this, "More", 12f, pal(this@ProfileActivity).ink).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(this@ProfileActivity, 4), 0, 0) })
        row.addView(more)
        scroll.addView(row); dockBox.addView(scroll)
    }

    private fun updateNavButtons() {
        if (!::webView.isInitialized) return
        backBtn.alpha = if (webView.canGoBack()) 1f else 0.3f
        forwardBtn.alpha = if (webView.canGoForward()) 1f else 0.3f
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
                Store.account(this, slot)?.let { titleView.text = it.name }
                refreshDrawer(); refreshTabs()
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
        showSheet(this, titleView.text.toString(),
            "This tab's browser · " + (webView.url?.let { Uri.parse(it).host } ?: "muse.ai"),
            listOf(
                SheetItem("All account browsers", "See every tab and its saved login", Icon.GRID) {
                    showOverview(this, slot,
                        onPick = { acc -> if (acc.slot != slot) openProfile(this, acc.slot) },
                        onChanged = { refreshTabs() })
                },
                SheetItem("Home (muse.ai)", icon = Icon.HOME) { webView.loadUrl(Store.HOME_URL) },
                SheetItem("Find in page", icon = Icon.SEARCH) { openFind() },
                SheetItem("Text size", "Current ${Store.textZoom(this)}%", Icon.TEXT) { showTextSize() },
                SheetItem("Copy link", icon = Icon.COPY) {
                    val url = webView.url ?: Store.HOME_URL
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("link", url))
                    Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
                },
                SheetItem("Share link", icon = Icon.SHARE) {
                    val url = webView.url ?: Store.HOME_URL
                    try {
                        startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, url)
                            }, "Share link"))
                    } catch (e: Exception) {
                        Toast.makeText(this, "No app to share with", Toast.LENGTH_SHORT).show()
                    }
                },
                SheetItem("Usage & subscription", "Opens muse.ai subscriptions in this tab", Icon.STAR) {
                    webView.loadUrl("https://muse.ai/subscriptions")
                },
                SheetItem("Settings · App lock", "Text size, app lock, updates", Icon.GEAR) {
                    showSettings(this,
                        onTextZoom = { zoom -> webView.settings.textZoom = zoom })
                },
                SheetItem("Rename this tab", "Name and category — login untouched", Icon.EDIT) {
                    Store.account(this, slot)?.let { acc ->
                        renameAccountDialog(this, acc) {
                            titleView.text = Store.account(this, slot)?.name ?: acc.name
                            refreshTabs()
                        }
                    }
                },
                SheetItem("How tabs work", "Each tab = a different Muse account", Icon.PEOPLE) {
                    showWelcome(this)
                },
                SheetItem("Check for updates", icon = Icon.DOWNLOAD) { Updater.check(this, manual = true) },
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
        showSheet(this, "Text size", "Applies to muse.ai pages",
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
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.mediaPlaybackRequiresUserGesture = false
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.textZoom = Store.textZoom(this)
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        // Default user agent is kept exactly as the system provides it.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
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
            if (scheme == "http") { // https only: upgrade, then re-check policy
                val upgraded = uri.buildUpon().scheme("https").build().toString()
                return if (UrlPolicy.classify(upgraded, view.url) == UrlPolicy.EXTERNAL) {
                    offerExternal(upgraded); true
                } else {
                    view.loadUrl(upgraded); true
                }
            }
            return when (UrlPolicy.classify(uri.toString(), view.url)) {
                UrlPolicy.ALLOW_MUSE, UrlPolicy.ALLOW_AUTH -> false
                UrlPolicy.BLOCK -> true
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
            showSheet(this@ProfileActivity, "Open outside the app?",
                "Only muse.ai opens inside Multi Sidebar. Open $host in your " +
                    "normal browser?",
                listOf(SheetItem("Open in browser", host, Icon.GLOBE) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (e: Exception) {
                        Toast.makeText(this@ProfileActivity,
                            "No browser found", Toast.LENGTH_SHORT).show()
                    }
                }, SheetItem("Stay here", "Keep this tab on muse.ai", Icon.SHIELD) {}))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            if (view === webView) {
                loading = true
                hostView.text = " " + (Uri.parse(url).host ?: url)
                progress.visibility = View.VISIBLE
                updateNavButtons()
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            CookieManager.getInstance().flush()
            if (view === webView) {
                loading = false
                hostView.text = " " + (Uri.parse(url).host ?: url)
                progress.visibility = View.GONE
                // Remember this tab's page (muse.ai only) for next open.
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

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            drawerOpen -> closeDrawer()
            ::findBar.isInitialized && findBar.visibility == View.VISIBLE -> closeFind()
            ::webView.isInitialized && webView.canGoBack() -> webView.goBack()
            else -> {
                // One back never exits: return Home, session stays saved.
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
            }
        }
    }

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

    override fun onResume() {
        super.onResume()
        rehideBars(this)
        AppLock.check(this)
        if (::webView.isInitialized) webView.onResume()
        Store.account(this, slot)?.let { if (::titleView.isInitialized) titleView.text = it.name }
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
                    runOnUiThread { webView.loadUrl(Store.HOME_URL) }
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
