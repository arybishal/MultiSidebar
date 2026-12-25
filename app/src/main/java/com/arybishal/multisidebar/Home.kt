package com.arybishal.multisidebar

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.app.Dialog
import android.text.InputType
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.ImageView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Option 6 lock: lavender background, white rounded cards, purple-blue
 * gradient, mascot avatars, floating bottom nav. Selecting anything
 * updates in place or restores scroll — never jumps to top.
 */
class HomeUi(private val act: Activity) {
    private var screen = "Home"
    private var query = ""
    private var chip = "All"
    private val p get() = pal(act)
    private var scroll: ScrollView? = null
    private val scrollByScreen = mutableMapOf<String, Int>()
    private var accountListBox: LinearLayout? = null
    private var libQuery = ""
    private var libListBox: LinearLayout? = null
    private var libChipRow: LinearLayout? = null
    private var chipRow: LinearLayout? = null
    private val backGuard = BackGuard()
    private val animatedScreens = mutableSetOf<String>()
    private val MAIN_TABS = listOf("Home", "Accounts", "Library", "Settings")
    private var navIndicator: View? = null
    private var navItemW = 0f
    private var swipeFromDir = 0 // +1 incoming from right, -1 from left
    // v3.2.2 Settings glitch: refresh()/onResume rebuilt the same
    // screen and replayed slideIn (alpha 0 -> 1), so Settings looked
    // like it auto opened/closed. Animate only on a real screen change.
    private var lastRenderedScreen: String? = null
    private var userNavigated = false
    // v3.3.0 perf: debounced search with stale-result cancellation.
    private val searchHandler = Handler(Looper.getMainLooper())
    private var uniSearchGen = 0
    private var spaceSearchGen = 0
    private var libSearchGen = 0
    private var uniSig = ""
    private var accountSig = ""
    private var libRenderLimit = 100
    fun hasUserNavigated() = userNavigated
    fun currentScreen() = screen


    /** Butter-smooth tab swipe on main tabs only: page follows finger,
     *  nav pill moves proportionally, release snaps (25% or fling).
     *  Vertical scroll, horizontal chip rows, text fields and taps are
     *  never stolen; WebView space screens are a different activity. */
    private inner class SwipeRoot : FrameLayout(act) {
        private var downX = 0f; private var downY = 0f
        private var dragging = false; private var blocked = false
        private var tracker: VelocityTracker? = null
        private val slop = ViewConfiguration.get(act).scaledTouchSlop

        private fun inNoSwipe(v: View, sx: Float, sy: Float): Boolean {
            val loc = IntArray(2); v.getLocationOnScreen(loc)
            val inside = sx >= loc[0] && sx < loc[0] + v.width &&
                sy >= loc[1] && sy < loc[1] + v.height
            if (!inside) return false
            if (v is HorizontalScrollView || v is EditText) return true
            if (v is ViewGroup) for (i in 0 until v.childCount)
                if (inNoSwipe(v.getChildAt(i), sx, sy)) return true
            return false
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            try {
                if (screen !in MAIN_TABS) return false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.x; downY = ev.y
                        dragging = false; blocked = inNoSwipe(this, ev.rawX, ev.rawY)
                        tracker?.recycle(); tracker = VelocityTracker.obtain()
                        tracker?.addMovement(ev)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (blocked) return false
                        tracker?.addMovement(ev)
                        val dx = ev.x - downX; val dy = ev.y - downY
                        if (kotlin.math.abs(dy) > slop &&
                            kotlin.math.abs(dy) > kotlin.math.abs(dx)) blocked = true
                        else if (kotlin.math.abs(dx) > slop &&
                            kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.6f) {
                            dragging = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        tracker?.recycle(); tracker = null
                    }
                }
            } catch (e: Exception) { return false }
            return false
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            try {
                if (!dragging) return false
                tracker?.addMovement(ev)
                val idx = MAIN_TABS.indexOf(screen)
                val w = width.toFloat().coerceAtLeast(1f)
                when (ev.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        var dx = ev.x - downX
                        if ((idx == 0 && dx > 0) ||
                            (idx == MAIN_TABS.lastIndex && dx < 0)) dx *= 0.35f
                        scroll?.translationX = dx
                        updateNavIndicator(dx)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val dx = ev.x - downX
                        tracker?.computeCurrentVelocity(1000)
                        val vx = tracker?.xVelocity ?: 0f
                        tracker?.recycle(); tracker = null
                        dragging = false
                        val dir = if (dx < 0) 1 else -1
                        val target = idx + dir
                        val commit = ev.actionMasked == MotionEvent.ACTION_UP &&
                            target in MAIN_TABS.indices &&
                            (kotlin.math.abs(dx) > w * 0.25f ||
                                (kotlin.math.abs(vx) > 900f &&
                                    (vx < 0) == (dx < 0)))
                        val sc = scroll
                        if (commit && sc != null) {
                            sc.animate().translationX(-dir * w).setDuration(animMs(act, 240))
                                .setInterpolator(
                                    android.view.animation.DecelerateInterpolator())
                                .withEndAction {
                                    swipeFromDir = dir
                                    go(MAIN_TABS[target])
                                }.start()
                            animateNavIndicator(target)
                        } else {
                            sc?.animate()?.translationX(0f)?.setDuration(animMs(act, 240))
                                ?.setInterpolator(
                                    android.view.animation.DecelerateInterpolator())
                                ?.start()
                            animateNavIndicator(idx)
                        }
                    }
                }
                return true
            } catch (e: Exception) {
                scroll?.translationX = 0f; dragging = false; return false
            }
        }
    }

    private fun updateNavIndicator(dxPx: Float) {
        val ind = navIndicator ?: return
        val idx = MAIN_TABS.indexOf(screen)
        if (idx < 0 || navItemW <= 0f) return
        val w = act.resources.displayMetrics.widthPixels.toFloat()
        val pos = (idx - dxPx / w).coerceIn(0f, (MAIN_TABS.size - 1).toFloat())
        ind.translationX = pos * navItemW
    }

    private fun animateNavIndicator(targetIdx: Int) {
        val ind = navIndicator ?: return
        if (navItemW <= 0f) return
        ind.animate().translationX(targetIdx * navItemW).setDuration(animMs(act, 240))
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    fun root(): View {
        // v2.2.7: FrameLayout so the navbar floats OVER the scrolling
        // content — no wrapper background band/strip behind the pill
        // (user screenshot: "nav bar paxadi ko teo bg hatauna paryo").
        // Page lavender extends seamlessly to the bottom edge and
        // content scrolls behind the pill.
        val root = SwipeRoot().apply { setBackgroundColor(p.bg) }
        val sc = ScrollView(act).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
            isVerticalScrollBarEnabled = false
        }
        scroll = sc
        // Pull-to-refresh on Home/Accounts (not in the WebView).
        // Pull-to-refresh fires once on RELEASE at the top and never
        // consumes scroll moves — consuming MOVE + rebuilding the whole
        // screen mid-gesture froze scrolling (v2.2.2).
        var startY = 0f
        sc.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = ev.y
                MotionEvent.ACTION_UP -> {
                    if ((screen == "Home" || screen == "Accounts" ||
                            screen == "Library") &&
                        sc.scrollY == 0 && ev.y - startY > dp(act, 110)) {
                        haptic(v); refresh()
                        Toast.makeText(act, "Refreshed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            false
        }
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            // v2.2.4: header near the top edge (status area used, not
            // wasted). v2.2.7: bottom padding clears the floating
            // navbar overlay (pill ~68dp + margins) so the last card
            // scrolls fully visible above it.
            setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 124)) // 96+ above fixed nav
        }
        sc.clipToPadding = false
        if (screen !in listOf("Home", "Accounts", "Library", "Settings", "Category"))
            header(body)
        when (screen) {
            "Home" -> home(body); "Accounts" -> accounts(body)
            "Category" -> categoryScreen(body)
            "DemoTour" -> if (Store.accounts(act).any { it.catId == "demo" })
                demoTour(body) else home(body)
            "Settings" -> settings(body); "Library" -> library(body)
            "Prompts" -> prompts(body); "Quick" -> quick(body)
            "Reminders" -> reminders(body); "Focus" -> focus(body)
            "Dashboard" -> dashboard(body); "Health" -> health(body)
            "Help" -> info(body, "Help / FAQ", HELP, "Library")
            "Sync" -> info(body, "Accounts & Sync", SYNC, "Library")
            "Safety" -> info(body, "Account safety tips", SAFETY, "Settings")
            "Permissions" -> permissions(body)
            "Themes" -> themes(body)
            "Backup" -> backup(body)
            "Sounds" -> sounds(body)
            "Automation" -> automation(body)
        }
        sc.addView(body); root.addView(sc)
        root.addView(bottomNav().apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM)
        })
        val restore = scrollByScreen[screen] ?: 0
        if (restore > 0) sc.post { sc.scrollTo(0, restore) }
        if (swipeFromDir != 0) {
            val dir = swipeFromDir; swipeFromDir = 0
            sc.translationX = dir * act.resources.displayMetrics.widthPixels.toFloat()
            sc.animate().translationX(0f).setDuration(animMs(act, 260))
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        } else if (lastRenderedScreen != screen) slideIn(body, act)
        lastRenderedScreen = screen
        return root
    }

    /** Demo space opens the in-app tour, never an external site. */
    private fun openSpace(acc: Account) {
        if (acc.catId == "demo") go("DemoTour") else openProfile(act, acc.slot)
    }

    private fun saveScroll() { scroll?.let { scrollByScreen[screen] = it.scrollY } }
    private fun refresh() { saveScroll(); (act as? MainActivity)?.refresh() }
    private fun go(s: String) {
        saveScroll(); userNavigated = true
        if (s == screen) { (act as? MainActivity)?.refresh(); return }
        screen = s; (act as? MainActivity)?.refresh()
    }
    fun openScreen(s: String) { screen = s; (act as? MainActivity)?.refresh() }

    /** One back never exits: sub-screen -> parent/Home, Home -> double-back. */
    fun handleBack(): Boolean {
        val parent = when (screen) {
            "Home" -> null
            "Accounts", "Settings", "Category", "DemoTour" -> "Home"
            "Library" -> if (libTab == "Prompts" && libFolderId != null) {
                libFolderId = null; renderLibChips(); renderLibrary(); return true
            } else if (libTab != "All") {
                libTab = "All"; refresh(); return true
            } else "Home"
            "Themes", "Permissions", "Backup", "Safety", "Sounds", "Automation" -> "Settings"
            else -> "Library"
        }
        if (parent != null) { focusRunning = false; go(parent); return true }
        if (backGuard.shouldExit()) return false
        Toast.makeText(act, "Press back again to exit", Toast.LENGTH_SHORT).show()
        return true
    }

    private fun txt(s: String, size: Float = 14f, color: Int = p.ink,
                    bold: Boolean = false, medium: Boolean = false) =
        label(act, s, size, color, bold, medium)

    private fun card(radius: Int = 16): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(act, radius, p.card, p.line)
        elevation = dp(act, 2).toFloat()
        setPadding(dp(act, 16), dp(act, 16), dp(act, 16), dp(act, 16))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(act, 6), 0, dp(act, 6)) }
    }

    private fun btn(text: String, filled: Boolean = false, icon: Icon? = null,
                    click: () -> Unit): View =
        actionButton(act, text, filled, icon, click).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 6)) }
        }

    private var rowIndex = 0
    private fun row(title: String, subtitle: String = "", icon: Icon? = null,
                    click: (() -> Unit)? = null): View {
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = cardBg(act, 16)
            elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 16), dp(act, 16), dp(act, 16), dp(act, 16))
            minimumHeight = dp(act, 64)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 5), 0, dp(act, 5)) }
            if (click != null) {
                pressable(this)
                setOnClickListener { haptic(this); click() }
            }
        }
        if (icon != null) r.addView(pastelIcon(act, icon, rowIndex++))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (icon != null) setPadding(dp(act, 12), 0, 0, 0)
        }
        t.addView(txt(title, 15f, p.ink, medium = true))
        if (subtitle.isNotEmpty()) t.addView(txt(subtitle, 12.5f, p.sub)
            .apply { setPadding(0, dp(act, 2), 0, 0); maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END })
        r.addView(t)
        if (click != null) r.addView(iconView(act, Icon.CHEVRON,
            Color.parseColor("#B9B6CC"), 18))
        return r
    }

    private fun toggleRow(title: String, subtitle: String, key: String,
                          icon: Icon, def: Boolean = false,
                          after: () -> Unit = {}): View {
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(act, 16, p.card, p.line)
            elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 16), dp(act, 16), dp(act, 16), dp(act, 16))
            minimumHeight = dp(act, 64)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 5), 0, dp(act, 5)) }
        }
        r.addView(pastelIcon(act, icon, rowIndex++))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, dp(act, 8), 0)
        }
        t.addView(txt(title, 15f, p.ink, medium = true))
        if (subtitle.isNotEmpty()) t.addView(txt(subtitle, 12.5f, p.sub)
            .apply { setPadding(0, dp(act, 2), 0, 0); maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END })
        r.addView(t)
        // In-place toggle: no re-render, scroll never jumps.
        r.addView(SwitchView(act, Store.flag(act, key, def)) { on ->
            Store.setFlag(act, key, on); after()
        })
        return r
    }

    private fun copy(text: String, msg: String = "Copied — paste it in Muse") {
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Multi Sidebar", text))
        Toast.makeText(act, msg, Toast.LENGTH_SHORT).show()
    }

    private fun connected(acc: Account) = Store.lastUrl(act, acc.slot) != null
    private fun lastActive(acc: Account): String =
        if (acc.lastActive == 0L) "Not opened yet"
        else SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH).format(Date(acc.lastActive))

    /** Relative last-used label. Dot/time = last opened only. */
    private fun relTime(ts: Long): String {
        if (ts == 0L) return "Never"
        val mins = (System.currentTimeMillis() - ts) / 60000
        return when {
            mins < 1 -> "Just now"; mins < 60 -> "${mins}m ago"
            mins < 1440 -> "${mins / 60}h ago"
            mins < 2880 -> "Yesterday"; else -> "${mins / 1440} days ago"
        }
    }

    private fun header(body: LinearLayout) {
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 2), dp(act, 4), dp(act, 2), dp(act, 12))
        }
        head.addView(FrameLayout(act).apply {
            background = rounded(act, 14, TEAL)
            layoutParams = LinearLayout.LayoutParams(dp(act, 40), dp(act, 40))
            contentDescription = "MultiSidebar logo"
            addView(txt("M", 22f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            })
        })
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, 0, 0)
        }
        t.addView(txt("MultiSidebar", 18f, p.ink, bold = true))
        t.addView(txt("Every account. Its own space.", 12.5f, p.sub))
        head.addView(t)
        head.addView(badge(act, "v${Updater.currentVersion(act)}", "gradient"))
        body.addView(head)
    }

    private fun screenTitle(body: LinearLayout, title: String, sub: String = "",
                            backTo: String? = null) {
        if (backTo != null) {
            val r = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            r.addView(iconButton(act, Icon.BACK, "Back", p.ink, p.card) { go(backTo) })
            r.addView(txt(title, 21f, p.ink, bold = true)
                .apply { setPadding(dp(act, 8), 0, 0, 0) })
            body.addView(r)
        } else body.addView(txt(title, 22f, p.ink, bold = true))
        if (sub.isNotEmpty()) body.addView(txt(sub, 13f, p.sub)
            .apply { setPadding(dp(act, 2), dp(act, 4), 0, dp(act, 10)) })
    }

    // ---------- Universal Home (v3.0.0) ----------
    private val TEAL = Color.parseColor("#5B5BD6") // indigo accent
    private val INK2C = Color.parseColor("#17181C")
    private val MUTEDC = Color.parseColor("#64676E")
    private val BORDERC = Color.parseColor("#ECECE8")
    private var currentCatId: String = "muse"
    private var uniQuery = ""
    private var uniResults: LinearLayout? = null

    private fun initialTile(text: String, color: Int, size: Int = 46,
                            radius: Int = 14): View =
        FrameLayout(act).apply {
            background = rounded(act, radius, color)
            layoutParams = LinearLayout.LayoutParams(dp(act, size), dp(act, size))
            addView(txt(text.trim().firstOrNull()?.uppercase() ?: "?",
                (size * 0.42f), Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            })
        }

    private fun tealButton(text: String, click: () -> Unit): View =
        LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = rounded(act, 16, TEAL)
            minimumHeight = dp(act, 50)
            setPadding(dp(act, 16), dp(act, 13), dp(act, 16), dp(act, 13))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 10), 0, dp(act, 6)) }
            pressable(this)
            setOnClickListener { haptic(this); click() }
            addView(txt(text, 14f, Color.WHITE, bold = true))
        }

    private fun infoBanner(text: String): View =
        LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(act, 14, Color.parseColor("#ECECFB"))
            setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 8), 0, 0) }
            addView(iconView(act, Icon.INFO, TEAL, 18))
            addView(txt(text, 12f, MUTEDC).apply {
                setPadding(dp(act, 10), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }

    private fun uniCard(click: (() -> Unit)? = null): LinearLayout =
        LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(act, 16, Color.WHITE, BORDERC)
            elevation = dp(act, 1).toFloat()
            minimumHeight = dp(act, 72)
            setPadding(dp(act, 14), dp(act, 12), dp(act, 12), dp(act, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 5), 0, dp(act, 5)) }
            if (click != null) {
                pressable(this)
                setOnClickListener { haptic(this); click() }
            }
        }

    private var homeChip = "All"
    private fun home(body: LinearLayout) {
        rowIndex = 0
        val cats0 = Store.categories(act); val accs0 = Store.accounts(act)
        if (homeChip != "All" && cats0.none { it.id == homeChip }) homeChip = "All"
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val greet = when { hour < 12 -> "Good morning"; hour < 17 -> "Good afternoon"; else -> "Good evening" }
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 2), dp(act, 6), dp(act, 2), dp(act, 14))
        }
        head.addView(FrameLayout(act).apply {
            background = rounded(act, 999, TEAL)
            layoutParams = LinearLayout.LayoutParams(dp(act, 44), dp(act, 44))
            contentDescription = "MultiSidebar"
            addView(iconView(act, Icon.SPACES, Color.WHITE, 24).apply {
                layoutParams = FrameLayout.LayoutParams(dp(act, 24), dp(act, 24), Gravity.CENTER) })
        })
        val ht = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, 0, 0)
        }
        ht.addView(txt(greet, 20f, INK2C, bold = true))
        ht.addView(txt("${accs0.size} spaces · ${cats0.size} categories", 12.5f, MUTEDC)
            .apply { setPadding(0, dp(act, 2), 0, 0) })
        head.addView(ht); head.addView(badge(act, "v${Updater.currentVersion(act)}", "gradient"))
        body.addView(head)

        // Search categories or spaces (live, in place).
        val searchBox = FrameLayout(act).apply {
            background = rounded(act, 999, Color.WHITE, BORDERC)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        searchBox.addView(iconView(act, Icon.SEARCH, MUTEDC, 18).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(act, 18), dp(act, 18), Gravity.CENTER_VERTICAL or Gravity.START)
                .apply { leftMargin = dp(act, 16) }
        })
        searchBox.addView(EditText(act).apply {
            hint = "Search spaces, categories..."; setText(uniQuery)
            setTextColor(INK2C); setHintTextColor(MUTEDC); textSize = 14f
            background = null; maxLines = 1
            setPadding(dp(act, 44), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != uniQuery) {
                        uniQuery = q
                        val gen = ++uniSearchGen
                        searchHandler.postDelayed({
                            if (gen == uniSearchGen) renderUniResults()
                        }, 120)
                    }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        body.addView(searchBox)

        val rail = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, dp(act, 16), 0); clipToPadding = false
        }
        fun railChip(label: String, id: String, dot: Int?) {
            val sel = homeChip == id
            val chipV = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = if (sel) rounded(act, 999, INK2C)
                    else rounded(act, 999, Color.WHITE, BORDERC)
                setPadding(dp(act, 14), dp(act, 8), dp(act, 14), dp(act, 8))
                minimumHeight = dp(act, 38)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(act, 8) }
                pressable(this)
                setOnClickListener { homeChip = id; haptic(this); refresh() }
            }
            if (dot != null) chipV.addView(View(act).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(dot) }
                layoutParams = LinearLayout.LayoutParams(dp(act, 8), dp(act, 8))
                    .apply { rightMargin = dp(act, 7) }
            })
            chipV.addView(txt(label, 13f, if (sel) Color.WHITE else INK2C, bold = sel)
                .apply { maxLines = 1 })
            rail.addView(chipV)
        }
        railChip("All", "All", TEAL)
        val counts0 = accs0.groupingBy { it.catId }.eachCount()
        for (cat in cats0) railChip("${cat.name} · ${counts0[cat.id] ?: 0}", cat.id, cat.color)
        body.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 12) }
            addView(rail)
        })
        val results = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        uniResults = results
        body.addView(results)
        renderUniResults()
    }

    private fun renderUniResults() {
        val box = uniResults ?: return
        val cats = Store.categories(act)
        val accounts = Store.accounts(act)
        // Skip full rebuild when nothing visible changed.
        val sig = homeChip + "|" + uniQuery + "|" +
            cats.joinToString(",") { it.id + it.name } + "|" +
            accounts.joinToString(",") {
                "${it.slot}:${it.name}:${it.closed}:${it.lastActive}:${it.catId}" }
        if (sig == uniSig && box.childCount > 0) return
        uniSig = sig
        box.removeAllViews()
        val q = uniQuery.trim()

        if (q.isNotBlank()) {
            box.addView(txt("Results", 14f, INK2C, bold = true)
                .apply { setPadding(dp(act, 2), dp(act, 16), 0, dp(act, 6)) })
            var found = false
            for (cat in cats.filter { it.name.contains(q, true) ||
                    (UrlPolicy.hostOf(it.url) ?: "").contains(q, true) }) {
                found = true; box.addView(categoryCard(cat))
            }
            for (acc in accounts.filter { it.name.contains(q, true) }) {
                found = true; box.addView(spaceCard(acc))
            }
            if (!found) box.addView(txt("Nothing matches \"$q\".", 13f, MUTEDC)
                .apply { setPadding(dp(act, 2), dp(act, 8), 0, 0) })
            return
        }

        if (homeChip != "All") {
            val cat = cats.firstOrNull { it.id == homeChip }
            if (cat != null) {
                box.addView(categoryCard(cat))
                val spaces = accounts.filter { it.catId == cat.id }
                if (spaces.isEmpty()) box.addView(txt("No spaces in ${cat.name} yet.",
                    13f, MUTEDC).apply { setPadding(dp(act, 2), dp(act, 8), 0, 0) })
                for (acc in spaces) box.addView(spaceCard(acc))
                box.addView(infoBanner("${accounts.size} of ${Store.MAX_ACCOUNTS} spaces used · Categories unlimited\nProfile isolation only — IP/device not hidden."))
                return
            }
            homeChip = "All"
        }
        // Recently used spaces (rows, mockup v3).
        val recent = accounts.filter { it.lastActive > 0 }
            .sortedByDescending { it.lastActive }.take(3)
        if (recent.isNotEmpty()) {
            box.addView(txt("Recently used", 15f, INK2C, bold = true)
                .apply { setPadding(dp(act, 2), dp(act, 18), 0, dp(act, 4)) })
            for (acc in recent) {
                val cat = Store.categoryFor(act, acc)
                val c = uniCard { openSpace(acc) }
                c.addView(siteTile(cat, 46))
                val t = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setPadding(dp(act, 12), 0, dp(act, 4), 0)
                }
                t.addView(txt(cat.name, 15f, INK2C, medium = true).apply { maxLines = 1 })
                t.addView(txt("${acc.name} · ${relTime(acc.lastActive)}", 12.5f, MUTEDC)
                    .apply { setPadding(0, dp(act, 3), 0, 0); maxLines = 1 })
                c.addView(t); c.addView(statusDot(act, true))
                box.addView(c)
            }
            box.addView(txt("● Recently opened (last used, not sign-in status)",
                11.5f, MUTEDC).apply { setPadding(dp(act, 2), dp(act, 6), 0, 0) })
        }

        box.addView(txt("Categories", 15f, INK2C, bold = true)
            .apply { setPadding(dp(act, 2), dp(act, 18), 0, dp(act, 6)) })
        val counts = accounts.groupingBy { it.catId }.eachCount()
        for (cat in cats) box.addView(categoryCard(cat, counts[cat.id] ?: 0))
        box.addView(infoBanner("${accounts.size} of ${Store.MAX_ACCOUNTS} spaces used · Categories unlimited\nProfile isolation only — IP/device not hidden."))
    }

    // Website logo tile: letter fallback, favicon loaded async + cached.
    private fun siteTile(cat: Category, size: Int): View {
        val box = FrameLayout(act).apply {
            layoutParams = LinearLayout.LayoutParams(dp(act, size), dp(act, size))
        }
        box.addView(initialTile(cat.name, cat.color, size))
        val host = UrlPolicy.hostOf(cat.url) ?: return box
        val img = android.widget.ImageView(act).apply {
            layoutParams = FrameLayout.LayoutParams(dp(act, size), dp(act, size))
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        box.addView(img)
        Favicon.load(act, host) { bmp ->
            if (bmp != null) { img.setImageBitmap(bmp); img.visibility = View.VISIBLE }
        }
        return box
    }

    private fun categoryCard(cat: Category, count: Int? = null): View {
        val n = count ?: Store.spacesIn(act, cat.id).size
        val c = uniCard { currentCatId = cat.id; go("Category") }
        c.addView(siteTile(cat, 48))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, dp(act, 4), 0)
        }
        t.addView(txt(cat.name, 15f, INK2C, medium = true).apply { maxLines = 1 })
        t.addView(txt("${UrlPolicy.hostOf(cat.url) ?: cat.url} · $n " +
            if (n == 1) "space" else "spaces", 12.5f, MUTEDC)
            .apply { setPadding(0, dp(act, 3), 0, 0); maxLines = 1 })
        c.addView(t)
        c.addView(iconView(act, Icon.CHEVRON, Color.parseColor("#B9C4C9"), 18))
        return c
    }

    private fun spaceCard(acc: Account): View {
        val cat = Store.categoryFor(act, acc)
        val c = uniCard { openSpace(acc) }
        c.setOnLongClickListener { accountMenu(act, acc, -1) { refresh() }; true }
        c.addView(siteTile(cat, 44))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, dp(act, 4), 0)
        }
        t.addView(txt(acc.name, 15f, INK2C, medium = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        t.addView(txt(cat.name + " · " + if (acc.closed) "Closed · login kept"
            else if (acc.lastActive == 0L) "Not opened yet"
            else relTime(acc.lastActive), 12.5f, MUTEDC).apply {
            setPadding(0, dp(act, 3), 0, 0); maxLines = 1 })
        c.addView(t)
        c.addView(statusDot(act, acc.lastActive > 0).apply {
            (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(act, 6) })
        c.addView(iconButton(act, Icon.DOTS, "Options for ${acc.name}", MUTEDC, null, 36) {
            accountMenu(act, acc, -1) { refresh() } })
        return c
    }

    private fun categoryScreen(body: LinearLayout) {
        val cat = Store.category(act, currentCatId)
        val spaces = Store.spacesIn(act, cat.id)
        // Colour header band (mockup v3): category colour, white text.
        val band = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(act, 20, cat.color)
            setPadding(dp(act, 14), dp(act, 14), dp(act, 14), dp(act, 16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 2), 0, dp(act, 14)) }
        }
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(iconButton(act, Icon.BACK, "Back", Color.WHITE, null, 40) { go("Home") })
        head.addView(FrameLayout(act).apply {
            background = rounded(act, 12, Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(act, 48), dp(act, 48))
                .apply { leftMargin = dp(act, 6) }
            addView(siteTile(cat, 48))
        })
        val ht = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, 0, 0)
        }
        ht.addView(txt(cat.name, 20f, Color.WHITE, bold = true).apply { maxLines = 1 })
        ht.addView(txt("${UrlPolicy.hostOf(cat.url) ?: cat.url} · ${spaces.size} " +
            if (spaces.size == 1) "space" else "spaces", 12.5f,
            Color.argb(220, 255, 255, 255)).apply { setPadding(0, dp(act, 2), 0, 0) })
        head.addView(ht)
        head.addView(iconButton(act, Icon.DOTS, "Category options", Color.WHITE, null, 40) {
            showSheet(act, cat.name,
                "${cat.url}\nNavigation: ${cat.policy} · ${spaces.size} spaces",
                listOf(
                    SheetItem("Edit category", "Name, URL and navigation policy",
                        Icon.EDIT) { categoryDialog(cat) },
                    SheetItem("Delete category",
                        if (spaces.isNotEmpty()) "Deletes this category and its ${spaces.size} spaces"
                        else "This category has no spaces",
                        Icon.TRASH, danger = true) {
                        if (Store.deleteCategory(act, cat.id)) {
                            Toast.makeText(act, "${cat.name} deleted",
                                Toast.LENGTH_SHORT).show()
                            go("Home")
                        } else Toast.makeText(act,
                            "Could not delete ${cat.name}.", Toast.LENGTH_LONG).show()
                    }))
        })
        band.addView(head)
        band.addView(txt(cat.policy, 12.5f, cat.color, bold = true).apply {
            background = rounded(act, 999, Color.WHITE)
            setPadding(dp(act, 16), dp(act, 8), dp(act, 16), dp(act, 8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 14) }
        })
        body.addView(band)

        if (spaces.isEmpty()) body.addView(txt(
            "No spaces yet. Add one and sign in on the official " +
            "${UrlPolicy.hostOf(cat.url)} page — the login stays inside that space only.",
            13f, MUTEDC).apply { setPadding(dp(act, 2), dp(act, 4), dp(act, 2), dp(act, 10)) })
        // 2-column space grid + dashed Add space + 12-max card.
        val cells = mutableListOf<View>()
        for (acc in spaces) {
            val cell = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(act, 16, Color.WHITE, BORDERC)
                elevation = dp(act, 1).toFloat()
                setPadding(dp(act, 14), dp(act, 14), dp(act, 14), dp(act, 14))
                minimumHeight = dp(act, 128)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
                pressable(this)
                setOnClickListener { haptic(this); openSpace(acc) }
                setOnLongClickListener { accountMenu(act, acc, -1) { refresh() }; true }
            }
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(siteTile(cat, 46))
            top.addView(View(act).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            // Rename tab pencil (name only, login untouched).
            top.addView(iconButton(act, Icon.EDIT, "Rename ${acc.name}",
                TEAL, null, 36) { renameTabDialog(act, acc) { refresh() } })
            top.addView(statusDot(act, acc.lastActive > 0))
            cell.addView(top)
            cell.addView(txt(acc.name, 15f, INK2C, medium = true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(act, 12), 0, 0) })
            cell.addView(txt(if (acc.closed) "Closed · login kept"
                else relTime(acc.lastActive), 12.5f, MUTEDC)
                .apply { setPadding(0, dp(act, 3), 0, 0) })
            cells.add(cell)
        }
        cells.add(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = rounded(act, 16, Color.WHITE, MUTEDC)
            setPadding(dp(act, 14), dp(act, 14), dp(act, 14), dp(act, 14))
            minimumHeight = dp(act, 128)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
            pressable(this)
            setOnClickListener { haptic(this); addSpaceDialog(cat) }
            addView(iconView(act, Icon.PLUS, TEAL, 26).apply {
                (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL })
            addView(txt("Add space", 14f, TEAL, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(act, 8), 0, 0) })
            addView(txt("${UrlPolicy.hostOf(cat.url) ?: cat.url} only\nseparate login",
                11.5f, MUTEDC).apply {
                gravity = Gravity.CENTER; maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(act, 4), 0, 0) })
        })
        cells.add(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = rounded(act, 16, Color.WHITE, BORDERC)
            setPadding(dp(act, 14), dp(act, 14), dp(act, 14), dp(act, 14))
            minimumHeight = dp(act, 128)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
            addView(txt("${Store.MAX_ACCOUNTS} max", 16f, INK2C, bold = true)
                .apply { gravity = Gravity.CENTER })
            addView(txt("isolated spaces\n${Store.accounts(act).size} used", 12.5f, MUTEDC)
                .apply { gravity = Gravity.CENTER; setPadding(0, dp(act, 4), 0, 0) })
        })
        var i = 0
        while (i < cells.size) {
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(cells[i])
            if (i + 1 < cells.size) row.addView(cells[i + 1])
            else row.addView(View(act).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            body.addView(row); i += 2
        }
        body.addView(txt("● Recently opened (last used, not sign-in status) · " +
            "Navigation: ${cat.policy}", 11.5f, MUTEDC)
            .apply { setPadding(dp(act, 2), dp(act, 10), 0, 0) })
    }

    private fun addSpaceDialog(cat: Category) {
        // v3.2.3: inside a category, + asks only the tab name. The
        // new isolated space opens the category URL only; the URL
        // was entered once on the category and is never re-asked.
        addSpaceInCategoryDialog(act, cat) { refresh() }
    }

    private fun sheetRoot(title: String, sub: String): LinearLayout {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadii = floatArrayOf(dp(act, 24).toFloat(), dp(act, 24).toFloat(),
                    dp(act, 24).toFloat(), dp(act, 24).toFloat(), 0f, 0f, 0f, 0f)
                setColor(Color.WHITE)
            }
            setPadding(dp(act, 20), dp(act, 18), dp(act, 20), dp(act, 16))
        }
        root.addView(txt(title, 17f, INK2C, bold = true))
        if (sub.isNotBlank()) root.addView(txt(sub, 13f, MUTEDC)
            .apply { setPadding(0, dp(act, 4), 0, dp(act, 12)) })
        return root
    }

    private fun dialogInput(hint: String, initial: String): EditText =
        EditText(act).apply {
            this.hint = hint; setText(initial); setSelection(text.length)
            setTextColor(INK2C); setHintTextColor(MUTEDC); textSize = 14.5f
            background = rounded(act, 14, Color.WHITE, BORDERC)
            setPadding(dp(act, 14), dp(act, 13), dp(act, 14), dp(act, 13))
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 6)) }
        }

    private fun dialogActions(dialog: Dialog, primary: String,
                              onPrimary: () -> Boolean): View {
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 12) }
        }
        bar.addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER
            background = rounded(act, 14, Color.parseColor("#F0EFEA"))
            minimumHeight = dp(act, 50)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(act, 10) }
            pressable(this)
            setOnClickListener { dialog.dismiss() }
            addView(txt("Cancel", 14f, INK2C, medium = true))
        })
        bar.addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER
            background = rounded(act, 14, TEAL)
            minimumHeight = dp(act, 50)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f)
            pressable(this)
            setOnClickListener { if (onPrimary()) dialog.dismiss() }
            addView(txt(primary, 14f, Color.WHITE, bold = true))
        })
        return bar
    }

    private fun showDialog(dialog: Dialog, root: View) {
        val scroll = MaxHeightScrollView(act, 0.85f).apply { addView(root) }
        dialog.setContentView(scroll)
        dialog.show()
        dialog.window?.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawableResource(android.R.color.transparent)
        }
        applySheetWindow(dialog.window, root)
    }

    private fun categoryDialog(existing: Category?, stayOnAccounts: Boolean = false) {
        val presets = listOf(
            Triple("Muse", "https://muse.ai", "#7C5CD6"),
            Triple("ChatGPT", "https://chatgpt.com", "#0E7C86"),
            Triple("Claude", "https://claude.ai", "#E8590C"),
            Triple("Gemini", "https://gemini.google.com", "#2F6BFF"),
            Triple("Facebook", "https://facebook.com", "#1877F2"),
            Triple("Instagram", "https://instagram.com", "#D64570"),
            Triple("YouTube", "https://youtube.com", "#E03131"),
            Triple("GitHub", "https://github.com", "#202A2E"),
            Triple("Gmail", "https://mail.google.com", "#D64545"),
            Triple("Custom Website", "", "#69787D"))
        var policy = existing?.policy ?: "Login-friendly"
        val dialog = Dialog(act)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = sheetRoot(
            if (existing == null) "Add category" else "Edit category",
            "Presets only fill the name and URL. Any website works.")
        val nameInput = dialogInput("Category name", existing?.name ?: "")
        val urlInput = dialogInput("Website URL, e.g. example.com/admin",
            existing?.url ?: "")
        urlInput.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_URI

        if (existing == null) {
            root.addView(txt("Quick presets", 13.5f, INK2C, bold = true)
                .apply { setPadding(0, 0, 0, dp(act, 8)) })
            for (i in presets.indices step 3) {
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL }
                for (j in i until minOf(i + 3, presets.size)) {
                    val (name, url, color) = presets[j]
                    val tile = LinearLayout(act).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                        background = rounded(act, 16, Color.WHITE, BORDERC)
                        setPadding(dp(act, 6), dp(act, 12), dp(act, 6), dp(act, 10))
                        minimumHeight = dp(act, 84)
                        layoutParams = LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                        ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
                        pressable(this)
                        setOnClickListener {
                            haptic(this)
                            if (name != "Custom Website") {
                                nameInput.setText(name); urlInput.setText(url)
                            } else { nameInput.setText(""); urlInput.setText("") }
                        }
                    }
                    tile.addView(initialTile(name, Color.parseColor(color), 42, 999))
                    tile.addView(txt(name, 12f, INK2C, medium = true).apply {
                        gravity = Gravity.CENTER; maxLines = 1
                        setPadding(0, dp(act, 7), 0, 0)
                    })
                    row.addView(tile)
                }
                root.addView(row)
            }
        }
        root.addView(txt("Category name", 13f, INK2C, medium = true)
            .apply { setPadding(0, dp(act, 12), 0, 0) })
        root.addView(nameInput)
        root.addView(txt("Website URL", 13f, INK2C, medium = true)
            .apply { setPadding(0, dp(act, 8), 0, 0) })
        root.addView(urlInput)
        root.addView(txt("Navigation policy", 13f, INK2C, medium = true)
            .apply { setPadding(0, dp(act, 12), 0, dp(act, 8)) })
        val policyBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        fun renderPolicies() {
            policyBox.removeAllViews()
            val policies = listOf("Strict", "Login-friendly", "Ask", "Open")
            for (i in policies.indices step 2) {
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL }
                for (j in i until minOf(i + 2, policies.size)) {
                    val pol = policies[j]; val sel = policy == pol
                    row.addView(txt(pol, 13.5f,
                        if (sel) Color.WHITE else INK2C, bold = sel).apply {
                        gravity = Gravity.CENTER; maxLines = 1
                        background = rounded(act, 999,
                            if (sel) INK2C else Color.parseColor("#F0EFEA"))
                        setPadding(dp(act, 10), dp(act, 12), dp(act, 10), dp(act, 12))
                        minimumHeight = dp(act, 48)
                        layoutParams = LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                        ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
                        pressable(this)
                        setOnClickListener { policy = pol; renderPolicies() }
                    })
                }
                policyBox.addView(row)
            }
        }
        renderPolicies()
        root.addView(policyBox)
        root.addView(dialogActions(dialog,
            if (existing == null) "CREATE CATEGORY" else "SAVE") {
            val name = nameInput.text.toString().trim()
            val url = urlInput.text.toString().trim()
            if (Store.normalizeUrl(url) == null) {
                Toast.makeText(act, "Enter a valid website URL, " +
                    "e.g. example.com", Toast.LENGTH_LONG).show()
                return@dialogActions false
            }
            if (existing == null) {
                val cat = Store.addCategory(act, name, url, policy)
                if (cat != null) {
                    currentCatId = cat.id
                    Toast.makeText(act, "${cat.name} created - add a space",
                        Toast.LENGTH_SHORT).show()
                    if (stayOnAccounts) { chip = cat.id; go("Accounts") }
                    else go("Category")
                }
            } else {
                if (Store.editCategory(act, existing.id, name, url, policy)) {
                    Toast.makeText(act, "Category saved", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
            true
        })
        showDialog(dialog, root)
    }

    private fun accountSection(body: LinearLayout) {
        val accounts = Store.accounts(act)
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 2), dp(act, 16), dp(act, 2), dp(act, 8))
        }
        head.addView(txt("Your spaces (${accounts.size}/${Store.MAX_ACCOUNTS})",
            17f, p.ink, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = gradient(act, 999)
            setPadding(dp(act, 14), dp(act, 9), dp(act, 16), dp(act, 9))
            minimumHeight = dp(act, 42)
            pressable(this)
            setOnClickListener {
                haptic(this)
                val preset = Store.categories(act).firstOrNull { it.id == chip }
                addAccountDialog(act, presetCat = preset) { refresh() }
            }
            addView(iconView(act, Icon.PLUS, Color.WHITE, 16))
            addView(txt("  Add space", 13f, Color.WHITE, bold = true))
        })
        body.addView(head)

        // Media tabs row (Prompts last, existing UI unchanged under it).
        val tabScroll = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 12) }
        }
        val tabRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, dp(act, 16), 0); clipToPadding = false
        }
        for (tab in LIB_TABS) {
            tabRow.addView(libChipView(tab, libTab == tab) {
                if (libTab != tab) {
                    libTab = tab; mediaLimit = 60; refresh()
                }
            })
        }
        tabScroll.addView(tabRow)
        body.addView(tabScroll)

        if (libTab != "Prompts") {
            mediaLibrary(body)
            return
        }

        val searchBox = FrameLayout(act).apply {
            background = rounded(act, 16, p.card, p.line)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        searchBox.addView(iconView(act, Icon.SEARCH, p.sub, 20).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(act, 20), dp(act, 20), Gravity.CENTER_VERTICAL or Gravity.START)
                .apply { leftMargin = dp(act, 14) }
        })
        searchBox.addView(EditText(act).apply {
            hint = "Search spaces..."; setText(query)
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = null; maxLines = 1
            setPadding(dp(act, 44), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != query) {
                        query = q
                        val gen = ++spaceSearchGen
                        searchHandler.postDelayed({
                            if (gen == spaceSearchGen) renderAccountList()
                        }, 120)
                    }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        body.addView(searchBox)

        val chips = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, dp(act, 16), 0); clipToPadding = false
        }
        chipRow = chips
        body.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 10) }
            addView(chips)
        })
        renderChips()

        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        accountListBox = list
        body.addView(list)
        renderAccountList()
    }

    private fun renderChips() {
        val chips = chipRow ?: return
        if (chip != "All" && Store.categories(act).none { it.id == chip })
            chip = "All" // e.g. Demo removed: no stale Demo filter/label
        chips.removeAllViews()
        // Category filter tabs from real categories (All/Work/Personal/
        // Labour when present, plus user categories). Long-press a tab
        // to edit that category.
        fun tab(label: String, id: String, cat: Category?) {
            val sel = chip == id
            chips.addView(txt(label, 13f, if (sel) Color.WHITE else p.sub,
                bold = sel).apply {
                gravity = Gravity.CENTER; maxLines = 1
                background = if (sel) gradient(act, 999)
                    else rounded(act, 999, p.lav)
                setPadding(dp(act, 16), dp(act, 9), dp(act, 16), dp(act, 9))
                minimumHeight = dp(act, 36)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(act, 8) }
                pressable(this)
                setOnClickListener {
                    if (chip != id) {
                        chip = id; haptic(this); renderChips(); renderAccountList()
                    }
                }
                if (cat != null) setOnLongClickListener {
                    haptic(this); categoryDialog(cat, stayOnAccounts = true); true
                }
            })
        }
        tab("All", "All", null)
        for (cat in Store.categories(act)) tab(cat.name, cat.id, cat)
        chips.addView(txt("+ Add Category", 13f, PURPLE, bold = true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            background = rounded(act, 999, p.card, PURPLE)
            setPadding(dp(act, 16), dp(act, 9), dp(act, 16), dp(act, 9))
            minimumHeight = dp(act, 36)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            pressable(this)
            setOnClickListener {
                haptic(this); categoryDialog(null, stayOnAccounts = true)
            }
        })
    }

    private fun renderAccountList() {
        val list = accountListBox ?: return
        val sig = chip + "|" + query + "|" + Store.lastSlot(act) + "|" +
            Store.accounts(act).joinToString(",") {
                "${it.slot}:${it.name}:${it.closed}:${it.pinned}:${it.catId}:${it.lastActive}" }
        if (sig == accountSig && list.childCount > 0) return
        accountSig = sig
        list.removeAllViews()
        val shown = Store.accounts(act).filter {
            (chip == "All" || it.catId == chip) &&
                (query.isBlank() || it.name.contains(query, true))
        }
        if (shown.isEmpty()) {
            val empty = card(20).apply { gravity = Gravity.CENTER }
            empty.addView(pastelIcon(act, Icon.SEARCH, 0, 54).apply {
                (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
            })
            empty.addView(txt("No spaces match", 15f, p.ink, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(act, 10), 0, 0)
            })
            empty.addView(txt("Try another search or category.", 13f, p.sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(act, 4), 0, 0)
            })
            list.addView(empty)
        }
        for (acc in shown) list.addView(accountCard(acc))
        list.addView(txt("Tap a space to open it. Dot = recently opened.", 12.5f, p.sub)
            .apply { setPadding(dp(act, 4), dp(act, 10), 0, dp(act, 2)) })
    }

    private fun accountCard(acc: Account): View {
        val current = acc.slot == Store.lastSlot(act)
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = if (current) rounded(act, 16, p.card, PURPLE)
                         else cardBg(act, 16)
            elevation = dp(act, 2).toFloat()
            minimumHeight = dp(act, 84)
            setPadding(dp(act, 14), dp(act, 12), dp(act, 10), dp(act, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 6)) }
            pressable(this)
            setOnClickListener { haptic(this); openSpace(acc) }
            setOnLongClickListener { accountMenu(act, acc, -1) { refresh() }; true }
        }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(siteTile(Store.categoryFor(act, acc), 48))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, dp(act, 4), 0)
        }
        val nameRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        nameRow.addView(txt(acc.name + if (acc.pinned) " · pinned" else "",
            16f, p.ink, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            // Name takes leftover width and ellipsizes; badge keeps its
            // intrinsic single-line width (v2.2.2 squeeze fix).
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        nameRow.addView(statusDot(act, acc.lastActive > 0).apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(act, 8) })
        t.addView(nameRow)
        t.addView(txt("${Store.categoryFor(act, acc).name} · " +
            if (acc.closed) "Closed · login kept"
            else if (acc.lastActive == 0L) "Not opened yet" else relTime(acc.lastActive),
            12.5f, p.sub).apply {
            setPadding(0, dp(act, 3), 0, 0); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        top.addView(t)
        top.addView(iconButton(act, Icon.EDIT, "Rename ${acc.name}", PURPLE, p.lav, 36) {
            renameTabDialog(act, acc) { refresh() }
        })
        top.addView(iconButton(act, Icon.MIC, "Voice in ${acc.name}",
            PASTEL_INKS[1], PASTELS[1], 36) { voice(acc) })
        top.addView(iconButton(act, Icon.DOTS, "Options for ${acc.name}",
            p.sub, null, 36) { accountMenu(act, acc, -1) { refresh() } })
        c.addView(top)
        return c
    }

    private fun voice(acc: Account? = null) {
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED)
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7101)
        val target = acc ?: Store.accounts(act)
            .firstOrNull { it.slot == Store.lastSlot(act) }
            ?: Store.accounts(act).firstOrNull()
        if (target != null) {
            Toast.makeText(act,
                "Opening ${target.name} — use the mic inside the Muse chat",
                Toast.LENGTH_LONG).show()
            openSpace(target)
        }
    }


    // ---------- Demo tour (fresh install: one Demo 1 space) ----------
    private fun demoTour(body: LinearLayout) {
        // Title 20sp, up to two lines, never clipped by back button row.
        val titleRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(iconButton(act, Icon.BACK, "Back", p.ink, p.card) { go("Home") })
        titleRow.addView(txt("Demo 1 — how MultiSidebar works", 20f, p.ink,
            bold = true).apply {
            maxLines = 2; includeFontPadding = true
            setLineSpacing(0f, 1.15f)
            setPadding(dp(act, 8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        body.addView(titleRow)
        body.addView(txt("This is a demo space. Nothing here signs you in anywhere.",
            13f, p.sub).apply {
            maxLines = 2; includeFontPadding = true
            setPadding(dp(act, 2), dp(act, 4), 0, dp(act, 10)) })
        fun section(icon: Icon, title: String, text: String) {
            val c = card(20)
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(pastelIcon(act, icon, title.hashCode(), 42))
            top.addView(txt(title, 16f, p.ink, bold = true).apply {
                maxLines = 2; includeFontPadding = true
                setPadding(dp(act, 12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            c.addView(top)
            // Auto-height card: full text wraps, no fixed height/clipping.
            c.addView(txt(text, 13.5f, p.sub).apply {
                maxLines = Int.MAX_VALUE; includeFontPadding = true
                setLineSpacing(0f, 1.25f)
                setPadding(0, dp(act, 10), 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            body.addView(c)
        }
        section(Icon.GRID, "Categories",
            "A category is one website, like Muse, ChatGPT, Facebook or " +
            "any custom site. Add categories from the Spaces tab with " +
            "the + Add Category chip in the filter row.")
        section(Icon.PEOPLE, "Spaces",
            "Inside a category you add spaces — one space per account. " +
            "Tap a space to open that website and sign in once; the " +
            "login stays saved in that space. Up to 12 spaces total " +
            "across all categories; categories are unlimited.")
        section(Icon.SHIELD, "Isolation",
            "Every space has its own separate browser profile: cookies, " +
            "storage and logins never mix between spaces. Honest limit: " +
            "your IP address and device are not hidden — this is " +
            "account separation, not anonymity.")
        section(Icon.FOLDER, "Library: Media + Prompts",
            "Library opens on Media: everything you download in a space " +
            "saves to Downloads/MultiSidebar and uploads are copied to " +
            "Downloads/MultiSidebar/Uploads — both show here and in " +
            "your file manager. The Prompts tab keeps your prompt " +
            "folders: search, star favourites, copy a prompt, or use " +
            "it in a space — it copies, then you paste it yourself.")
        section(Icon.GEAR, "Settings",
            "Theme, app lock, background watch, backup export/import " +
            "and updates live in Settings. Backup never includes your " +
            "logins in the settings-only export.")
        section(Icon.HOME, "Swipe between tabs",
            "Drag left or right on Home, Spaces, Library and Settings " +
            "to slide between tabs. The bottom bar pill follows your finger.")
        body.addView(btn("Add your first category", true, Icon.PLUS) {
            go("Accounts") })
        body.addView(btn("Open Library (Media + Prompts)", false, Icon.FOLDER) {
            go("Library") })
        body.addView(btn("Open Settings", false, Icon.GEAR) { go("Settings") })
        body.addView(btn("Delete Demo", false, Icon.TRASH) {
            val (dialog, root) = sheetDialog()
            root.addView(txt("Delete the Demo?", 17f, p.ink, bold = true))
            root.addView(txt("This removes the Demo category and Demo 1. " +
                "Your own categories and spaces are not touched.",
                13f, p.sub).apply { setPadding(0, dp(act, 4), 0, dp(act, 8)) })
            root.addView(actionButton(act, "Delete Demo", true, Icon.TRASH) {
                Store.deleteCategory(act, "demo")
                dialog.dismiss()
                Toast.makeText(act, "Demo deleted", Toast.LENGTH_SHORT).show()
                go("Home")
            }.apply { layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
            root.addView(actionButton(act, "Keep Demo") { dialog.dismiss() }
                .apply { layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(act, 8) } })
            showSheet(dialog, root)
        })
    }

    private fun accounts(body: LinearLayout) {
        rowIndex = 0
        screenTitle(body, "Spaces",
            "Each space is a separate isolated browser with its own saved " +
                "login, inside its category website.")
        accountSection(body)
    }

    // ---------- Settings ----------
    private fun settings(body: LinearLayout) {
        rowIndex = 0
        screenTitle(body, "Settings")
        val prof = card(16).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        prof.addView(FrameLayout(act).apply {
            background = rounded(act, 999, TEAL)
            layoutParams = LinearLayout.LayoutParams(dp(act, 48), dp(act, 48))
            addView(iconView(act, Icon.SPACES, Color.WHITE, 26).apply {
                layoutParams = FrameLayout.LayoutParams(dp(act, 26), dp(act, 26), Gravity.CENTER) })
        })
        val pt = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, 0, 0)
        }
        pt.addView(txt("MultiSidebar", 16f, p.ink, bold = true))
        pt.addView(txt("${Store.accounts(act).size} spaces · ${Store.categories(act).size} categories · v${Updater.currentVersion(act)}",
            12.5f, p.sub).apply { setPadding(0, dp(act, 2), 0, 0) })
        prof.addView(pt); body.addView(prof)
        body.addView(row("Language", "English", Icon.GLOBE) {
            Toast.makeText(act, "English is the app language", Toast.LENGTH_SHORT).show() })
        body.addView(row("Support Center", "Help, FAQ and safety", Icon.INFO) { go("Help") })
        body.addView(sectionLabel(act, "Background & notifications")
            .apply { setPadding(dp(act, 4), dp(act, 16), 0, dp(act, 4)) })
        body.addView(toggleRow("Background watch",
            "Keeps account spaces ready with a status notification. It cannot " +
                "detect new Muse messages — the web version has no official push.",
            "bgWatch", Icon.EYE) { KeepAliveService.sync(act) })
        body.addView(toggleRow("Fast preload",
            "Warms account browsers when the app opens", "fastPreload", Icon.BOLT) {
            if (Store.flag(act, "fastPreload")) preload() })
        body.addView(row("Memory mode: ${Store.memoryMode(act)}",
            "Low: open only · Balanced: +1 warm · Performance: +2 warm",
            Icon.MEMORY) {
            memoryModeSheet(act) { refresh() } })
        body.addView(toggleRow("Notifications", "Reminders and watch status",
            "notif", Icon.BELL, true) {
            if (Build.VERSION.SDK_INT >= 33 &&
                act.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED)
                act.requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7102)
        })
        body.addView(toggleRow("Sound effects", "Small tap sounds in this app",
            "sounds", Icon.SOUND) { playSound() })
        body.addView(sectionLabel(act, "Battery")
            .apply { setPadding(dp(act, 4), dp(act, 16), 0, dp(act, 4)) })
        body.addView(row("Battery: ${if (batteryUnrestricted()) "Unrestricted" else "Optimised"}",
            "Unrestricted helps background watch stay alive", Icon.BOLT) { batterySettings() })
        body.addView(row("App notification settings", "System settings for this app",
            Icon.BELL) {
            act.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, act.packageName))
        })
        body.addView(sectionLabel(act, "App")
            .apply { setPadding(dp(act, 4), dp(act, 16), 0, dp(act, 4)) })
        body.addView(row("Theme: ${Store.theme(act)}",
            "Warm white / Black / Auto app colours", Icon.PALETTE) { go("Themes") })
        body.addView(row("App lock: ${if (AppLock.enabled(act)) "ON" else "OFF"}",
            "Phone PIN / fingerprint", Icon.LOCK) { toggleAppLock(act); refresh() })
        body.addView(row("Quick messages", "Ready messages, tap to copy", Icon.CHAT) { go("Quick") })
        body.addView(row("Camera and all access",
            "Microphone, camera, notifications, battery", Icon.EYE) { go("Permissions") })
        body.addView(row("Backup export / import",
            "Account names, settings, prompts — never logins", Icon.DOWNLOAD) { go("Backup") })
        body.addView(row("Account safety tips", "Keep every account safe",
            Icon.SHIELD) { go("Safety") })
        body.addView(row("Check for updates", "Current v${Updater.currentVersion(act)}",
            Icon.REFRESH) { Updater.check(act, manual = true) })
        body.addView(txt("Multi Sidebar v${Updater.currentVersion(act)}", 12f, p.sub)
            .apply { gravity = Gravity.CENTER; setPadding(0, dp(act, 20), 0, 0) })
    }

    private fun playSound() {
        if (Store.flag(act, "sounds")) try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
                .startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        } catch (e: Exception) {}
    }

    private fun batterySettings() {
        try {
            act.startActivity(Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + act.packageName)))
        } catch (e: Exception) {
            act.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun batteryUnrestricted(): Boolean =
        act.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(act.packageName)

    private fun preload() {
        Store.accounts(act).forEach { Store.genForSlot(act, it.slot) }
        Toast.makeText(act, "Account browsers warmed", Toast.LENGTH_SHORT).show()
    }

    private fun sounds(body: LinearLayout) {
        rowIndex = 0
        screenTitle(body, "Sounds", "Sound effects in this app.", "Settings")
        body.addView(toggleRow("Sound effects", "Small tap sounds in this app",
            "sounds", Icon.SOUND) { playSound() })
        body.addView(btn("Test sound", true, Icon.PLAY) {
            try {
                ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
                    .startTone(ToneGenerator.TONE_PROP_BEEP, 200)
            } catch (e: Exception) {}
        })
    }

    private fun automation(body: LinearLayout) {
        rowIndex = 0
        screenTitle(body, "Automation",
            "Honest automation only: keep-alive and reminders. This app never " +
                "auto-types, scrapes or fakes message alerts.", "Settings")
        body.addView(toggleRow("Background watch",
            "Keeps account spaces ready with a status notification",
            "bgWatch", Icon.EYE) { KeepAliveService.sync(act) })
        body.addView(toggleRow("Fast preload",
            "Warms account browsers when the app opens", "fastPreload", Icon.BOLT) {
            if (Store.flag(act, "fastPreload")) preload() })
        body.addView(row("Reminders", "Remind me to check an account", Icon.BELL) {
            go("Reminders") })
    }

    // ---------- Library folders (v3.1.0): Library -> Folder -> Item ----------
    private var libFolderId: String? = null // null=home, all/fav/recent, else folder id
    // Media-first Library (v3.3.0): All/Downloaded/Uploaded/Videos/
    // Photos/Files are media; Prompts keeps the existing folders UI.
    private var libTab = "All"
    private val LIB_TABS = listOf("All", "Downloaded", "Uploaded",
        "Videos", "Photos", "Files", "Prompts")
    private var mediaQuery = ""
    private var mediaItems: List<Media.Entry> = emptyList()
    private var mediaLoaded = false
    private var mediaGen = 0
    private var mediaLimit = 60
    private var mediaListBox: LinearLayout? = null
    private var libSort = "Recently updated"
    private var libType = "All types"
    private var libFavOnly = false
    private val LIB_SORTS = listOf("Recently updated", "Recently used", "Most used",
        "Title A-Z", "Oldest first")
    private val LIB_TYPES = listOf("All types", "prompt", "note", "link", "template")
    private val LIB_ICONS = listOf("FOLDER", "IMAGE", "VIDEO", "WRITING", "CODE", "BUSINESS", "JOB", "STAR",
        "CHAT", "GRID", "SEARCH", "HEART", "BOOK", "PEOPLE", "GLOBE", "BELL")
    private val LIB_COLORS = listOf("#0E7C86", "#7C5CD6", "#2F6BFF", "#E8590C",
        "#0E9F6E", "#D64570", "#B97A0B", "#69787D")

    private fun libIcon(name: String): Icon =
        runCatching { Icon.valueOf(name) }.getOrDefault(Icon.FOLDER)
    /** Real Material glyph per folder kind (display only, data kept). */
    private fun folderIcon(folder: Store.LibFolder): Icon {
        val n = folder.name.lowercase()
        return when {
            "image" in n || "photo" in n -> Icon.IMAGE
            "video" in n || "reel" in n -> Icon.VIDEO
            "writ" in n || "letter" in n || "blog" in n -> Icon.WRITING
            "cod" in n || "tech" in n -> Icon.CODE
            "business" in n || "shop" in n || "market" in n -> Icon.BUSINESS
            "job" in n || "career" in n -> Icon.JOB
            else -> libIcon(folder.icon)
        }
    }
    private fun libDate(ts: Long): String =
        if (ts == 0L) "Not used yet"
        else SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(ts))

    private fun library(body: LinearLayout) {
        rowIndex = 0
        Store.ensureLibrary(act)
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val ht = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        ht.addView(txt("Library", 24f, p.ink, bold = true))
        ht.addView(txt(if (libTab == "Prompts") "Prompts in folders"
            else "Downloads & uploads from your spaces",
            12.5f, p.sub).apply { setPadding(0, dp(act, 2), 0, 0) })
        head.addView(ht)
        if (libTab == "Prompts") head.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = gradient(act, 999)
            setPadding(dp(act, 16), dp(act, 10), dp(act, 18), dp(act, 10))
            minimumHeight = dp(act, 44)
            pressable(this)
            setOnClickListener { haptic(this)
                itemSheet(null, libFolderId?.takeIf { it !in listOf("all", "fav", "recent") }) }
            addView(iconView(act, Icon.PLUS, Color.WHITE, 16))
            addView(txt(" Prompt", 13.5f, Color.WHITE, bold = true))
        })
        body.addView(head)

        // Media tabs row (Prompts last, existing UI unchanged under it).
        val tabScroll = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 12) }
        }
        val tabRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, dp(act, 16), 0); clipToPadding = false
        }
        for (tab in LIB_TABS) {
            tabRow.addView(libChipView(tab, libTab == tab) {
                if (libTab != tab) {
                    libTab = tab; mediaLimit = 60; refresh()
                }
            })
        }
        tabScroll.addView(tabRow)
        body.addView(tabScroll)

        if (libTab != "Prompts") {
            mediaLibrary(body)
            return
        }

        val searchBox = FrameLayout(act).apply {
            background = rounded(act, 999, p.card, p.line)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 12) }
        }
        searchBox.addView(iconView(act, Icon.SEARCH, p.sub, 20).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(act, 20), dp(act, 20), Gravity.CENTER_VERTICAL or Gravity.START)
                .apply { leftMargin = dp(act, 14) }
        })
        searchBox.addView(EditText(act).apply {
            hint = "Search prompts..."; setText(libQuery)
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = null; maxLines = 1
            setPadding(dp(act, 44), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != libQuery) {
                        libQuery = q; libRenderLimit = 100
                        val gen = ++libSearchGen
                        searchHandler.postDelayed({
                            if (gen != libSearchGen) return@postDelayed
                            // Filter/sort large Library lists off UI thread;
                            // stale results are dropped by generation check.
                            Thread {
                                val folders = Store.libFolders(act)
                                val items = Store.libItems(act)
                                searchHandler.post {
                                    if (gen == libSearchGen && screen == "Library")
                                        renderLibrary(folders, items)
                                }
                            }.start()
                        }, 120)
                    }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        body.addView(searchBox)

        val chipScroll = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 10) }
        }
        val chips = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, dp(act, 16), 0); clipToPadding = false
        }
        libChipRow = chips
        chipScroll.addView(chips)
        body.addView(chipScroll)
        renderLibChips()

        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        libListBox = list
        body.addView(list)
        renderLibrary()
    }


    // ---------- Media Library (v3.3.0) ----------
    private fun mediaLibrary(body: LinearLayout) {
        // Privacy: never render media thumbnails while locked.
        if (AppLock.needsUnlock(act)) {
            body.addView(txt(
                "Library is locked. Unlock to see your media.",
                14f, p.sub).apply { setPadding(dp(act, 4), dp(act, 24), 0, 0) })
            return
        }
        val searchBox = FrameLayout(act).apply {
            background = rounded(act, 999, p.card, p.line)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 12) }
        }
        searchBox.addView(iconView(act, Icon.SEARCH, p.sub, 20).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(act, 20), dp(act, 20),
                Gravity.CENTER_VERTICAL or Gravity.START)
                .apply { leftMargin = dp(act, 14) }
        })
        searchBox.addView(EditText(act).apply {
            hint = "Search media by filename..."; setText(mediaQuery)
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = null; maxLines = 1
            setPadding(dp(act, 44), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != mediaQuery) {
                        mediaQuery = q; mediaLimit = 60
                        val gen = ++mediaGen
                        searchHandler.postDelayed({
                            if (gen == mediaGen && screen == "Library")
                                renderMedia()
                        }, 120)
                    }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        body.addView(searchBox)
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        mediaListBox = list
        body.addView(list)
        renderMedia()
        loadMedia()
    }

    private var mediaLoadGen = 0

    /** Async media-index query off UI thread. Called on every Library
     *  render — tab switch, pull-to-refresh, and MainActivity onResume
     *  refresh after returning from a space — so a just-finished
     *  download/upload always appears. A load generation stops a
     *  stale (empty) result overwriting a newer one. */
    private fun loadMedia() {
        val gen = ++mediaLoadGen
        Thread {
            val items = try { Media.query(act) } catch (e: Exception) { emptyList() }
            searchHandler.post {
                if (gen == mediaLoadGen && screen == "Library" &&
                    libTab != "Prompts") {
                    mediaItems = items; mediaLoaded = true
                    renderMedia()
                }
            }
        }.start()
    }

    private fun filteredMedia(): List<Media.Entry> {
        val q = mediaQuery.trim()
        return mediaItems.filter { e ->
            when (libTab) {
                "Downloaded" -> e.kind == "downloaded"
                "Uploaded" -> e.kind == "uploaded"
                "Videos" -> e.isVideo
                "Photos" -> e.isImage
                "Files" -> !e.isVideo && !e.isImage
                else -> true
            }
        }.filter { e -> q.isBlank() || e.name.contains(q, true) ||
            (e.sourceSpace?.contains(q, true) == true) }
    }

    private fun renderMedia() {
        val list = mediaListBox ?: return
        list.removeAllViews()
        if (!mediaLoaded) {
            list.addView(txt("Loading media...", 13.5f, p.sub)
                .apply { setPadding(dp(act, 4), dp(act, 20), 0, 0) })
            return
        }
        val items = filteredMedia()
        if (items.isEmpty()) {
            val msg = when {
                mediaQuery.isNotBlank() ->
                    "No media matches \"${mediaQuery.trim()}\"."
                libTab == "Downloaded" ->
                    "No downloads yet — media you download in a space " +
                        "will appear here (Downloads/MultiSidebar)."
                libTab == "Uploaded" ->
                    "No uploads yet — files you upload in a space will " +
                        "appear here (Downloads/MultiSidebar/Uploads)."
                libTab == "Videos" -> "No videos yet — downloaded or " +
                    "uploaded videos will appear here."
                libTab == "Photos" -> "No photos yet — downloaded or " +
                    "uploaded photos will appear here."
                libTab == "Files" -> "No files yet — downloaded or " +
                    "uploaded documents will appear here."
                else -> "No media yet — downloads and uploads from your " +
                    "spaces will appear here."
            }
            list.addView(txt(msg, 13.5f, p.sub).apply {
                setPadding(dp(act, 4), dp(act, 20), dp(act, 4), 0)
            })
            return
        }
        // 3-column grid, capped rendering (Show more) like Prompts.
        val shown = items.take(mediaLimit)
        var i = 0
        while (i < shown.size) {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            for (j in 0 until 3) {
                if (i + j < shown.size) row.addView(mediaCard(shown[i + j]))
                else row.addView(View(act).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, 1, 1f).apply { setMargins(dp(act, 4), 0, dp(act, 4), 0) }
                })
            }
            list.addView(row)
            i += 3
        }
        if (items.size > mediaLimit) {
            list.addView(txt(
                "Showing $mediaLimit of ${items.size} — search to narrow down.",
                12.5f, p.sub).apply { setPadding(dp(act, 4), dp(act, 8), 0, 0) })
            list.addView(btn("Show more", false, Icon.DOWN) {
                mediaLimit += 60; renderMedia()
            })
        }
    }

    private fun mediaCard(e: Media.Entry): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(act, 16); elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 8))
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
            pressable(this)
            setOnClickListener { haptic(this); mediaSheet(e) }
            setOnLongClickListener { haptic(this); mediaSheet(e); true }
        }
        val thumbBox = FrameLayout(act).apply {
            background = rounded(act, 12, p.lav)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 104))
        }
        val fallback = iconView(act,
            when { e.isVideo -> Icon.VIDEO; e.isImage -> Icon.IMAGE
                   else -> Icon.FILE }, p.sub, 34).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(act, 34), dp(act, 34), Gravity.CENTER)
        }
        thumbBox.addView(fallback)
        val img = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
            visibility = View.GONE
        }
        thumbBox.addView(img)
        val badge = txt("", 11f, Color.WHITE, bold = true).apply {
            background = rounded(act, 999, Color.parseColor("#B3000000"))
            setPadding(dp(act, 7), dp(act, 2), dp(act, 7), dp(act, 2))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END)
                .apply { setMargins(0, 0, dp(act, 6), dp(act, 6)) }
            visibility = View.GONE
        }
        thumbBox.addView(badge)
        if (e.isImage || e.isVideo) {
            Media.thumbnail(act, e) { bmp, duration ->
                if (bmp != null) {
                    img.setImageBitmap(bmp); img.visibility = View.VISIBLE
                    fallback.visibility = View.GONE
                }
                if (e.isVideo && duration != null && duration > 0) {
                    badge.text = Media.formatDuration(duration)
                    badge.visibility = View.VISIBLE
                }
            }
        }
        card.addView(thumbBox)
        card.addView(txt(e.name, 12.5f, p.ink, bold = true).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(act, 2), dp(act, 7), dp(act, 2), 0)
        })
        val date = if (e.dateMs > 0)
            SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(e.dateMs))
            else ""
        val meta = listOf(Media.formatSize(e.size), date,
            e.sourceSpace ?: if (e.kind == "uploaded") "Uploaded" else "Downloaded")
            .filter { it.isNotBlank() }.joinToString(" · ")
        card.addView(txt(meta, 11f, p.sub).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(act, 2), dp(act, 2), dp(act, 2), 0)
        })
        return card
    }

    private fun mediaSheet(e: Media.Entry) {
        val date = if (e.dateMs > 0)
            SimpleDateFormat("d MMM yyyy, h:mm a", Locale.ENGLISH)
                .format(Date(e.dateMs)) else "Unknown"
        showSheet(act, e.name,
            "${Media.formatSize(e.size)} · $date" +
                (e.sourceSpace?.let { " · from $it" } ?: "") +
                "\n${e.path}",
            listOf(
                SheetItem("Open", "Preview with your usual app", Icon.FORWARD) {
                    try {
                        act.startActivity(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Media.shareableUri(act, e),
                                e.mime ?: "*/*")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        })
                    } catch (ex: Exception) {
                        Toast.makeText(act, "No app can open this file",
                            Toast.LENGTH_SHORT).show()
                    }
                },
                SheetItem("Share", "Send this file", Icon.SHARE) {
                    try {
                        act.startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = e.mime ?: "*/*"
                                putExtra(Intent.EXTRA_STREAM,
                                    Media.shareableUri(act, e))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }, "Share ${e.name}"))
                    } catch (ex: Exception) {
                        Toast.makeText(act, "Share failed",
                            Toast.LENGTH_SHORT).show()
                    }
                },
                SheetItem("Details",
                    "Name: ${e.name}\nSize: ${Media.formatSize(e.size)}\n" +
                        "Date: $date\nPath: ${e.path}\n" +
                        "Source: ${e.sourceSpace ?: e.kind}" +
                        (e.mime?.let { "\nType: $it" } ?: ""),
                    Icon.INFO) {},
                SheetItem("Delete", "Deletes the file from " +
                    "Downloads/MultiSidebar", Icon.TRASH, danger = true) {
                    showSheet(act, "Delete ${e.name}?",
                        "This deletes the file itself. This cannot be undone.",
                        listOf(SheetItem("Delete file", e.path, Icon.TRASH,
                            danger = true) {
                            Thread {
                                val result = Media.delete(act, e)
                                searchHandler.post {
                                    when (result) {
                                        is Media.DeleteResult.Deleted -> {
                                            Toast.makeText(act, "Deleted",
                                                Toast.LENGTH_SHORT).show()
                                            loadMedia()
                                        }
                                        is Media.DeleteResult.NeedsConsent -> {
                                            try {
                                                act.startIntentSenderForResult(
                                                    result.sender, 7201,
                                                    null, 0, 0, 0)
                                                Toast.makeText(act,
                                                    "Confirm delete, then " +
                                                        "reopen Library",
                                                    Toast.LENGTH_LONG).show()
                                            } catch (ex: Exception) {
                                                Toast.makeText(act,
                                                    "Delete failed",
                                                    Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        is Media.DeleteResult.Failed ->
                                            Toast.makeText(act,
                                                "Delete failed: ${result.reason}",
                                                Toast.LENGTH_LONG).show()
                                    }
                                }
                            }.start()
                        }))
                }
            ))
    }

    private fun libChipView(label: String, sel: Boolean, click: () -> Unit): View =
        txt(label, 13f, if (sel) Color.WHITE else p.sub, bold = sel).apply {
            gravity = Gravity.CENTER; maxLines = 1
            background = if (sel) gradient(act, 999) else rounded(act, 999, p.lav)
            setPadding(dp(act, 16), dp(act, 9), dp(act, 16), dp(act, 9))
            minimumHeight = dp(act, 36)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(act, 8) }
            pressable(this)
            setOnClickListener { haptic(this); click() }
        }

    private fun renderLibChips() {
        val chips = libChipRow ?: return
        chips.removeAllViews()
        for ((id, label) in listOf(null to "Folders", "all" to "All Items",
                "fav" to "Favourites", "recent" to "Recent")) {
            chips.addView(libChipView(label, libFolderId == id) {
                libFolderId = id; libRenderLimit = 100; renderLibChips(); renderLibrary()
            })
        }
        chips.addView(libChipView("Sort: $libSort", false) {
            libSort = LIB_SORTS[(LIB_SORTS.indexOf(libSort) + 1) % LIB_SORTS.size]
            renderLibChips(); renderLibrary()
        })
        chips.addView(libChipView("Type: $libType", libType != "All types") {
            libType = LIB_TYPES[(LIB_TYPES.indexOf(libType) + 1) % LIB_TYPES.size]
            renderLibChips(); renderLibrary()
        })
        chips.addView(libChipView("Favourites only", libFavOnly) {
            libFavOnly = !libFavOnly; renderLibChips(); renderLibrary()
        })
    }

    private fun libSection(list: LinearLayout, title: String) {
        list.addView(txt(title, 15f, p.ink, bold = true)
            .apply { setPadding(dp(act, 2), dp(act, 16), 0, dp(act, 4)) })
    }

    private fun sortedItems(items: List<Store.LibItem>): List<Store.LibItem> =
        when (libSort) {
            "Recently used" -> items.sortedByDescending { it.lastUsedAt }
            "Most used" -> items.sortedByDescending { it.useCount }
            "Title A-Z" -> items.sortedBy { it.title.lowercase() }
            "Oldest first" -> items.sortedBy { it.createdAt }
            else -> items.sortedByDescending { it.updatedAt }
        }

    private fun filteredItems(all: List<Store.LibItem>,
                              folders: List<Store.LibFolder>): List<Store.LibItem> {
        val q = libQuery.trim()
        val fname = folders.associate { it.id to it.name }
        return sortedItems(all.filter { it.archivedAt == 0L }
            .filter { !libFavOnly || it.favourite }
            .filter { libType == "All types" || it.type == libType }
            .filter { q.isBlank() || it.title.contains(q, true) ||
                it.body.contains(q, true) || it.targetTool.contains(q, true) ||
                it.tags.any { t -> t.contains(q, true) } ||
                (fname[it.folderId]?.contains(q, true) == true) })
    }

    private fun addItemRows(list: LinearLayout, items: List<Store.LibItem>,
                            folders: List<Store.LibFolder>) {
        val fname = folders.associate { it.id to it.name }
        // Cap rendered rows (v3.3.0): building 1,000s of views in a
        // ScrollView is the Library lag source; render incrementally.
        for (item in items.take(libRenderLimit)) list.addView(itemRow(item, fname[item.folderId] ?: "Folder", inFolder = libFolderId != null && libFolderId !in listOf("all", "fav", "recent")))
        if (items.size > libRenderLimit) {
            list.addView(txt(
                "Showing ${libRenderLimit} of ${items.size} — search to narrow down.",
                12.5f, p.sub).apply { setPadding(dp(act, 4), dp(act, 8), 0, 0) })
            list.addView(btn("Show more", false, Icon.DOWN) {
                libRenderLimit += 100; renderLibrary()
            })
        }
    }

    private fun itemRow(item: Store.LibItem, folderName: String, inFolder: Boolean = false): View {
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = cardBg(act, 16); elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 10), dp(act, 8), dp(act, 4), dp(act, 8))
            minimumHeight = dp(act, 64)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 3), 0, dp(act, 3)) }
            pressable(this)
            setOnClickListener { haptic(this); itemSheet(item, null) }
            setOnLongClickListener { haptic(this); itemMenu(item); true }
        }
        r.addView(pastelIcon(act, Icon.BOOK, item.folderId.hashCode(), 38))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 10), 0, dp(act, 4), 0)
        }
        t.addView(txt(item.title, 14.5f, p.ink, medium = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        // Folder detail: subtitle is only the used date (e.g. "Not used
        // yet") — folder name/tag would duplicate the folder title.
        val cleanTags = item.tags.filter { !it.equals(folderName, true) }
        val meta = if (inFolder) libDate(item.lastUsedAt)
            else folderName + (if (cleanTags.isNotEmpty())
                " · " + cleanTags.joinToString(", ") else "") +
                " · " + libDate(item.lastUsedAt)
        t.addView(txt(meta, 12f, p.sub).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(act, 2), 0, 0) })
        t.addView(txt(item.body.replace("\n", " "), 12f, p.sub).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        r.addView(t)
        r.addView(iconButton(act, Icon.STAR,
            if (item.favourite) "Remove favourite" else "Add favourite",
            if (item.favourite) PURPLE else Color.parseColor("#B9B6CC"), null, 42) {
            val folders = Store.libFolders(act); val items = Store.libItems(act)
            items.firstOrNull { it.id == item.id }?.let {
                it.favourite = !it.favourite; it.updatedAt = System.currentTimeMillis() }
            Store.saveLibrary(act, folders, items); renderLibrary()
        })
        r.addView(iconButton(act, Icon.DOTS, "Item actions", p.sub, null, 42) {
            itemMenu(item)
        })
        return r
    }

    private fun folderCard(folder: Store.LibFolder, count: Int): View {
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(act, 16, p.card, p.line)
            elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 14), dp(act, 14), dp(act, 14), dp(act, 14))
            minimumHeight = dp(act, 118)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
            pressable(this)
            setOnClickListener {
                haptic(this); libFolderId = folder.id; libRenderLimit = 100
                renderLibChips(); renderLibrary()
            }
            setOnLongClickListener { haptic(this); folderMenu(folder); true }
        }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(FrameLayout(act).apply {
            background = rounded(act, 14, folder.color)
            layoutParams = LinearLayout.LayoutParams(dp(act, 44), dp(act, 44))
            addView(iconView(act, folderIcon(folder), Color.WHITE, 22).apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(act, 22), dp(act, 22), Gravity.CENTER) })
        })
        if (folder.pinned) top.addView(iconView(act, Icon.PIN, PURPLE, 16).apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(act, 8) })
        c.addView(top)
        c.addView(txt(folder.name, 15f, p.ink, bold = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(act, 10), 0, 0) })
        c.addView(txt("$count items", 12f, p.sub)
            .apply { setPadding(0, dp(act, 3), 0, 0) })
        return c
    }

    private fun renderLibrary(preFolders: List<Store.LibFolder>? = null,
                              preItems: List<Store.LibItem>? = null) {
        val list = libListBox ?: return
        list.removeAllViews()
        val folders = preFolders ?: Store.libFolders(act)
        val all = preItems ?: Store.libItems(act)
        val items = filteredItems(all, folders)
        val q = libQuery.trim()
        val current = folders.firstOrNull { it.id == libFolderId }
        when {
            current != null -> {
                val back = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(act, 10), 0, 0)
                }
                back.addView(iconButton(act, Icon.BACK, "Back to folders",
                    p.ink, p.card) {
                    libFolderId = null; renderLibChips(); renderLibrary() })
                back.addView(txt(current.name, 20f, p.ink, bold = true)
                    .apply { setPadding(dp(act, 8), 0, 0, 0) })
                list.addView(back)
                val inside = items.filter { it.folderId == current.id }
                list.addView(txt("${inside.size} items · updated ${libDate(current.updatedAt)}",
                    12.5f, p.sub).apply { setPadding(dp(act, 2), dp(act, 4), 0, dp(act, 6)) })
                val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(actionButton(act, "Add Item", true, Icon.PLUS) {
                    itemSheet(null, current.id)
                }.apply { layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = dp(act, 10) } })
                row.addView(actionButton(act, "Folder menu", false, Icon.DOTS) {
                    folderMenu(current)
                }.apply { layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
                list.addView(row)
                if (inside.isEmpty()) {
                    list.addView(txt("No prompts in this folder yet", 15f, p.ink,
                        bold = true).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(act, 28), 0, dp(act, 4)) })
                    list.addView(txt("Add a prompt, or import a Library backup below.",
                        13f, p.sub).apply { gravity = Gravity.CENTER })
                } else addItemRows(list, inside, folders)
            }
            q.isNotBlank() || libFolderId in listOf("all", "fav", "recent") -> {
                val shown = when (libFolderId) {
                    "fav" -> items.filter { it.favourite }
                    "recent" -> items.filter { it.lastUsedAt > 0 }
                        .sortedByDescending { it.lastUsedAt }
                    else -> items
                }
                val title = when (libFolderId) {
                    "fav" -> "Favourites"; "recent" -> "Recent"
                    else -> if (q.isNotBlank()) "Results" else "All Items"
                }
                libSection(list, "$title (${shown.size})")
                if (shown.isEmpty()) list.addView(txt(
                    "Nothing here yet — star a prompt or search another word.",
                    13f, p.sub).apply { setPadding(dp(act, 4), dp(act, 6), 0, 0) })
                else addItemRows(list, shown, folders)
            }
            else -> {
                val recent = items.filter { it.lastUsedAt > 0 }
                    .sortedByDescending { it.lastUsedAt }.take(5)
                if (recent.isNotEmpty()) {
                    libSection(list, "Recent")
                    addItemRows(list, recent, folders)
                }
                val favs = items.filter { it.favourite }.take(5)
                if (favs.isNotEmpty()) {
                    libSection(list, "Favourites")
                    addItemRows(list, favs, folders)
                }
                libSection(list, "Folders")
                val visible = folders.filter { !it.archived }
                val counts = all.filter { it.archivedAt == 0L }
                    .groupingBy { it.folderId }.eachCount()
                var i = 0
                while (i < visible.size) {
                    val gridRow = LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL }
                    gridRow.addView(folderCard(visible[i], counts[visible[i].id] ?: 0))
                    if (i + 1 < visible.size)
                        gridRow.addView(folderCard(visible[i + 1],
                            counts[visible[i + 1].id] ?: 0))
                    else gridRow.addView(View(act).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            0, 1, 1f) })
                    list.addView(gridRow); i += 2
                }
                list.addView(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = rounded(act, 16, p.card, p.line)
                    setPadding(dp(act, 16), dp(act, 14), dp(act, 16), dp(act, 14))
                    minimumHeight = dp(act, 52)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(dp(act, 4), dp(act, 6), dp(act, 4), dp(act, 4)) }
                    pressable(this)
                    setOnClickListener { haptic(this); folderSheet(null) }
                    addView(iconView(act, Icon.PLUS, PURPLE, 18))
                    addView(txt(" Add folder", 14f, PURPLE, bold = true))
                })
                val archived = folders.filter { it.archived }
                if (archived.isNotEmpty()) {
                    libSection(list, "Archived folders")
                    for (f in archived) list.addView(row(f.name,
                        "Tap to restore", Icon.ARCHIVE) {
                        val fs = Store.libFolders(act)
                        fs.firstOrNull { it.id == f.id }?.archived = false
                        Store.saveLibrary(act, fs, Store.libItems(act))
                        renderLibrary()
                    })
                }
                libSection(list, "Library backup")
                list.addView(row("Export Library JSON",
                    "Folders, items, tags, favourites — no logins", Icon.DOWNLOAD) {
                    Thread {
                        val text = Store.exportLibraryJson(act)
                        act.runOnUiThread {
                            shareText(text, "MultiSidebar Library backup") }
                    }.start()
                })
                list.addView(row("Export prompts as Markdown",
                    "Readable list grouped by folder", Icon.BOOK) {
                    Thread {
                        val text = Store.exportLibraryMarkdown(act)
                        act.runOnUiThread {
                            shareText(text, "MultiSidebar Library") }
                    }.start()
                })
                list.addView(row("Import Library JSON",
                    "Merges without overwriting your prompts", Icon.UPLOAD) {
                    act.startActivityForResult(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            type = "application/json"
                            addCategory(Intent.CATEGORY_OPENABLE)
                        }, MainActivity.REQ_LIB_IMPORT)
                })
                libSection(list, "Tools")
                list.addView(row("Dashboard", "Local stats for every account",
                    Icon.GRID) { go("Dashboard") })
                list.addView(row("Account health", "Local check: session + last active",
                    Icon.HEART) { go("Health") })
                list.addView(row("Quick messages", "Tap to copy, paste in Muse",
                    Icon.CHAT) { go("Quick") })
                list.addView(row("Reminders", "Remind me to check an account",
                    Icon.BELL) { go("Reminders") })
                list.addView(row("Focus Timer", "25 minute focus, 5 minute break",
                    Icon.TIMER) { go("Focus") })
                list.addView(row("Themes", "Warm white / Black / Auto",
                    Icon.PALETTE) { go("Themes") })
                list.addView(row("Sounds", "Sound effects on/off", Icon.SOUND) { go("Sounds") })
                list.addView(row("Automation", "Keep-alive and reminders",
                    Icon.BOLT) { go("Automation") })
                list.addView(row("Accounts & Sync", "How logins and sync work",
                    Icon.REFRESH) { go("Sync") })
                list.addView(row("Backup", "Export / import names, settings, prompts",
                    Icon.DOWNLOAD) { go("Backup") })
                list.addView(row("Support Center · Help / FAQ", "Answers and safety",
                    Icon.INFO) { go("Help") })
            }
        }
    }

    private fun shareText(text: String, subject: String) {
        act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }, subject))
    }

    private fun sheetDialog(): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(act)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    dp(act, 24).toFloat(), dp(act, 24).toFloat(),
                    dp(act, 24).toFloat(), dp(act, 24).toFloat(), 0f, 0f, 0f, 0f)
                setColor(p.card)
            }
            setPadding(dp(act, 20), dp(act, 16), dp(act, 20), dp(act, 16))
        }
        return dialog to root
    }

    private fun showSheet(dialog: Dialog, root: LinearLayout) {
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawableResource(android.R.color.transparent)
        }
        applySheetWindow(dialog.window, root)
    }

    private fun sheetInput(hint: String, value: String, lines: Int = 1): EditText =
        EditText(act).apply {
            this.hint = hint; setText(value)
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = rounded(act, 14, p.bg, p.line)
            setPadding(dp(act, 14), dp(act, 11), dp(act, 14), dp(act, 11))
            if (lines > 1) {
                minLines = lines; gravity = Gravity.TOP
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 12)) }
        }

    private fun touchItem(id: String) {
        val folders = Store.libFolders(act); val items = Store.libItems(act)
        items.firstOrNull { it.id == id }?.let {
            it.useCount++; it.lastUsedAt = System.currentTimeMillis() }
        Store.saveLibrary(act, folders, items)
    }

    private fun itemMenu(item: Store.LibItem) {
        val (dialog, root) = sheetDialog()
        root.addView(txt(item.title, 17f, p.ink, bold = true))
        root.addView(txt("Choose an action", 12.5f, p.sub)
            .apply { setPadding(0, dp(act, 3), 0, dp(act, 8)) })
        fun actBtn(label: String, icon: Icon, click: () -> Unit) {
            root.addView(actionButton(act, label, false, icon) {
                dialog.dismiss(); click()
            }.apply { layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        }
        actBtn("Copy", Icon.COPY) { copy(item.body); touchItem(item.id); renderLibrary() }
        actBtn("Use in Space", Icon.GLOBE) { useInSpace(item, item.body) }
        actBtn(if (item.favourite) "Remove favourite" else "Favourite", Icon.STAR) {
            val fs = Store.libFolders(act); val items = Store.libItems(act)
            items.firstOrNull { it.id == item.id }?.let { it.favourite = !it.favourite }
            Store.saveLibrary(act, fs, items); renderLibrary()
        }
        actBtn("Duplicate", Icon.COPY) {
            val fs = Store.libFolders(act); val items = Store.libItems(act)
            val now = System.currentTimeMillis()
            items.add(0, item.copy(id = "item$now", title = item.title + " copy",
                tags = item.tags.toMutableList(), createdAt = now, updatedAt = now))
            Store.saveLibrary(act, fs, items); renderLibrary()
            Toast.makeText(act, "Duplicated", Toast.LENGTH_SHORT).show()
        }
        actBtn("Move to Folder", Icon.FOLDER) { moveItemSheet(item) }
        actBtn("Share", Icon.SHARE) { shareText(item.body, item.title) }
        actBtn("Edit", Icon.EDIT) { itemSheet(item, null) }
        actBtn("Archive", Icon.ARCHIVE) {
            val fs = Store.libFolders(act); val items = Store.libItems(act)
            items.firstOrNull { it.id == item.id }?.archivedAt =
                System.currentTimeMillis()
            Store.saveLibrary(act, fs, items); renderLibrary()
        }
        actBtn("Delete", Icon.TRASH) {
            val fs = Store.libFolders(act); val items = Store.libItems(act)
            items.removeAll { it.id == item.id }
            Store.saveLibrary(act, fs, items); renderLibrary()
            Toast.makeText(act, "Deleted", Toast.LENGTH_SHORT).show()
        }
        root.addView(actionButton(act, "Close") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        showSheet(dialog, root)
    }

    private fun moveItemSheet(item: Store.LibItem) {
        val (dialog, root) = sheetDialog()
        root.addView(txt("Move to Folder", 17f, p.ink, bold = true))
        root.addView(txt(item.title, 12.5f, p.sub)
            .apply { setPadding(0, dp(act, 3), 0, dp(act, 8)) })
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        for (f in Store.libFolders(act).filter { !it.archived }) {
            box.addView(row(f.name, if (f.id == item.folderId) "Current folder" else "",
                libIcon(f.icon)) {
                val fs = Store.libFolders(act); val items = Store.libItems(act)
                items.firstOrNull { it.id == item.id }?.let {
                    it.folderId = f.id; it.updatedAt = System.currentTimeMillis() }
                Store.saveLibrary(act, fs, items)
                dialog.dismiss(); renderLibrary()
                Toast.makeText(act, "Moved to ${f.name}", Toast.LENGTH_SHORT).show()
            })
        }
        root.addView(MaxHeightScrollView(act, 0.55f).apply {
            addView(box); isVerticalScrollBarEnabled = true })
        root.addView(actionButton(act, "Close") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        showSheet(dialog, root)
    }

    private fun useInSpace(item: Store.LibItem, text: String) {
        val (dialog, root) = sheetDialog()
        root.addView(txt("Use in Space", 17f, p.ink, bold = true))
        root.addView(txt("Copies the prompt, then opens the space. " +
            "You paste and send it yourself — nothing is auto-sent.",
            12.5f, p.sub).apply { setPadding(0, dp(act, 3), 0, dp(act, 8)) })
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val accounts = Store.accounts(act)
        if (accounts.isEmpty()) box.addView(txt(
            "No spaces yet — add a category and space on Home first.",
            13f, p.sub))
        for (acc in accounts) {
            val cat = Store.categoryFor(act, acc)
            box.addView(row(acc.name, cat.name + " · " + cat.url, Icon.GLOBE) {
                copy(text, "Prompt copied — paste it in ${acc.name}")
                touchItem(item.id); dialog.dismiss()
                openSpace(acc)
            })
        }
        root.addView(MaxHeightScrollView(act, 0.55f).apply {
            addView(box); isVerticalScrollBarEnabled = true })
        root.addView(actionButton(act, "Close") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        showSheet(dialog, root)
    }

    private fun folderMenu(folder: Store.LibFolder) {
        val (dialog, root) = sheetDialog()
        root.addView(txt(folder.name, 17f, p.ink, bold = true))
        root.addView(txt("Folder actions", 12.5f, p.sub)
            .apply { setPadding(0, dp(act, 3), 0, dp(act, 8)) })
        fun actBtn(label: String, icon: Icon, click: () -> Unit) {
            root.addView(actionButton(act, label, false, icon) {
                dialog.dismiss(); click()
            }.apply { layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        }
        actBtn("Rename / icon / color", Icon.EDIT) { folderSheet(folder) }
        actBtn(if (folder.pinned) "Unpin folder" else "Pin to top", Icon.PIN) {
            val fs = Store.libFolders(act)
            fs.firstOrNull { it.id == folder.id }?.let {
                it.pinned = !it.pinned; it.updatedAt = System.currentTimeMillis() }
            Store.saveLibrary(act, fs, Store.libItems(act)); renderLibrary()
        }
        actBtn("Move up", Icon.UP) { reorderFolder(folder, -1) }
        actBtn("Move down", Icon.DOWN) { reorderFolder(folder, 1) }
        actBtn("Archive folder", Icon.ARCHIVE) {
            val fs = Store.libFolders(act)
            fs.firstOrNull { it.id == folder.id }?.archived = true
            Store.saveLibrary(act, fs, Store.libItems(act))
            libFolderId = null; renderLibChips(); renderLibrary()
        }
        actBtn("Delete folder", Icon.TRASH) { deleteFolderSheet(folder) }
        root.addView(actionButton(act, "Close") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        showSheet(dialog, root)
    }

    private fun reorderFolder(folder: Store.LibFolder, dir: Int) {
        val fs = Store.libFolders(act).filter { !it.archived }.toMutableList()
        val i = fs.indexOfFirst { it.id == folder.id }
        val j = i + dir
        if (i < 0 || j !in fs.indices) return
        val tmp = fs[i].sort; fs[i].sort = fs[j].sort; fs[j].sort = tmp
        if (fs[i].sort == fs[j].sort) fs[i].sort += dir
        val all = Store.libFolders(act)
        for (f in fs) all.firstOrNull { it.id == f.id }?.sort = f.sort
        Store.saveLibrary(act, all, Store.libItems(act)); renderLibrary()
    }

    private fun deleteFolderSheet(folder: Store.LibFolder) {
        val (dialog, root) = sheetDialog()
        val count = Store.libItems(act).count { it.folderId == folder.id }
        root.addView(txt("Delete \"${folder.name}\"?", 17f, p.ink, bold = true))
        root.addView(txt("This folder has $count items. " +
            "Safe choice: move them to Uncategorized.", 13f, p.sub)
            .apply { setPadding(0, dp(act, 4), 0, dp(act, 8)) })
        root.addView(actionButton(act, "Move items to Uncategorized", true,
            Icon.FOLDER) {
            val fs = Store.libFolders(act); val items = Store.libItems(act)
            val target = Store.uncategorizedFolder(act, fs)
            if (target.id != folder.id) {
                items.filter { it.folderId == folder.id }
                    .forEach { it.folderId = target.id }
            }
            fs.removeAll { it.id == folder.id }
            Store.saveLibrary(act, fs, items)
            dialog.dismiss(); libFolderId = null
            renderLibChips(); renderLibrary()
            Toast.makeText(act, "Folder deleted, items kept",
                Toast.LENGTH_SHORT).show()
        }.apply { layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        root.addView(actionButton(act, "Delete folder and its items", false,
            Icon.TRASH) {
            val fs = Store.libFolders(act); val items = Store.libItems(act)
            items.removeAll { it.folderId == folder.id }
            fs.removeAll { it.id == folder.id }
            Store.saveLibrary(act, fs, items)
            dialog.dismiss(); libFolderId = null
            renderLibChips(); renderLibrary()
        }.apply { layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        root.addView(actionButton(act, "Cancel") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) } })
        showSheet(dialog, root)
    }

    private fun folderSheet(existing: Store.LibFolder?) {
        val (dialog, root) = sheetDialog()
        var icon = existing?.icon ?: "FOLDER"
        var color = existing?.color ?: Color.parseColor(LIB_COLORS[0])
        var pinned = existing?.pinned ?: false
        root.addView(txt(if (existing == null) "Add Folder" else "Edit Folder",
            17f, p.ink, bold = true))
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        box.addView(sectionLabel(act, "Folder name"))
        val nameInput = sheetInput("e.g. Image Prompts", existing?.name ?: "")
        box.addView(nameInput)
        box.addView(sectionLabel(act, "Icon"))
        val iconRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        fun renderIcons() {
            iconRow.removeAllViews()
            for (name in LIB_ICONS) {
                iconRow.addView(iconButton(act, libIcon(name), name,
                    if (icon == name) Color.WHITE else p.sub,
                    if (icon == name) PURPLE else p.lav, 44) {
                    icon = name; renderIcons()
                }.apply { (layoutParams as LinearLayout.LayoutParams)
                    .rightMargin = dp(act, 6) })
            }
        }
        renderIcons()
        box.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false; addView(iconRow) })
        box.addView(sectionLabel(act, "Color"))
        val colorRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        fun renderColors() {
            colorRow.removeAllViews()
            for (hex in LIB_COLORS) {
                val c = Color.parseColor(hex)
                colorRow.addView(FrameLayout(act).apply {
                    background = rounded(act, 999, c,
                        if (color == c) p.ink else null)
                    layoutParams = LinearLayout.LayoutParams(dp(act, 40), dp(act, 40))
                        .apply { rightMargin = dp(act, 8) }
                    pressable(this)
                    setOnClickListener { haptic(this); color = c; renderColors() }
                    if (color == c) addView(iconView(act, Icon.CHECK, Color.WHITE, 18)
                        .apply { layoutParams = FrameLayout.LayoutParams(
                            dp(act, 18), dp(act, 18), Gravity.CENTER) })
                })
            }
        }
        renderColors()
        box.addView(colorRow.apply { setPadding(0, dp(act, 6), 0, dp(act, 6)) })
        box.addView(row("Pin to top", if (pinned) "Pinned" else "Not pinned",
            Icon.PIN) { pinned = !pinned; dialog.dismiss(); folderSheet(
                (existing ?: Store.LibFolder("", nameInput.text.toString(),
                    icon, color)).copy(name = nameInput.text.toString(),
                    icon = icon, color = color, pinned = pinned)) })
        root.addView(MaxHeightScrollView(act, 0.6f).apply {
            addView(box); isVerticalScrollBarEnabled = true })
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 12) }
        }
        bar.addView(actionButton(act, "Cancel") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = dp(act, 10) } })
        bar.addView(actionButton(act, "Save Folder", true, Icon.CHECK) {
            val name = nameInput.text.toString().trim()
            if (name.isEmpty()) {
                Toast.makeText(act, "Folder name needed", Toast.LENGTH_SHORT).show()
            } else {
                val fs = Store.libFolders(act); val now = System.currentTimeMillis()
                if (existing == null || existing.id.isBlank()) {
                    fs.add(Store.LibFolder("folder$now", name, icon, color, pinned,
                        sort = (fs.maxOfOrNull { it.sort } ?: 0) + 1,
                        createdAt = now, updatedAt = now))
                } else fs.firstOrNull { it.id == existing.id }?.let {
                    it.name = name; it.icon = icon; it.color = color
                    it.pinned = pinned; it.updatedAt = now
                }
                Store.saveLibrary(act, fs, Store.libItems(act))
                dialog.dismiss(); renderLibrary()
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f) })
        root.addView(bar)
        showSheet(dialog, root)
    }

    /** Item detail/edit: fill [fields] or {variables}, preview, copy,
     *  use in space (copy + open, paste manually), edit metadata. */
    private fun itemSheet(existing: Store.LibItem?, folderId: String?) {
        val (dialog, root) = sheetDialog()
        val folders = Store.libFolders(act).filter { !it.archived }
        var selFolder = existing?.folderId ?: folderId ?: "uncategorized"
        var selType = existing?.type ?: "prompt"
        root.addView(txt(if (existing == null) "Add Prompt" else existing.title,
            17f, p.ink, bold = true))
        root.addView(txt((folders.firstOrNull { it.id == selFolder }?.name ?: "Folder") +
            " · " + selType +
            if (existing != null) " · used ${existing.useCount} times" else "",
            12.5f, p.sub).apply { setPadding(0, dp(act, 3), 0, dp(act, 10)) })
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        box.addView(sectionLabel(act, "Title"))
        val titleInput = sheetInput("e.g. My cover letter", existing?.title ?: "")
        box.addView(titleInput)
        box.addView(sectionLabel(act, "Prompt / body — [fields] and {variables} become fill-in boxes"))
        val bodyInput = sheetInput("Write a letter for [name] about {topic}…",
            existing?.body ?: "", 4)
        box.addView(bodyInput)
        box.addView(sectionLabel(act, "Folder (tap to change)"))
        val folderChipRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL }
        fun renderFolderChips() {
            folderChipRow.removeAllViews()
            for (f in folders) folderChipRow.addView(
                libChipView(f.name, selFolder == f.id) {
                    selFolder = f.id; renderFolderChips() })
        }
        renderFolderChips()
        box.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false; addView(folderChipRow) })
        box.addView(sectionLabel(act, "Type (tap to change)"))
        val typeRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        fun renderTypes() {
            typeRow.removeAllViews()
            for (t in LIB_TYPES.drop(1)) typeRow.addView(
                libChipView(t, selType == t) { selType = t; renderTypes() })
        }
        renderTypes()
        box.addView(typeRow)
        box.addView(sectionLabel(act, "Tags (comma separated)"))
        val tagsInput = sheetInput("e.g. job, letter",
            existing?.tags?.joinToString(", ") ?: "")
        box.addView(tagsInput)
        box.addView(sectionLabel(act, "Target tool"))
        val toolInput = sheetInput("e.g. Muse, ChatGPT", existing?.targetTool ?: "")
        box.addView(toolInput)
        box.addView(sectionLabel(act, "Notes"))
        val notesInput = sheetInput("Optional notes", existing?.notes ?: "")
        box.addView(notesInput)
        val fields = Regex("\\[([^\\]]+)\\]|\\{([^}]+)\\}")
            .findAll(existing?.body ?: "")
            .map { it.groupValues[1].ifBlank { it.groupValues[2] } }
            .distinct().toList()
        val inputs = mutableMapOf<String, EditText>()
        val preview = txt(existing?.body ?: "", 13.5f, p.ink)
        fun filled(): String {
            var out = bodyInput.text.toString()
            for ((name, input) in inputs) {
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) out = out.replace("[$name]", v)
                    .replace("{$name}", v)
            }
            return out
        }
        if (fields.isNotEmpty()) {
            box.addView(sectionLabel(act, "Fill in"))
            for (field in fields) {
                box.addView(sectionLabel(act,
                    field.replaceFirstChar { it.uppercase() }))
                val input = sheetInput(field, "")
                input.addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) {
                        preview.text = filled() }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                })
                inputs[field] = input
                box.addView(input)
            }
            box.addView(sectionLabel(act, "Preview — this is what copies"))
            box.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(act, 16, p.lav)
                setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(act, 6); bottomMargin = dp(act, 6) }
                addView(preview)
            })
        }
        root.addView(MaxHeightScrollView(act, 0.55f).apply {
            addView(box); isVerticalScrollBarEnabled = true })
        fun saveItem(): Store.LibItem? {
            val title = titleInput.text.toString().trim()
            val body = bodyInput.text.toString().trim()
            if (title.isEmpty() || body.isEmpty()) {
                Toast.makeText(act, "Title and prompt both needed",
                    Toast.LENGTH_SHORT).show(); return null
            }
            val fs = Store.libFolders(act); val items = Store.libItems(act)
            val now = System.currentTimeMillis()
            val tags = tagsInput.text.toString().split(",")
                .map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
            val saved: Store.LibItem
            if (existing == null) {
                saved = Store.LibItem("item$now", selFolder, title, body, selType,
                    tags, toolInput.text.toString().trim(),
                    notesInput.text.toString().trim(), false, 0, 0, now, now)
                items.add(0, saved)
            } else {
                saved = items.firstOrNull { it.id == existing.id } ?: existing
                saved.folderId = selFolder; saved.title = title; saved.body = body
                saved.type = selType; saved.tags = tags
                saved.targetTool = toolInput.text.toString().trim()
                saved.notes = notesInput.text.toString().trim()
                saved.updatedAt = now
                if (items.none { it.id == saved.id }) items.add(0, saved)
            }
            fs.firstOrNull { it.id == selFolder }?.updatedAt = now
            Store.saveLibrary(act, fs, items)
            return saved
        }
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 12) }
        }
        bar.addView(actionButton(act, "Use in Space", false, Icon.GLOBE) {
            val saved = saveItem() ?: return@actionButton
            dialog.dismiss(); useInSpace(saved, filled())
        }.apply { layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = dp(act, 10) } })
        bar.addView(actionButton(act, "Copy prompt", true, Icon.COPY) {
            val saved = saveItem() ?: return@actionButton
            copy(filled()); touchItem(saved.id)
            dialog.dismiss(); renderLibrary()
        }.apply { layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f) })
        root.addView(bar)
        val bar2 = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 8) }
        }
        bar2.addView(actionButton(act, "Save", false, Icon.CHECK) {
            if (saveItem() != null) {
                dialog.dismiss(); renderLibrary()
                Toast.makeText(act, "Saved in Library", Toast.LENGTH_SHORT).show()
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = dp(act, 10) } })
        bar2.addView(actionButton(act, "Close") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        root.addView(bar2)
        showSheet(dialog, root)
    }

    private fun info(body: LinearLayout, title: String, text: String, backTo: String) {
        screenTitle(body, title, "", backTo)
        val c = card(20)
        c.addView(txt(text, 14.5f, p.ink))
        body.addView(c)
    }

    private fun dashboard(body: LinearLayout) {
        screenTitle(body, "Dashboard", "Local stats on this phone.", "Library")
        for (acc in Store.accounts(act)) {
            val c = card(20)
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(avatarView(act, acc, 46))
            top.addView(txt(acc.name, 16f, p.ink, bold = true).apply {
                setPadding(dp(act, 12), 0, 0, 0); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            c.addView(top)
            c.addView(txt("${acc.category} · " +
                (if (acc.lastActive > 0) "Opened " + relTime(acc.lastActive) else "Not opened yet") +
                "\nLast active: ${lastActive(acc)}\nOpened ${acc.opens} times",
                13f, p.sub).apply { setPadding(0, dp(act, 10), 0, 0) })
            c.addView(btn("Open ${acc.name}", true, Icon.GLOBE) { openSpace(acc) })
            body.addView(c)
        }
    }

    private fun health(body: LinearLayout) {
        screenTitle(body, "Account health",
            "Local check only — saved session and last activity on this phone, " +
                "not Muse's servers.", "Library")
        for (acc in Store.accounts(act)) {
            val score = (if (connected(acc)) 60 else 0) +
                (if (acc.lastActive > 0) 25 else 0) + (if (acc.opens > 0) 15 else 0)
            val c = card(20)
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(avatarView(act, acc, 46))
            val t = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(dp(act, 12), 0, 0, 0)
            }
            t.addView(txt(acc.name, 16f, p.ink, bold = true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            t.addView(txt(when {
                score >= 85 -> "Healthy — session saved and recently used."
                score >= 60 -> "Okay — session saved. Open it to refresh activity."
                else -> "Needs sign-in — tap the account and sign in once."
            }, 12.5f, p.sub))
            top.addView(t)
            top.addView(badge(act, "$score/100", if (score >= 60) "current" else "inactive"))
            c.addView(top)
            body.addView(c)
        }
    }

    // ---------- Prompts / quick ----------
    private fun textLibrary(body: LinearLayout, title: String, key: String,
                            ready: List<Pair<String, String>>) {
        screenTitle(body, title,
            "Tap to copy, then paste inside Muse. Long-press a saved item to delete.",
            "Library")
        val input = EditText(act).apply {
            hint = "Write a new one…"; setTextColor(p.ink); setHintTextColor(p.sub)
            textSize = 14.5f
            background = rounded(act, 16, p.card, p.line)
            setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12))
            minLines = 2
        }
        body.addView(input)
        body.addView(btn("Save", true, Icon.CHECK) {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) {
                val list = Store.textList(act, key); list.add(0, t)
                Store.saveTextList(act, key, list); refresh()
            }
        })
        body.addView(btn("Export / backup (share)", false, Icon.SHARE) {
            val text = Store.textList(act, key).joinToString("\n\n---\n\n")
            act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
                putExtra(Intent.EXTRA_SUBJECT, title)
            }, title))
        })
        body.addView(txt("My saved", 16f, p.ink, bold = true)
            .apply { setPadding(dp(act, 2), dp(act, 14), 0, dp(act, 4)) })
        val saved = Store.textList(act, key)
        if (saved.isEmpty()) {
            val empty = card(20).apply { gravity = Gravity.CENTER }
            empty.addView(pastelIcon(act, Icon.BOOK, 2, 54).apply {
                (layoutParams as LinearLayout.LayoutParams).gravity =
                    Gravity.CENTER_HORIZONTAL
            })
            empty.addView(txt("Nothing saved yet", 15f, p.ink, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(act, 10), 0, 0)
            })
            body.addView(empty)
        }
        for (item in saved) {
            val c = card(18); c.isClickable = true
            c.setOnClickListener { copy(item) }
            c.setOnLongClickListener {
                val list = Store.textList(act, key); list.remove(item)
                Store.saveTextList(act, key, list); refresh(); true
            }
            val r = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            r.addView(txt(item, 14.5f, p.ink).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            r.addView(iconView(act, Icon.COPY, PURPLE, 20))
            c.addView(r)
            body.addView(c)
        }
        if (ready.isNotEmpty()) {
            body.addView(txt("Ready — tap to copy, long-press to save",
                16f, p.ink, bold = true)
                .apply { setPadding(dp(act, 2), dp(act, 14), 0, dp(act, 4)) })
            for ((cat, text) in ready) {
                val c = card(18); c.isClickable = true
                c.setOnClickListener { copy(text) }
                c.setOnLongClickListener {
                    val list = Store.textList(act, key)
                    if (text !in list) {
                        list.add(0, text); Store.saveTextList(act, key, list)
                    }
                    Toast.makeText(act, "Saved", Toast.LENGTH_SHORT).show()
                    refresh(); true
                }
                c.addView(sectionLabel(act, cat))
                c.addView(txt(text, 14.5f, p.ink).apply { setPadding(0, dp(act, 4), 0, 0) })
                body.addView(c)
            }
        }
    }
    private fun prompts(body: LinearLayout) =
        textLibrary(body, "Prompt Library", "prompts", READY_PROMPTS)
    private fun quick(body: LinearLayout) =
        textLibrary(body, "Quick messages", "quickMessages", READY_QUICK)

    private fun reminders(body: LinearLayout) {
        screenTitle(body, "Reminders",
            "Pick an account and time — a notification will remind you to check it.",
            "Library")
        for (acc in Store.accounts(act)) {
            val c = card(20)
            val top = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(avatarView(act, acc, 44))
            top.addView(txt(acc.name, 16f, p.ink, bold = true).apply {
                setPadding(dp(act, 12), 0, 0, 0); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            c.addView(top)
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for ((labelText, mins) in listOf("15 min" to 15, "1 hour" to 60, "4 hours" to 240)) {
                r.addView(txt(labelText, 13.5f, PURPLE, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = rounded(act, 999, p.lav)
                    setPadding(dp(act, 8), dp(act, 11), dp(act, 8), dp(act, 11))
                    minimumHeight = dp(act, 44)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { setMargins(dp(act, 4), dp(act, 12), dp(act, 4), 0) }
                    pressable(this)
                    setOnClickListener { haptic(this); scheduleReminder(acc.name, mins) }
                })
            }
            c.addView(r); body.addView(c)
        }
    }

    private fun scheduleReminder(name: String, mins: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            act.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED)
            act.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7102)
        val pi = PendingIntent.getBroadcast(act, name.hashCode(),
            Intent(act, ReminderReceiver::class.java).putExtra("name", name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        act.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + mins * 60_000L, pi)
        Toast.makeText(act, "Reminder set for $name in $mins minutes",
            Toast.LENGTH_SHORT).show()
    }

    private var focusLeft = 25 * 60
    private var focusRunning = false
    private val handler = Handler(Looper.getMainLooper())
    private fun focus(body: LinearLayout) {
        screenTitle(body, "Focus Timer", "", "Library")
        val c = card(22).apply { gravity = Gravity.CENTER }
        c.addView(pastelIcon(act, Icon.TIMER, 0, 58).apply {
            (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
        })
        val time = txt("%02d:%02d".format(focusLeft / 60, focusLeft % 60),
            54f, p.ink, bold = true)
            .apply { gravity = Gravity.CENTER; setPadding(0, dp(act, 16), 0, dp(act, 6)) }
        c.addView(time)
        c.addView(txt(if (focusRunning) "Focusing…" else "Ready when you are",
            13f, p.sub).apply { gravity = Gravity.CENTER })
        body.addView(c)
        body.addView(btn(if (focusRunning) "Pause" else "Start focus", true,
            if (focusRunning) Icon.PAUSE else Icon.PLAY) {
            focusRunning = !focusRunning
            if (focusRunning) tick(time)
            refresh()
        })
        body.addView(btn("25 min focus", false, Icon.TIMER) {
            focusLeft = 25 * 60; focusRunning = false; refresh() })
        body.addView(btn("5 min break", false, Icon.CLOCK) {
            focusLeft = 5 * 60; focusRunning = false; refresh() })
        body.addView(btn("Reset", false, Icon.REFRESH) {
            focusLeft = 25 * 60; focusRunning = false; refresh() })
    }

    private fun tick(time: TextView) {
        handler.postDelayed({
            if (!focusRunning) return@postDelayed
            if (focusLeft > 0) {
                focusLeft--
                time.text = "%02d:%02d".format(focusLeft / 60, focusLeft % 60)
                tick(time)
            } else {
                focusRunning = false
                Toast.makeText(act, "Time up — take a break", Toast.LENGTH_LONG).show()
                scheduleReminder("Focus Timer", 0)
                refresh()
            }
        }, 1000)
    }

    private fun themes(body: LinearLayout) {
        rowIndex = 0
        screenTitle(body, "Themes",
            "App colours. muse.ai pages keep their own look.", "Settings")
        for ((t, sub) in listOf(
            "Lavender" to "Warm white, indigo accent (default)",
            "White" to "Clean white surfaces",
            "Black" to "Dark surfaces, same layout",
            "Auto" to "Follows phone dark mode")) {
            val sel = Store.theme(act) == t ||
                (t == "Lavender" && Store.theme(act) !in listOf("White", "Black", "Auto", "Lavender"))
            val r = row(t, sub, Icon.PALETTE) { Store.setTheme(act, t); refresh() }
            if (sel) (r as LinearLayout).addView(
                iconView(act, Icon.CHECK, PURPLE, 20).apply {
                    (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(act, 8)
                }, 2)
            body.addView(r)
        }
    }

    /** Permission setup (v2.2.7): shown once on first open (skippable),
     *  re-openable in Settings. ONE implementation/entry point. Only
     *  permissions a real feature uses are requested. */
    private fun permissions(body: LinearLayout) {
        rowIndex = 0
        screenTitle(body, "Permissions & background",
            "Only what the app really needs. Skip anything — you can " +
                "change it later here in Settings.", "Settings")
        fun status(ok: Boolean) = if (ok) "✓ Allowed" else "Tap to allow"
        fun granted(perm: String) =
            act.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= 33)
            body.addView(row(
                "Notifications: ${status(granted(Manifest.permission.POST_NOTIFICATIONS))}",
                "Reminders, keep-alive status and update alerts", Icon.BELL) {
                act.requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7102)
                refresh() })
        body.addView(row(
            "Microphone: ${status(granted(Manifest.permission.RECORD_AUDIO))}",
            "Only for voice inside your Muse chats", Icon.MIC) {
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7101)
            refresh() })
        body.addView(row(
            "Camera: ${status(granted(Manifest.permission.CAMERA))}",
            "Only for photo upload inside your Muse chats", Icon.EYE) {
            act.requestPermissions(arrayOf(Manifest.permission.CAMERA), 7103)
            refresh() })
        body.addView(row("Files: no permission needed ✓",
            "Downloads save to Downloads/MultiSidebar; backup uses " +
                "the system file picker — no broad storage access",
            Icon.BOOK) { })
        body.addView(row(
            "Install updates: ${status(act.packageManager.canRequestPackageInstalls())}",
            "Lets the app install its own updates from GitHub", Icon.DOWNLOAD) {
            try {
                act.startActivity(Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.packageName)))
            } catch (e: Exception) { }
        })
        val unrestricted = batteryUnrestricted()
        body.addView(row(
            "Background activity: ${if (unrestricted) "✓ Unrestricted" else "⚠ Restricted"}",
            if (unrestricted)
                "Keep-alive can run; account sessions stay ready"
            else
                "WARNING: battery optimisation may stop keep-alive and " +
                    "pause account sessions in background. Tap to fix. " +
                    "On Xiaomi also enable Autostart for this app in " +
                    "phone Settings → Apps.",
            Icon.BOLT) { batterySettings() })
        body.addView(row("Phone / contacts: not needed ✓",
            "No feature uses your phone number, calls or contacts, so " +
                "the app never asks — better for privacy", Icon.SHIELD) { })
        body.addView(row("All app settings", "System settings page", Icon.GEAR) {
            act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + act.packageName)))
        })
        body.addView(btn("Done", true, Icon.CHECK) {
            Store.setFlag(act, "permSetupSeen", true); go("Home")
        })
        body.addView(btn("Skip for now", false) {
            Store.setFlag(act, "permSetupSeen", true); go("Home")
        })
    }

    private fun backup(body: LinearLayout) {
        screenTitle(body, "Backup", "", "Settings")
        // v2.2.7 encrypted full backup incl. logged-in accounts.
        val warn = card(20)
        warn.addView(txt("Full backup — with logins", 16f, p.ink, bold = true))
        warn.addView(txt(
            "Exports ALL accounts with their saved logins (cookies, " +
                "storage, cache), settings, prompts and Library into one " +
                "encrypted file. Import restores everything logged-in.\n\n" +
                "WARNING: this file is like your login keys. It is " +
                "encrypted with a password you set — keep the file private, " +
                "and if you forget the password it can NEVER be restored. " +
                "Account tabs close during export/import.",
            13f, p.sub).apply { setPadding(0, dp(act, 6), 0, dp(act, 6)) })
        body.addView(warn)
        body.addView(btn("Export full backup (encrypted)", true, Icon.DOWNLOAD) {
            backupPasswordSheet(act, "Set backup password",
                "This password encrypts the backup file. Without it the " +
                    "backup cannot be opened — not even by us. Keep it safe.",
                confirm = true, positive = "Export") { pw ->
                MainActivity.pendingBackupPassword = pw
                act.startActivityForResult(
                    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE,
                            "multi-sidebar-full-backup.msbackup")
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }, MainActivity.REQ_FULL_EXPORT)
            }
        })
        body.addView(btn("Import full backup (restore logins)", false, Icon.UPLOAD) {
            act.startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }, MainActivity.REQ_FULL_IMPORT)
        })
        body.addView(txt(
            "Settings-only backup (no logins): account names, categories, " +
                "settings, prompts and quick messages as JSON.",
            13f, p.sub).apply { setPadding(dp(act, 4), dp(act, 14), dp(act, 4), dp(act, 2)) })
        body.addView(btn("Export backup file", true, Icon.DOWNLOAD) {
            act.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "multi-sidebar-backup.json")
                addCategory(Intent.CATEGORY_OPENABLE)
            }, MainActivity.REQ_EXPORT)
        })
        body.addView(btn("Share backup", false, Icon.SHARE) {
            Thread {
                val text = Store.exportJson(act)
                act.runOnUiThread {
                    act.startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_TEXT, text)
                            putExtra(Intent.EXTRA_SUBJECT, "Multi Sidebar backup")
                        }, "Share backup"))
                }
            }.start()
        })
        body.addView(btn("Import backup file", false, Icon.UPLOAD) {
            act.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "application/json"; addCategory(Intent.CATEGORY_OPENABLE)
            }, MainActivity.REQ_IMPORT)
        })
    }

    private fun bottomNav(): View {
        // v2.2.7: wrapper fully TRANSPARENT — no background band/strip
        // behind the pill. The pill floats over the scrolling content
        // (FrameLayout overlay in root()); only the pill itself, its
        // clean shadow/border and margin above the gesture area show.
        val wrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 12), dp(act, 8), dp(act, 12), dp(act, 12))
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
        }
        val navFrame = FrameLayout(act).apply {
            background = rounded(act, 32, p.card, p.line)
            elevation = dp(act, 3).toFloat()
        }
        val indicator = View(act).apply {
            background = rounded(act, 24, Color.parseColor("#ECECFB"))
            layoutParams = FrameLayout.LayoutParams(dp(act, 60), dp(act, 52))
                .apply { leftMargin = dp(act, 6); topMargin = dp(act, 6) }
        }
        navIndicator = indicator
        navFrame.addView(indicator)
        val nav = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 6))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        navFrame.addView(nav)
        navFrame.post {
            try {
                navItemW = (navFrame.width - dp(act, 12)) / 4f
                indicator.layoutParams = FrameLayout.LayoutParams(
                    navItemW.toInt(), dp(act, 52)
                ).apply { leftMargin = dp(act, 6); topMargin = dp(act, 6) }
                val selIdx = when (screen) {
                    "Accounts" -> 1; "Library", "Prompts", "Quick", "Reminders",
                    "Focus", "Dashboard", "Health", "Help", "Sync" -> 2
                    "Settings", "Themes", "Permissions", "Backup", "Safety",
                    "Sounds", "Automation" -> 3; else -> 0
                }
                indicator.translationX = selIdx * navItemW
            } catch (e: Exception) { }
        }
        // v2.2.6 order: Home, Accounts, Library, Settings.
        val items = listOf(
            Triple("Home", Icon.HOME, screen == "Home" || screen == "DemoTour"),
            Triple("Spaces", Icon.SPACES, screen == "Accounts" || screen == "Category"),
            Triple("Library", Icon.BOOK,
                screen in listOf("Library", "Prompts", "Quick", "Reminders",
                    "Focus", "Dashboard", "Health", "Help", "Sync")),
            Triple("Settings", Icon.GEAR,
                screen in listOf("Settings", "Themes", "Permissions", "Backup",
                    "Safety", "Sounds", "Automation")))
        for ((s, icon, sel) in items) {
            val item = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = null // moving indicator pill sits behind items
                setPadding(dp(act, 4), dp(act, 7), dp(act, 4), dp(act, 7))
                minimumHeight = dp(act, 52)
                layoutParams = LinearLayout.LayoutParams(
                    0, dp(act, 52), 1f)
                pressable(this)
                contentDescription = s
                setOnClickListener {
                    haptic(this)
                    val target = if (s == "Spaces") "Accounts" else s
                    if (screen == target) {
                        // Re-tap current tab: smooth scroll to top (v2.2.6).
                        // Switching sections keeps saved scroll; only a
                        // same-tab re-tap goes to top.
                        scrollByScreen[target] = 0
                        scroll?.smoothScrollTo(0, 0)
                    } else go(target)
                }
            }
            item.addView(iconView(act, icon, if (sel) PURPLE else p.sub, 22).apply {
                (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
            })
            item.addView(txt(s, 11.5f, if (sel) PURPLE else p.sub, bold = sel).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(act, 3), 0, 0)
            })
            nav.addView(item)
        }
        wrap.addView(navFrame)
        return wrap
    }

    companion object {
        val HELP = "How do accounts work?\nEach tab is a separate browser space. " +
            "Sign in once per tab on the official website page; the login stays " +
            "saved in that tab after closing the app.\n\n" +
            "Which websites?\nAny website: a category holds its name + URL once, and + inside it creates a tab for that URL only — no URL typed again. Other links ask before " +
            "opening in your normal browser.\n\n" +
            "Google/Facebook sign-in button not working?\nUse email/phone + code — " +
            "it is the reliable way inside apps.\n\n" +
            "Will I get new-message notifications?\nWebsites generally have no " +
            "official push, so this app cannot honestly detect new messages. " +
            "Background watch only keeps spaces ready and shows status. Use " +
            "Reminders to check accounts.\n\n" +
            "How many accounts?\nUp to 12 isolated spaces."
        val SYNC = "Chats, images and files live on each website's server and sync inside " +
            "each account when you open it. This app stores only each account's " +
            "separate browser session on this phone, so accounts never mix. " +
            "Backup export never includes logins."
        val SAFETY = "• Sign in only on the account's own website — check the lock " +
            "pill at the top of an account before typing a code.\n" +
            "• Never share sign-in codes with anyone.\n" +
            "• Turn on App lock so only you can open accounts.\n" +
            "• Removing an account deletes only that tab's login on this phone.\n" +
            "• This app never sees your password."
        val READY_PROMPTS = listOf(
            "Video" to "Write a 30-second video script with a strong hook in the first 3 seconds about: ",
            "Writing" to "Rewrite this clearly and professionally, keeping my meaning: ",
            "Marketing" to "Write 5 short ad captions for this product, each with a call to action: ",
            "Coding" to "Explain this code step by step and suggest a cleaner version: ",
            "Learning" to "Teach me this topic like I am a beginner, with one real-life example: ",
            "Business" to "Make a simple 7-day action plan for this business goal: ",
            "Image" to "Write a detailed image prompt: subject, style, lighting, background, mood — for: ")
        val READY_QUICK = listOf(
            "General" to "Please continue.",
            "General" to "Make it shorter and simpler.",
            "General" to "Give me step-by-step instructions.",
            "General" to "Translate this into Nepali (Roman).",
            "General" to "Check this and fix any mistakes:")
    }
}
