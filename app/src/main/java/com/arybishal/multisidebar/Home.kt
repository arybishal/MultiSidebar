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
    private var libChip = "All"
    private var libListBox: LinearLayout? = null
    private var libChipRow: LinearLayout? = null
    private var chipRow: LinearLayout? = null
    private val backGuard = BackGuard()
    private val animatedScreens = mutableSetOf<String>()

    fun root(): View {
        // v2.2.7: FrameLayout so the navbar floats OVER the scrolling
        // content — no wrapper background band/strip behind the pill
        // (user screenshot: "nav bar paxadi ko teo bg hatauna paryo").
        // Page lavender extends seamlessly to the bottom edge and
        // content scrolls behind the pill.
        val root = FrameLayout(act).apply { setBackgroundColor(p.bg) }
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
                    if ((screen == "Home" || screen == "Accounts") &&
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
            setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 118))
        }
        sc.clipToPadding = false
        when (screen) {
            "Home" -> home(body); "Accounts" -> accounts(body)
            "Category" -> categoryScreen(body)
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
        if (animatedScreens.add(screen)) slideIn(body, act)
        return root
    }

    private fun saveScroll() { scroll?.let { scrollByScreen[screen] = it.scrollY } }
    private fun refresh() { saveScroll(); (act as? MainActivity)?.refresh() }
    private fun go(s: String) { saveScroll(); screen = s; (act as? MainActivity)?.refresh() }
    fun openScreen(s: String) { screen = s; (act as? MainActivity)?.refresh() }

    /** One back never exits: sub-screen -> parent/Home, Home -> double-back. */
    fun handleBack(): Boolean {
        val parent = when (screen) {
            "Home" -> null
            "Accounts", "Settings", "Library", "Category" -> "Home"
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

    private fun card(radius: Int = 20): LinearLayout = LinearLayout(act).apply {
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
            background = cardBg(act, 18)
            elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 14), dp(act, 12), dp(act, 10), dp(act, 12))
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
            .apply { setPadding(0, dp(act, 2), 0, 0) })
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
            background = rounded(act, 18, p.card, p.line)
            elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12))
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
            .apply { setPadding(0, dp(act, 2), 0, 0) })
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

    private fun header(body: LinearLayout) {
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 2), dp(act, 4), dp(act, 2), dp(act, 12))
        }
        head.addView(FrameLayout(act).apply {
            background = rounded(act, 14, p.card, p.line)
            layoutParams = LinearLayout.LayoutParams(dp(act, 46), dp(act, 46))
            addView(mascotView(act, 38).apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(act, 38), dp(act, 38), Gravity.CENTER)
            })
        })
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, 0, 0)
        }
        t.addView(txt("Multi Sidebar", 20f, p.ink, bold = true))
        t.addView(txt("Every account. Its own space.", 12.5f, p.sub))
        head.addView(t)
        head.addView(badge(act, "v3.0 UNIVERSAL", "gradient"))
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
    private val TEAL = Color.parseColor("#0E7C86")
    private val INK2C = Color.parseColor("#202A2E")
    private val MUTEDC = Color.parseColor("#69787D")
    private val BORDERC = Color.parseColor("#E9EFF1")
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
            background = rounded(act, 14, Color.parseColor("#E2F2F3"))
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
            background = rounded(act, 18, Color.WHITE, BORDERC)
            elevation = dp(act, 1).toFloat()
            minimumHeight = dp(act, 76)
            setPadding(dp(act, 14), dp(act, 12), dp(act, 12), dp(act, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 5), 0, dp(act, 5)) }
            if (click != null) {
                pressable(this)
                setOnClickListener { haptic(this); click() }
            }
        }

    private fun home(body: LinearLayout) {
        rowIndex = 0
        body.addView(txt("MultiSidebar", 21f, INK2C, bold = true)
            .apply { setPadding(dp(act, 2), dp(act, 6), 0, 0) })
        body.addView(txt("Every account. Its own space.", 13f, MUTEDC)
            .apply { setPadding(dp(act, 2), dp(act, 3), 0, dp(act, 12)) })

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
            hint = "Search categories or spaces..."; setText(uniQuery)
            setTextColor(INK2C); setHintTextColor(MUTEDC); textSize = 14f
            background = null; maxLines = 1
            setPadding(dp(act, 44), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != uniQuery) { uniQuery = q; renderUniResults() }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        body.addView(searchBox)

        val results = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        uniResults = results
        body.addView(results)
        renderUniResults()
    }

    private fun renderUniResults() {
        val box = uniResults ?: return
        box.removeAllViews()
        val cats = Store.categories(act)
        val accounts = Store.accounts(act)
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

        // Recently used spaces.
        val recent = accounts.filter { it.lastActive > 0 }
            .sortedByDescending { it.lastActive }.take(3)
        if (recent.isNotEmpty()) {
            box.addView(txt("Recently used", 14f, INK2C, bold = true)
                .apply { setPadding(dp(act, 2), dp(act, 16), 0, dp(act, 8)) })
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (acc in recent) {
                val cat = Store.categoryFor(act, acc)
                val tile = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    background = rounded(act, 18, Color.WHITE, BORDERC)
                    setPadding(dp(act, 8), dp(act, 14), dp(act, 8), dp(act, 12))
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { setMargins(dp(act, 4), 0, dp(act, 4), 0) }
                    pressable(this)
                    setOnClickListener { haptic(this); openProfile(act, acc.slot) }
                }
                tile.addView(initialTile(cat.name, cat.color, 46))
                tile.addView(txt(cat.name, 12.5f, INK2C, medium = true).apply {
                    gravity = Gravity.CENTER; maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(act, 8), 0, 0)
                })
                tile.addView(txt(acc.name, 11.5f, MUTEDC).apply {
                    gravity = Gravity.CENTER; maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                row.addView(tile)
            }
            box.addView(row)
        }

        box.addView(txt("Categories", 14f, INK2C, bold = true)
            .apply { setPadding(dp(act, 2), dp(act, 18), 0, dp(act, 6)) })
        for (cat in cats) box.addView(categoryCard(cat))
        box.addView(tealButton("+  ADD CATEGORY") { categoryDialog(null) })
        box.addView(infoBanner(
            "${accounts.size} of ${Store.MAX_ACCOUNTS} spaces used. Each space is " +
                "an isolated browser profile, so spaces are capped at " +
                "${Store.MAX_ACCOUNTS} on this device. Categories are unlimited. " +
                "Profile isolation only - your IP address and device are not hidden."))
    }

    private fun categoryCard(cat: Category): View {
        val n = Store.spacesIn(act, cat.id).size
        val c = uniCard { currentCatId = cat.id; go("Category") }
        c.addView(initialTile(cat.name, cat.color, 46))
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
        val c = uniCard { openProfile(act, acc.slot) }
        c.setOnLongClickListener { accountMenu(act, acc, -1) { refresh() }; true }
        c.addView(initialTile(acc.name, cat.color, 44, 999))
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
        t.addView(txt(
            if (acc.lastActive == 0L) "Never opened"
            else "Opened ${lastActive(acc)}", 12.5f, MUTEDC)
            .apply { setPadding(0, dp(act, 3), 0, 0); maxLines = 1 })
        c.addView(t)
        c.addView(statusDot(act, connected(acc)))
        c.addView(iconButton(act, Icon.DOTS, "Options for ${acc.name}",
            MUTEDC, null, 38) { accountMenu(act, acc, -1) { refresh() } })
        return c
    }

    // ---------- Category screen ----------
    private fun categoryScreen(body: LinearLayout) {
        rowIndex = 0
        val cat = Store.category(act, currentCatId)
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(act, 4), 0, dp(act, 12))
        }
        head.addView(iconButton(act, Icon.BACK, "Back", INK2C, Color.WHITE) { go("Home") })
        head.addView(initialTile(cat.name, cat.color, 44).apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(act, 6)
        })
        val ht = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 12), 0, 0, 0)
        }
        ht.addView(txt(cat.name, 19f, INK2C, bold = true).apply { maxLines = 1 })
        ht.addView(txt(UrlPolicy.hostOf(cat.url) ?: cat.url, 12.5f, MUTEDC))
        head.addView(ht)
        head.addView(iconButton(act, Icon.DOTS, "Category options", MUTEDC, null, 40) {
            val spaces = Store.spacesIn(act, cat.id).size
            showSheet(act, cat.name,
                "${cat.url}\nNavigation: ${cat.policy} · $spaces spaces",
                listOf(
                    SheetItem("Edit category", "Name, URL and navigation policy",
                        Icon.EDIT) { categoryDialog(cat) },
                    SheetItem("Delete category",
                        if (spaces > 0) "Remove its $spaces spaces first - " +
                            "sessions are never deleted from here"
                        else "This category has no spaces",
                        Icon.TRASH, danger = true) {
                        if (Store.deleteCategory(act, cat.id)) {
                            Toast.makeText(act, "${cat.name} deleted",
                                Toast.LENGTH_SHORT).show()
                            go("Home")
                        } else Toast.makeText(act,
                            "Cannot delete: ${cat.name} still has spaces. " +
                                "Remove them first.", Toast.LENGTH_LONG).show()
                    }))
        })
        body.addView(head)

        val banner = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(act, 16, Color.parseColor("#E2F2F3"))
            setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(act, 10)) }
        }
        banner.addView(txt("Navigation: ${cat.policy}", 13.5f, TEAL, bold = true))
        banner.addView(txt(when (cat.policy) {
            "Strict" -> "Only ${UrlPolicy.hostOf(cat.url)} opens inside; other links ask first."
            "Ask" -> "Links outside ${UrlPolicy.hostOf(cat.url)} ask before opening."
            "Open" -> "Normal browsing, still isolated in each space."
            else -> "Login redirects allowed, other links ask first."
        }, 12.5f, MUTEDC).apply { setPadding(0, dp(act, 3), 0, 0) })
        body.addView(banner)

        val spaces = Store.spacesIn(act, cat.id)
        if (spaces.isEmpty()) {
            body.addView(txt("No spaces yet. Add one and sign in on the " +
                "official ${UrlPolicy.hostOf(cat.url)} page - the login stays " +
                "inside that space only.", 13f, MUTEDC)
                .apply { setPadding(dp(act, 2), dp(act, 8), dp(act, 2), dp(act, 4)) })
        }
        for (acc in spaces) body.addView(spaceCard(acc))
        body.addView(tealButton("+  ADD SPACE") { addSpaceDialog(cat) })
        body.addView(infoBanner(
            "${Store.accounts(act).size} of ${Store.MAX_ACCOUNTS} spaces used " +
                "across all categories (isolated-profile limit)."))
    }

    private fun addSpaceDialog(cat: Category) {
        if (Store.accounts(act).size >= Store.MAX_ACCOUNTS) {
            Toast.makeText(act, "All ${Store.MAX_ACCOUNTS} isolated spaces are " +
                "in use. Remove a space to add another.", Toast.LENGTH_LONG).show()
            return
        }
        val dialog = Dialog(act)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = sheetRoot("Add space to ${cat.name}",
            "A separate isolated browser for ${UrlPolicy.hostOf(cat.url)}. " +
                "Sign in on the official page after opening it.")
        val input = dialogInput("e.g. Work account", "")
        root.addView(input)
        root.addView(dialogActions(dialog, "ADD SPACE") {
            val acc = Store.add(act, input.text.toString().trim(), cat.id)
            if (acc != null) {
                Toast.makeText(act, "${acc.name} added - tap it to sign in",
                    Toast.LENGTH_SHORT).show()
                refresh()
            }
            true
        })
        showDialog(dialog, root)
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
            background = rounded(act, 14, Color.parseColor("#EEF3F4"))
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

    private fun categoryDialog(existing: Category?) {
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
                            if (sel) INK2C else Color.parseColor("#EEF3F4"))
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
                    go("Category")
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
        head.addView(txt("Your Accounts (${accounts.size}/${Store.MAX_ACCOUNTS})",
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
                haptic(this); addAccountDialog(act) { refresh() }
            }
            addView(iconView(act, Icon.PLUS, Color.WHITE, 16))
            addView(txt("  Add Account", 13f, Color.WHITE, bold = true))
        })
        body.addView(head)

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
            hint = "Search accounts..."; setText(query)
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = null; maxLines = 1
            setPadding(dp(act, 44), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != query) { query = q; renderAccountList() }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        body.addView(searchBox)

        val chips = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(act, 999, p.lav)
            setPadding(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 10) }
        }
        chipRow = chips
        body.addView(chips)
        renderChips()

        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        accountListBox = list
        body.addView(list)
        renderAccountList()
    }

    private fun renderChips() {
        val chips = chipRow ?: return
        chips.removeAllViews()
        for (c in listOf("All", "Work", "Personal", "Labour")) {
            val sel = chip == c
            chips.addView(txt(c, 13f, if (sel) Color.WHITE else p.sub, bold = sel).apply {
                gravity = Gravity.CENTER; maxLines = 1
                background = if (sel) gradient(act, 999) else null
                setPadding(dp(act, 6), dp(act, 9), dp(act, 6), dp(act, 9))
                minimumHeight = dp(act, 40)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                pressable(this)
                setOnClickListener {
                    if (chip != c) { chip = c; haptic(this); renderChips(); renderAccountList() }
                }
            })
        }
    }

    private fun renderAccountList() {
        val list = accountListBox ?: return
        list.removeAllViews()
        val shown = Store.accounts(act).filter {
            (chip == "All" || it.category == chip) &&
                (query.isBlank() || it.name.contains(query, true))
        }
        if (shown.isEmpty()) {
            val empty = card(20).apply { gravity = Gravity.CENTER }
            empty.addView(pastelIcon(act, Icon.SEARCH, 0, 54).apply {
                (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
            })
            empty.addView(txt("No accounts match", 15f, p.ink, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(act, 10), 0, 0)
            })
            empty.addView(txt("Try another search or category.", 13f, p.sub).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(act, 4), 0, 0)
            })
            list.addView(empty)
        }
        for (acc in shown) list.addView(accountCard(acc))
        list.addView(txt("Tap an account to open its chat.", 12.5f, p.sub)
            .apply { setPadding(dp(act, 4), dp(act, 10), 0, dp(act, 2)) })
    }

    private fun accountCard(acc: Account): View {
        val current = acc.slot == Store.lastSlot(act)
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = if (current) rounded(act, 20, p.card, PURPLE)
                         else cardBg(act, 20)
            elevation = dp(act, 2).toFloat()
            setPadding(dp(act, 16), dp(act, 14), dp(act, 12), dp(act, 14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 6)) }
            pressable(this)
            setOnClickListener { haptic(this); openProfile(act, acc.slot) }
            setOnLongClickListener { accountMenu(act, acc, -1) { refresh() }; true }
        }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(avatarView(act, acc, 50))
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
        nameRow.addView(badge(act, if (current) "Current" else "Inactive",
            if (current) "current" else "inactive").apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(act, 8)
        })
        t.addView(nameRow)
        t.addView(txt("${acc.category} · Muse account", 12.5f, p.sub).apply {
            setPadding(0, dp(act, 3), 0, 0); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val status = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(act, 4), 0, 0)
        }
        status.addView(statusDot(act, connected(acc)))
        status.addView(txt(
            // v2.2.7: short labels — pencil+mic+menu squeeze the text
            // column, long lines ellipsized ugly ("Connected · Sessio…").
            if (connected(acc)) "  Connected"
            else "  Not signed in",
            12.5f, if (connected(acc)) GREEN else p.sub, bold = connected(acc)).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        t.addView(status)
        t.addView(txt(
            if (acc.lastActive == 0L) "Not opened yet"
            else "Active ${lastActive(acc)}", 12f, p.sub).apply {
            setPadding(0, dp(act, 3), 0, 0); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        top.addView(t)
        top.addView(iconButton(act, Icon.EDIT, "Rename ${acc.name}", PURPLE, p.lav, 38) {
            renameAccountDialog(act, acc) { refresh() }
        })
        top.addView(iconButton(act, Icon.MIC, "Voice in ${acc.name}",
            PASTEL_INKS[1], PASTELS[1], 38) { voice(acc) })
        top.addView(iconButton(act, Icon.DOTS, "Options for ${acc.name}",
            p.sub, null, 38) { accountMenu(act, acc, -1) { refresh() } })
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
            openProfile(act, target.slot)
        }
    }

    private fun accounts(body: LinearLayout) {
        rowIndex = 0
        header(body)
        screenTitle(body, "Spaces",
            "Each space is a separate isolated browser with its own saved " +
                "login, inside its category website.")
        accountSection(body)
    }

    // ---------- Settings ----------
    private fun settings(body: LinearLayout) {
        rowIndex = 0
        header(body)
        screenTitle(body, "Settings")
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
            "Lavender / White / Black / Auto app colours", Icon.PALETTE) { go("Themes") })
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

    // ---------- Library (v2.2.6: More renamed, 120 prompts + Tools) ----------
    private fun catIcon(cat: String): Icon = when (cat) {
        "Job" -> Icon.PEOPLE; "Letters" -> Icon.CHAT; "Blog" -> Icon.BOOK
        "Photo" -> Icon.EYE; "Reel" -> Icon.PLAY; "Business" -> Icon.GRID
        "Daily" -> Icon.HEART; "Tech" -> Icon.BOLT; else -> Icon.STAR
    }

    private fun library(body: LinearLayout) {
        rowIndex = 0
        header(body)
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val ht = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        ht.addView(txt("Library", 22f, p.ink, bold = true))
        ht.addView(txt("120 ready prompts — fill, copy, paste in Muse.",
            13f, p.sub).apply { setPadding(0, dp(act, 3), 0, dp(act, 8)) })
        head.addView(ht)
        head.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = gradient(act, 999)
            setPadding(dp(act, 12), dp(act, 9), dp(act, 14), dp(act, 9))
            minimumHeight = dp(act, 42)
            pressable(this)
            setOnClickListener { haptic(this); ownPromptSheet(null) }
            addView(iconView(act, Icon.PLUS, Color.WHITE, 16))
            addView(txt("  My prompt", 13f, Color.WHITE, bold = true))
        })
        body.addView(head)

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
            hint = "Prompt khoja… (letter, reel, photo)"; setText(libQuery)
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = null; maxLines = 1
            setPadding(dp(act, 44), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != libQuery) { libQuery = q; renderLibrary() }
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
        val chips = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        libChipRow = chips
        chipScroll.addView(chips)
        body.addView(chipScroll)
        renderLibChips()

        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        libListBox = list
        body.addView(list)
        renderLibrary()
    }

    private fun renderLibChips() {
        val chips = libChipRow ?: return
        chips.removeAllViews()
        for (c in listOf("All") + LibraryData.CATEGORIES + listOf("Favourites", "Mine")) {
            val sel = libChip == c
            chips.addView(txt(c, 13f, if (sel) Color.WHITE else p.sub, bold = sel).apply {
                gravity = Gravity.CENTER; maxLines = 1
                background = if (sel) gradient(act, 999) else rounded(act, 999, p.lav)
                setPadding(dp(act, 16), dp(act, 9), dp(act, 16), dp(act, 9))
                minimumHeight = dp(act, 40)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(act, 8) }
                pressable(this)
                setOnClickListener {
                    if (libChip != c) {
                        libChip = c; haptic(this); renderLibChips(); renderLibrary()
                    }
                }
            })
        }
    }

    private fun libSection(list: LinearLayout, title: String) {
        list.addView(txt(title, 16f, p.ink, bold = true)
            .apply { setPadding(dp(act, 2), dp(act, 16), 0, dp(act, 4)) })
    }

    private fun promptRow(prompt: LibPrompt, startHere: Boolean = false): View {
        val favs = Store.textList(act, "libFavs")
        val isFav = prompt.id in favs
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = cardBg(act, 16)
            elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 10), dp(act, 8), dp(act, 4), dp(act, 8))
            minimumHeight = dp(act, 48)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 3), 0, dp(act, 3)) }
            pressable(this)
            setOnClickListener { haptic(this); promptSheet(prompt) }
        }
        r.addView(pastelIcon(act, catIcon(prompt.category),
            LibraryData.CATEGORIES.indexOf(prompt.category).coerceAtLeast(0), 38))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 10), 0, dp(act, 4), 0)
        }
        t.addView(txt(prompt.title, 14.5f, p.ink, medium = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        t.addView(txt(prompt.use + if (startHere) " · Start here" else "",
            12f, if (startHere) PURPLE else p.sub).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(act, 2), 0, 0)
        })
        r.addView(t)
        r.addView(iconButton(act, Icon.STAR,
            if (isFav) "Remove favourite" else "Add favourite",
            if (isFav) PURPLE else Color.parseColor("#B9B6CC"), null, 42) {
            val list = Store.textList(act, "libFavs")
            if (prompt.id in list) list.remove(prompt.id) else list.add(0, prompt.id)
            Store.saveTextList(act, "libFavs", list)
            renderLibrary()
        })
        return r
    }

    private fun ownRow(title: String, template: String, own: Store.OwnPrompt?): View {
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = cardBg(act, 16)
            elevation = dp(act, 1).toFloat()
            setPadding(dp(act, 10), dp(act, 8), dp(act, 4), dp(act, 8))
            minimumHeight = dp(act, 48)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 3), 0, dp(act, 3)) }
            pressable(this)
            setOnClickListener {
                haptic(this)
                promptSheet(LibPrompt(own?.id ?: "saved", title, "Mine",
                    "My saved prompt", template), own)
            }
        }
        r.addView(pastelIcon(act, Icon.EDIT, 2, 38))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 10), 0, dp(act, 4), 0)
        }
        t.addView(txt(title, 14.5f, p.ink, medium = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        t.addView(txt(template.replace("\n", " "), 12f, p.sub).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(act, 2), 0, 0)
        })
        r.addView(t)
        if (own != null) r.addView(iconButton(act, Icon.EDIT, "Edit prompt",
            PURPLE, null, 42) { ownPromptSheet(own) })
        return r
    }

    private fun renderLibrary() {
        val list = libListBox ?: return
        list.removeAllViews()
        val q = libQuery.trim()
        val favs = Store.textList(act, "libFavs")
        val recent = Store.textList(act, "libRecent")
        fun matches(prompt: LibPrompt) = q.isBlank() ||
            prompt.title.contains(q, true) || prompt.use.contains(q, true) ||
            prompt.category.contains(q, true) || prompt.template.contains(q, true)

        if (libChip == "Mine") {
            libSection(list, "My prompts")
            addMineRows(list, q)
            return
        }
        if (libChip == "Favourites") {
            val shown = LibraryData.PROMPTS.filter { it.id in favs && matches(it) }
            libSection(list, "Favourites (${shown.size})")
            if (shown.isEmpty()) list.addView(txt(
                "Star any prompt and it will live here.", 13f, p.sub)
                .apply { setPadding(dp(act, 4), dp(act, 6), 0, 0) })
            for (prompt in shown) list.addView(promptRow(prompt))
            return
        }
        if (libChip != "All" || q.isNotBlank()) {
            val shown = LibraryData.PROMPTS.filter {
                (libChip == "All" || it.category == libChip) && matches(it)
            }
            libSection(list, "${if (libChip == "All") "Results" else libChip} (${shown.size})")
            if (shown.isEmpty()) list.addView(txt(
                "No prompt matches — try another word.", 13f, p.sub)
                .apply { setPadding(dp(act, 4), dp(act, 6), 0, 0) })
            val firstIds = LibraryData.CATEGORIES.map { cat ->
                LibraryData.PROMPTS.first { it.category == cat }.id
            }.toSet()
            for (prompt in shown) list.addView(promptRow(prompt, prompt.id in firstIds))
            return
        }
        // All, no search: favourites, recent, mine, grouped 120, tools.
        val favPrompts = favs.mapNotNull { id ->
            LibraryData.PROMPTS.firstOrNull { it.id == id } }
        if (favPrompts.isNotEmpty()) {
            libSection(list, "Favourites")
            for (prompt in favPrompts) list.addView(promptRow(prompt))
        }
        val recentPrompts = recent.mapNotNull { id ->
            LibraryData.PROMPTS.firstOrNull { it.id == id } }.take(5)
        if (recentPrompts.isNotEmpty()) {
            libSection(list, "Recently used")
            for (prompt in recentPrompts) list.addView(promptRow(prompt))
        }
        libSection(list, "My prompts")
        addMineRows(list, "")
        for (cat in LibraryData.CATEGORIES) {
            libSection(list, "$cat prompts")
            val items = LibraryData.PROMPTS.filter { it.category == cat }
            for ((i, prompt) in items.withIndex())
                list.addView(promptRow(prompt, i == 0))
        }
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
        list.addView(row("Themes", "Lavender / White / Black / Auto",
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

    private fun addMineRows(list: LinearLayout, q: String) {
        var any = false
        for (own in Store.ownPrompts(act)) {
            if (q.isNotBlank() && !own.title.contains(q, true) &&
                !own.template.contains(q, true)) continue
            any = true; list.addView(ownRow(own.title, own.template, own))
        }
        // Saved prompts / quick messages from before merge in here.
        for (saved in Store.textList(act, "prompts")) {
            if (q.isNotBlank() && !saved.contains(q, true)) continue
            any = true
            list.addView(ownRow(saved.take(42), saved, null))
        }
        for (saved in Store.textList(act, "quickMessages")) {
            if (q.isNotBlank() && !saved.contains(q, true)) continue
            any = true
            list.addView(ownRow(saved.take(42), saved, null))
        }
        if (!any) list.addView(txt(
            "Nothing saved yet — tap My prompt to add your own.", 13f, p.sub)
            .apply { setPadding(dp(act, 4), dp(act, 6), 0, 0) })
    }

    private fun markRecent(id: String) {
        if (!id.startsWith("p")) return
        val list = Store.textList(act, "libRecent")
        list.remove(id); list.add(0, id)
        Store.saveTextList(act, "libRecent", list.take(12))
    }

    /** Fill-in sheet: [fields] become inputs, live preview, copy, then
     *  paste manually in Muse — never auto-typed (ban-safe). */
    private fun promptSheet(prompt: LibPrompt, own: Store.OwnPrompt? = null) {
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
        root.addView(txt(prompt.title, 17f, p.ink, bold = true))
        root.addView(txt("${prompt.category} · ${prompt.use}", 12.5f, p.sub)
            .apply { setPadding(0, dp(act, 3), 0, dp(act, 10)) })
        val fields = Regex("\\[([^\\]]+)\\]").findAll(prompt.template)
            .map { it.groupValues[1] }.distinct().toList()
        val inputs = mutableMapOf<String, EditText>()
        val preview = txt(prompt.template, 13.5f, p.ink)
        fun filled(): String {
            var out = prompt.template
            for ((name, input) in inputs) {
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) out = out.replace("[$name]", v)
            }
            return out
        }
        val bodyBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        for (field in fields) {
            bodyBox.addView(sectionLabel(act, field.replaceFirstChar { it.uppercase() }))
            val input = EditText(act).apply {
                hint = field; setTextColor(p.ink); setHintTextColor(p.sub)
                textSize = 14.5f
                background = rounded(act, 14, p.bg, p.line)
                setPadding(dp(act, 14), dp(act, 11), dp(act, 14), dp(act, 11))
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(act, 6), 0, dp(act, 12)) }
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) { preview.text = filled() }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                })
            }
            inputs[field] = input
            bodyBox.addView(input)
        }
        bodyBox.addView(sectionLabel(act, "Preview — this is what copies"))
        bodyBox.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(act, 16, p.lav)
            setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 6) }
            addView(preview)
        })
        if (own != null) bodyBox.addView(btn("Edit / delete this prompt",
            false, Icon.EDIT) { dialog.dismiss(); ownPromptSheet(own) })
        root.addView(MaxHeightScrollView(act, 0.55f).apply {
            addView(bodyBox); isVerticalScrollBarEnabled = true
        })
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 14) }
        }
        bar.addView(actionButton(act, "Open account", false, Icon.GLOBE) {
            copy(filled()); markRecent(prompt.id); dialog.dismiss()
            val target = Store.accounts(act)
                .firstOrNull { it.slot == Store.lastSlot(act) }
                ?: Store.accounts(act).firstOrNull()
            if (target != null) {
                Toast.makeText(act, "Copied — paste it in ${target.name}",
                    Toast.LENGTH_LONG).show()
                openProfile(act, target.slot)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(act, 10) }
        })
        bar.addView(actionButton(act, "Copy prompt", true, Icon.COPY) {
            copy(filled()); markRecent(prompt.id); dialog.dismiss(); renderLibrary()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
        })
        root.addView(bar)
        root.addView(actionButton(act, "Close") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 8) }
        })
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

    private fun ownPromptSheet(existing: Store.OwnPrompt?) {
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
        root.addView(txt(if (existing == null) "Add my prompt" else "Edit my prompt",
            17f, p.ink, bold = true))
        root.addView(txt("Use [fields] like [name] — they become fill-in boxes.",
            12.5f, p.sub).apply { setPadding(0, dp(act, 3), 0, dp(act, 12)) })
        root.addView(sectionLabel(act, "Title"))
        val titleInput = EditText(act).apply {
            hint = "e.g. My cover letter"; setText(existing?.title ?: "")
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = rounded(act, 14, p.bg, p.line)
            setPadding(dp(act, 14), dp(act, 11), dp(act, 14), dp(act, 11))
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 12)) }
        }
        root.addView(titleInput)
        root.addView(sectionLabel(act, "Prompt"))
        val templateInput = EditText(act).apply {
            hint = "Write a letter for [name] about [topic]…"
            setText(existing?.template ?: "")
            setTextColor(p.ink); setHintTextColor(p.sub); textSize = 14.5f
            background = rounded(act, 14, p.bg, p.line)
            setPadding(dp(act, 14), dp(act, 11), dp(act, 14), dp(act, 11))
            minLines = 4; gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 4)) }
        }
        root.addView(templateInput)
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 12) }
        }
        bar.addView(actionButton(act, "Cancel") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(act, 10) }
        })
        bar.addView(actionButton(act, "Save prompt", true, Icon.CHECK) {
            val title = titleInput.text.toString().trim()
            val template = templateInput.text.toString().trim()
            if (title.isEmpty() || template.isEmpty()) {
                Toast.makeText(act, "Title and prompt both needed",
                    Toast.LENGTH_SHORT).show()
            } else {
                val list = Store.ownPrompts(act)
                if (existing == null) list.add(0, Store.OwnPrompt(
                    "own" + System.currentTimeMillis(), title, template))
                else {
                    val i = list.indexOfFirst { it.id == existing.id }
                    if (i >= 0) list[i] = existing.copy(title = title, template = template)
                }
                Store.saveOwnPrompts(act, list)
                dialog.dismiss(); renderLibrary()
                Toast.makeText(act, "Saved in Library", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f)
        })
        root.addView(bar)
        if (existing != null) root.addView(actionButton(act, "Delete prompt",
            false, Icon.TRASH) {
            val list = Store.ownPrompts(act)
            list.removeAll { it.id == existing.id }
            Store.saveOwnPrompts(act, list)
            dialog.dismiss(); renderLibrary()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 8) }
        })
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
                (if (connected(acc)) "Connected · Session saved" else "Not signed in yet") +
                "\nLast active: ${lastActive(acc)}\nOpened ${acc.opens} times",
                13f, p.sub).apply { setPadding(0, dp(act, 10), 0, 0) })
            c.addView(btn("Open ${acc.name}", true, Icon.GLOBE) { openProfile(act, acc.slot) })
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
            "Lavender" to "Option 6 design — lavender, white cards, gradient (default)",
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
            "Backup import/export and downloads use the system file " +
                "picker — the app never gets broad storage access",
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
            act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_TEXT, Store.exportJson(act))
                putExtra(Intent.EXTRA_SUBJECT, "Multi Sidebar backup")
            }, "Share backup"))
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
            setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 14))
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
        }
        val nav = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(act, 24, p.card, p.line)
            elevation = dp(act, 3).toFloat()
            setPadding(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 6))
        }
        // v2.2.6 order: Home, Accounts, Library, Settings.
        val items = listOf(
            Triple("Home", Icon.HOME, screen == "Home"),
            Triple("Accounts", Icon.PEOPLE, screen == "Accounts"),
            Triple("Library", Icon.BOOK,
                screen in listOf("Library", "Prompts", "Quick", "Reminders",
                    "Focus", "Dashboard", "Health", "Help", "Sync")),
            Triple("Settings", Icon.GEAR,
                screen in listOf("Settings", "Themes", "Permissions", "Backup",
                    "Safety", "Sounds", "Automation")))
        for ((s, icon, sel) in items) {
            val item = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = if (sel) rounded(act, 18, p.lav) else null
                setPadding(dp(act, 4), dp(act, 7), dp(act, 4), dp(act, 7))
                minimumHeight = dp(act, 48)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                pressable(this)
                contentDescription = s
                setOnClickListener {
                    haptic(this)
                    if (screen == s) {
                        // Re-tap current tab: smooth scroll to top (v2.2.6).
                        // Switching sections keeps saved scroll; only a
                        // same-tab re-tap goes to top.
                        scrollByScreen[s] = 0
                        scroll?.smoothScrollTo(0, 0)
                    } else go(s)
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
        wrap.addView(nav)
        return wrap
    }

    companion object {
        val HELP = "How do accounts work?\nEach tab is a separate browser space. " +
            "Sign in once per tab on the official muse.ai page; the login stays " +
            "saved in that tab after closing the app.\n\n" +
            "Why only muse.ai?\nThis app is only for Muse. Other links ask before " +
            "opening in your normal browser.\n\n" +
            "Google/Facebook sign-in button not working?\nUse email/phone + code — " +
            "it is the reliable way inside apps.\n\n" +
            "Will I get new-message notifications?\nThe muse.ai web version has no " +
            "official push, so this app cannot honestly detect new messages. " +
            "Background watch only keeps spaces ready and shows status. Use " +
            "Reminders to check accounts.\n\n" +
            "How many accounts?\nUp to 8."
        val SYNC = "Chats, images and files live on Muse's server and sync inside " +
            "each account when you open it. This app stores only each account's " +
            "separate browser session on this phone, so accounts never mix. " +
            "Backup export never includes logins."
        val SAFETY = "• Sign in only on muse.ai / auth.muse.ai — check the lock " +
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
