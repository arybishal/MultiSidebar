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
import android.widget.FrameLayout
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
    private var chipRow: LinearLayout? = null
    private val backGuard = BackGuard()
    private val animatedScreens = mutableSetOf<String>()

    fun root(): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(p.bg)
        }
        val sc = ScrollView(act).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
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
            // wasted); generous bottom padding so the last card scrolls
            // fully clear of the floating navbar instead of peeking cut
            // behind it.
            setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 36))
        }
        sc.clipToPadding = false
        when (screen) {
            "Home" -> home(body); "Accounts" -> accounts(body)
            "Settings" -> settings(body); "More" -> more(body)
            "Prompts" -> prompts(body); "Quick" -> quick(body)
            "Reminders" -> reminders(body); "Focus" -> focus(body)
            "Dashboard" -> dashboard(body); "Health" -> health(body)
            "Help" -> info(body, "Help / FAQ", HELP, "More")
            "Sync" -> info(body, "Accounts & Sync", SYNC, "More")
            "Safety" -> info(body, "Account safety tips", SAFETY, "Settings")
            "Permissions" -> permissions(body)
            "Themes" -> themes(body)
            "Backup" -> backup(body)
            "Sounds" -> sounds(body)
            "Automation" -> automation(body)
        }
        sc.addView(body); root.addView(sc); root.addView(bottomNav())
        val restore = scrollByScreen[screen] ?: 0
        if (restore > 0) sc.post { sc.scrollTo(0, restore) }
        if (animatedScreens.add(screen)) slideIn(body, act)
        return root
    }

    private fun saveScroll() { scroll?.let { scrollByScreen[screen] = it.scrollY } }
    private fun refresh() { saveScroll(); (act as? MainActivity)?.refresh() }
    private fun go(s: String) { saveScroll(); screen = s; (act as? MainActivity)?.refresh() }

    /** One back never exits: sub-screen -> parent/Home, Home -> double-back. */
    fun handleBack(): Boolean {
        val parent = when (screen) {
            "Home" -> null
            "Accounts", "Settings", "More" -> "Home"
            "Themes", "Permissions", "Backup", "Safety", "Sounds", "Automation" -> "Settings"
            else -> "More"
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
        t.addView(txt("All your Muse accounts, one place", 12.5f, p.sub))
        head.addView(t)
        head.addView(badge(act, "v2.2 PREMIUM", "gradient"))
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

    // ---------- Home (Option 6) ----------
    private fun home(body: LinearLayout) {
        rowIndex = 0
        header(body)
        val accounts = Store.accounts(act)
        val conn = accounts.count { connected(it) }
        val current = accounts.firstOrNull { it.slot == Store.lastSlot(act) }
            ?: accounts.firstOrNull()

        // Hero / Muse AI browser at top.
        val hero = card(22)
        val heroTop = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val ht = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        ht.addView(txt("Your Digital Workspace", 20f, p.ink, bold = true))
        ht.addView(txt("Tap an account to open its chat.", 13f, p.sub)
            .apply { setPadding(0, dp(act, 4), 0, 0) })
        if (current != null) ht.addView(txt(
            "Muse AI Browser · ${current.name}", 12.5f, PURPLE, bold = true)
            .apply { setPadding(0, dp(act, 8), 0, 0) })
        heroTop.addView(ht)
        heroTop.addView(FrameLayout(act).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(p.lav); setStroke(dp(act, 1), p.line)
            }
            layoutParams = LinearLayout.LayoutParams(dp(act, 84), dp(act, 84))
            addView(mascotView(act, 68).apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(act, 68), dp(act, 68), Gravity.CENTER)
            })
        })
        hero.addView(heroTop)
        if (current != null) {
            hero.addView(btn("Open Muse AI Browser — ${current.name}", true, Icon.GLOBE) {
                openProfile(act, current.slot)
            })
        }
        val stats = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(act, 16, p.lav)
            setPadding(dp(act, 8), dp(act, 12), dp(act, 8), dp(act, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(act, 10) }
        }
        for ((v, l, green) in listOf(
            Triple("${accounts.size}/${Store.MAX_ACCOUNTS}", "Total", false),
            Triple("$conn", "Connected", true),
            Triple("${accounts.size - conn}", "Offline", false),
            Triple(if (Store.flag(act, "bgWatch")) "On" else "Off", "Keep-Alive", true))) {
            val c = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            c.addView(txt(v, 17f, if (green) GREEN else p.ink, bold = true)
                .apply { gravity = Gravity.CENTER; maxLines = 1 })
            c.addView(txt(l, 11.5f, p.sub).apply { gravity = Gravity.CENTER; maxLines = 1 })
            stats.addView(c)
        }
        hero.addView(stats)
        body.addView(hero)

        // Quick Actions.
        val qaHead = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 2), dp(act, 14), dp(act, 2), dp(act, 6))
        }
        qaHead.addView(txt("Quick Actions", 17f, p.ink, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        qaHead.addView(txt("Manage all", 13f, PURPLE, bold = true).apply {
            setPadding(dp(act, 10), dp(act, 8), dp(act, 2), dp(act, 8))
            pressable(this); setOnClickListener { haptic(this); go("More") }
        })
        body.addView(qaHead)
        val actions = listOf(
            Triple("Accounts", Icon.PEOPLE) { go("Accounts") },
            Triple("Voice", Icon.MIC) { voice() },
            Triple("Prompts", Icon.STAR) { go("Prompts") },
            Triple("Themes", Icon.PALETTE) { go("Themes") },
            Triple("Sounds", Icon.SOUND) { go("Sounds") },
            Triple("Automation", Icon.BOLT) { go("Automation") })
        for (i in actions.indices step 3) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in i until minOf(i + 3, actions.size)) {
                val (labelText, icon, click) = actions[j]
                val tile = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    background = cardBg(act, 18)
                    elevation = dp(act, 1).toFloat()
                    setPadding(dp(act, 6), dp(act, 14), dp(act, 6), dp(act, 12))
                    minimumHeight = dp(act, 92)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
                    pressable(this)
                    setOnClickListener { haptic(this); click() }
                }
                tile.addView(pastelIcon(act, icon, j))
                tile.addView(txt(labelText, 13f, p.ink, medium = true)
                    .apply { gravity = Gravity.CENTER; setPadding(0, dp(act, 8), 0, 0) })
                r.addView(tile)
            }
            body.addView(r)
        }

        accountSection(body)

        val info = card(20)
        info.addView(txt("Accounts & Sync", 16f, p.ink, bold = true))
        info.addView(txt("Add up to ${Store.MAX_ACCOUNTS} accounts. After sign-in, each " +
            "account's chats, images and files sync from the Muse server. " +
            "Tap to learn more.", 13f, p.sub).apply { setPadding(0, dp(act, 6), 0, 0) })
        info.addView(btn("How sync works", false, Icon.REFRESH) { go("Sync") })
        body.addView(info)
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
            if (connected(acc)) "  Connected · Session saved"
            else "  Not signed in yet — tap to sign in",
            12.5f, if (connected(acc)) GREEN else p.sub, bold = connected(acc)).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        t.addView(status)
        t.addView(txt("Last active: ${lastActive(acc)} · Keep-Alive: " +
            if (Store.flag(act, "bgWatch")) "On" else "Off", 12f, p.sub).apply {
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
        screenTitle(body, "Accounts",
            "Each account is a separate browser tab with its own saved login. " +
                "Only muse.ai opens inside.")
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

    // ---------- More ----------
    private fun more(body: LinearLayout) {
        rowIndex = 0
        header(body)
        screenTitle(body, "More")
        body.addView(row("Support Center · Help / FAQ", "Answers and safety",
            Icon.INFO) { go("Help") })
        body.addView(row("Language", "English", Icon.GLOBE) {
            Toast.makeText(act, "English is the app language", Toast.LENGTH_SHORT).show() })
        body.addView(row("Accounts & Sync", "How logins and sync work",
            Icon.REFRESH) { go("Sync") })
        body.addView(row("Dashboard", "Local stats for every account",
            Icon.GRID) { go("Dashboard") })
        body.addView(row("Account health", "Local check: session + last active",
            Icon.HEART) { go("Health") })
        body.addView(row("Prompt Library", "Save, copy and reuse prompts",
            Icon.STAR) { go("Prompts") })
        body.addView(row("Quick messages", "Tap to copy, paste in Muse",
            Icon.CHAT) { go("Quick") })
        body.addView(row("Reminders", "Remind me to check an account",
            Icon.BELL) { go("Reminders") })
        body.addView(row("Focus Timer", "25 minute focus, 5 minute break",
            Icon.TIMER) { go("Focus") })
        body.addView(row("Themes", "Lavender / White / Black / Auto",
            Icon.PALETTE) { go("Themes") })
        body.addView(row("Sounds", "Sound effects on/off", Icon.SOUND) { go("Sounds") })
        body.addView(row("Backup", "Export / import names, settings, prompts",
            Icon.DOWNLOAD) { go("Backup") })
    }

    private fun info(body: LinearLayout, title: String, text: String, backTo: String) {
        screenTitle(body, title, "", backTo)
        val c = card(20)
        c.addView(txt(text, 14.5f, p.ink))
        body.addView(c)
    }

    private fun dashboard(body: LinearLayout) {
        screenTitle(body, "Dashboard", "Local stats on this phone.", "More")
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
                "not Muse's servers.", "More")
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
            "More")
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
            "More")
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
        screenTitle(body, "Focus Timer", "", "More")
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

    private fun permissions(body: LinearLayout) {
        rowIndex = 0
        screenTitle(body, "Camera and all access", "", "Settings")
        fun status(perm: String) =
            if (act.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED)
                "Allowed" else "Not allowed"
        body.addView(row("Microphone: ${status(Manifest.permission.RECORD_AUDIO)}",
            "Voice notes inside Muse", Icon.MIC) {
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7101)
            refresh() })
        body.addView(row("Camera: ${status(Manifest.permission.CAMERA)}",
            "Photos inside Muse", Icon.EYE) {
            act.requestPermissions(arrayOf(Manifest.permission.CAMERA), 7103)
            refresh() })
        if (Build.VERSION.SDK_INT >= 33)
            body.addView(row(
                "Notifications: ${status(Manifest.permission.POST_NOTIFICATIONS)}",
                "Reminders and watch status", Icon.BELL) {
                act.requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7102)
                refresh() })
        body.addView(row(
            "Battery: ${if (batteryUnrestricted()) "Unrestricted" else "Optimised"}",
            "For background watch", Icon.BOLT) { batterySettings() })
        body.addView(row("All app settings", "System settings page", Icon.GEAR) {
            act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + act.packageName)))
        })
    }

    private fun backup(body: LinearLayout) {
        screenTitle(body, "Backup",
            "Exports account names, categories, settings, prompts and quick " +
                "messages as JSON. It never includes logins, cookies or " +
                "passwords — sign-in always happens on muse.ai.", "Settings")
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
        // v2.2.4: proper floating pill — enough wrapper padding on every
        // side for the shadow to render cleanly (tight padding + 6dp
        // elevation clipped/smeared the shadow at the screen edges in
        // the user screenshot), lavender to the bottom edge, clean
        // margin above the gesture area.
        val wrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 14))
            setBackgroundColor(p.bg)
            clipChildren = false
            clipToPadding = false
        }
        val nav = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(act, 24, p.card, p.line)
            elevation = dp(act, 3).toFloat()
            setPadding(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 6))
        }
        val items = listOf(
            Triple("Home", Icon.HOME, screen == "Home"),
            Triple("Accounts", Icon.PEOPLE, screen == "Accounts"),
            Triple("Settings", Icon.GEAR,
                screen in listOf("Settings", "Themes", "Permissions", "Backup",
                    "Safety", "Sounds", "Automation")),
            Triple("More", Icon.DOTS,
                screen in listOf("More", "Prompts", "Quick", "Reminders", "Focus",
                    "Dashboard", "Health", "Help", "Sync")))
        for ((s, icon, sel) in items) {
            val item = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = if (sel) rounded(act, 18, p.lav) else null
                setPadding(dp(act, 4), dp(act, 7), dp(act, 4), dp(act, 7))
                minimumHeight = dp(act, 56)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                pressable(this)
                contentDescription = s
                setOnClickListener { if (screen != s) { haptic(this); go(s) } }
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
