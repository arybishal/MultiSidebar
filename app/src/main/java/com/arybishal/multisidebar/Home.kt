package com.arybishal.multisidebar

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.media.ToneGenerator
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Video-matched home: dashboard, accounts, settings, more (own branding,
 *  black text / white bg; Black theme inverts app chrome only). */
class HomeUi(private val act: Activity) {
    private var screen = "Home"
    private var query = ""
    private var chip = "All"
    private val dark: Boolean get() = when (Store.theme(act)) {
        "Black" -> true
        "Auto" -> (act.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        else -> false
    }
    private val bg get() = if (dark) Color.BLACK else Color.WHITE
    private val fg get() = if (dark) Color.WHITE else INK
    private val sub get() = if (dark) Color.parseColor("#BDBDBD") else GRAY
    private val cardBg get() = if (dark) Color.parseColor("#1A1A1A") else FAINT
    private val line get() = if (dark) Color.parseColor("#404040") else BORDER

    fun root(): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(bg)
        }
        val scroll = ScrollView(act).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 18), dp(act, 20), dp(act, 18), dp(act, 24))
        }
        when (screen) {
            "Home" -> home(body); "Accounts" -> accounts(body)
            "Settings" -> settings(body); "More" -> more(body)
            "Prompts" -> prompts(body); "Quick" -> quick(body)
            "Reminders" -> reminders(body); "Focus" -> focus(body)
            "Dashboard" -> dashboard(body); "Health" -> health(body)
            "Help" -> info(body, "Help / FAQ", HELP)
            "Sync" -> info(body, "Accounts & Sync", SYNC)
            "Safety" -> info(body, "Account safety tips", SAFETY)
            "Permissions" -> permissions(body)
            "Themes" -> themes(body)
            "Backup" -> backup(body)
        }
        scroll.addView(body); root.addView(scroll); root.addView(bottomNav())
        return root
    }

    private fun refresh() { (act as? MainActivity)?.refresh() }
    private fun go(s: String) { screen = s; refresh() }

    private fun txt(s: String, size: Float = 15f, color: Int = fg, bold: Boolean = false) =
        TextView(act).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
    private fun card(): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(act, 18, cardBg, line)
        setPadding(dp(act, 16), dp(act, 16), dp(act, 16), dp(act, 16))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(act, 8), 0, dp(act, 8)) }
    }
    private fun btn(label: String, filled: Boolean = false, click: () -> Unit) =
        txt(label, 15f, if (filled) bg else fg, true).apply {
            gravity = Gravity.CENTER
            background = rounded(act, 14, if (filled) fg else bg, line)
            setPadding(dp(act, 14), dp(act, 13), dp(act, 14), dp(act, 13))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(act, 6), 0, dp(act, 6)) }
            isClickable = true; setOnClickListener { click() }
        }
    private fun row(title: String, subtitle: String = "", click: (() -> Unit)? = null): View {
        val r = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(act, 4), dp(act, 12), dp(act, 4), dp(act, 12))
            if (click != null) { isClickable = true; setOnClickListener { click() } }
        }
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        t.addView(txt(title, 16f, fg, true))
        if (subtitle.isNotEmpty()) t.addView(txt(subtitle, 13f, sub))
        r.addView(t)
        if (click != null) r.addView(txt("›", 22f, sub))
        return r
    }
    private fun toggleRow(title: String, subtitle: String, key: String, def: Boolean = false,
                          after: () -> Unit = {}): View {
        val on = Store.flag(act, key, def)
        return row("$title: ${if (on) "ON" else "OFF"}", subtitle) {
            Store.setFlag(act, key, !on); after(); refresh()
        }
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

    // ---------- Home ----------
    private fun home(body: LinearLayout) {
        body.addView(txt("Multi Sidebar", 26f, fg, true))
        body.addView(txt("Your digital workspace · muse.ai web version in every tab", 13f, sub))
        body.addView(txt("Tap an account to open its chat", 18f, fg, true)
            .apply { setPadding(0, dp(act, 18), 0, 0) })
        val accounts = Store.accounts(act)
        val conn = accounts.count { connected(it) }
        val stats = card()
        val srow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        for ((v, l) in listOf("${accounts.size}/${Store.MAX_ACCOUNTS}" to "Total",
            "$conn" to "Connected", "${accounts.size - conn}" to "Not signed in yet",
            (if (Store.flag(act, "bgWatch")) "On" else "Off") to "Keep-Alive")) {
            val c = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            c.addView(txt(v, 19f, fg, true).apply { gravity = Gravity.CENTER })
            c.addView(txt(l, 11f, sub).apply { gravity = Gravity.CENTER })
            srow.addView(c)
        }
        stats.addView(srow); body.addView(stats)

        body.addView(txt("Quick Actions", 18f, fg, true).apply { setPadding(0, dp(act, 14), 0, dp(act, 4)) })
        val actions = listOf(
            "Accounts" to { go("Accounts") },
            "Voice" to { voice() },
            "Prompts" to { go("Prompts") },
            "Themes" to { go("Themes") },
            "Sounds" to { go("Settings") },
            "Automation" to { go("Settings") })
        for (i in actions.indices step 3) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in i until minOf(i + 3, actions.size)) {
                val (label, click) = actions[j]
                r.addView(txt(label, 14f, fg, true).apply {
                    gravity = Gravity.CENTER
                    background = rounded(act, 14, cardBg, line)
                    setPadding(dp(act, 6), dp(act, 16), dp(act, 6), dp(act, 16))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { setMargins(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4)) }
                    isClickable = true; setOnClickListener { click() }
                })
            }
            body.addView(r)
        }
        accountSection(body)
        val info = card()
        info.addView(txt("Accounts & Sync", 16f, fg, true))
        info.addView(txt("Add up to ${Store.MAX_ACCOUNTS} accounts. Chats, images and files " +
            "sync from Muse's server inside each account — this app only keeps " +
            "each login in its own separate browser space.", 13f, sub))
        info.addView(btn("How sync works") { go("Sync") })
        body.addView(info)
    }

    private fun accountSection(body: LinearLayout) {
        val accounts = Store.accounts(act)
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(act, 16), 0, dp(act, 4))
        }
        head.addView(txt("Your Accounts (${accounts.size}/${Store.MAX_ACCOUNTS})", 18f, fg, true)
            .apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        head.addView(txt("+ Add Account", 14f, fg, true).apply {
            isClickable = true
            setOnClickListener { addAccountDialog(act) { refresh() } }
        })
        body.addView(head)
        body.addView(EditText(act).apply {
            hint = "Search accounts"; setText(query); setTextColor(fg); setHintTextColor(sub)
            background = rounded(act, 14, cardBg, line)
            setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    if (q != query) { query = q; refresh() }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        })
        val chips = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(act, 10), 0, dp(act, 2))
        }
        for (c in listOf("All", "Work", "Personal", "Labour")) {
            val sel = chip == c
            chips.addView(txt(c, 13f, if (sel) bg else fg, true).apply {
                background = rounded(act, 16, if (sel) fg else bg, line)
                setPadding(dp(act, 14), dp(act, 8), dp(act, 14), dp(act, 8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(act, 8) }
                isClickable = true; setOnClickListener { chip = c; refresh() }
            })
        }
        body.addView(chips)
        val shown = accounts.filter {
            (chip == "All" || it.category == chip) &&
                (query.isBlank() || it.name.contains(query, true))
        }
        if (shown.isEmpty()) body.addView(txt("No accounts match.", 14f, sub)
            .apply { setPadding(0, dp(act, 14), 0, 0) })
        for (acc in shown) body.addView(accountCard(acc))
    }

    private fun accountCard(acc: Account): View {
        val c = card(); c.isClickable = true
        c.setOnClickListener { openProfile(act, acc.slot) }
        c.setOnLongClickListener { accountMenu(act, acc, -1) { refresh() }; true }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(avatarView(act, acc, 48, inverted = dark))
        val t = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(act, 14), 0, 0, 0)
        }
        t.addView(txt(acc.name, 17f, fg, true))
        t.addView(txt("${acc.category} · Muse account", 13f, sub))
        top.addView(t)
        top.addView(txt(if (acc.slot == Store.lastSlot(act)) "Current" else "Inactive",
            12f, if (acc.slot == Store.lastSlot(act)) bg else sub, true).apply {
            background = rounded(act, 12,
                if (acc.slot == Store.lastSlot(act)) fg else cardBg, line)
            setPadding(dp(act, 10), dp(act, 5), dp(act, 10), dp(act, 5))
        })
        c.addView(top)
        c.addView(txt(
            (if (connected(acc)) "● Connected · Session saved" else "○ Not signed in yet — tap to sign in") +
            "\nLast active: ${lastActive(acc)} · Keep-Alive " +
            (if (Store.flag(act, "bgWatch")) "On" else "Off"), 13f, sub)
            .apply { setPadding(0, dp(act, 10), 0, 0) })
        val btns = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(txt("🎙 Voice", 14f, fg, true).apply {
            gravity = Gravity.CENTER; background = rounded(act, 12, bg, line)
            setPadding(dp(act, 10), dp(act, 10), dp(act, 10), dp(act, 10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(0, dp(act, 10), dp(act, 8), 0) }
            isClickable = true; setOnClickListener { voice() }
        })
        btns.addView(txt("⋮ Options", 14f, fg, true).apply {
            gravity = Gravity.CENTER; background = rounded(act, 12, bg, line)
            setPadding(dp(act, 10), dp(act, 10), dp(act, 10), dp(act, 10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(0, dp(act, 10), 0, 0) }
            isClickable = true
            setOnClickListener { accountMenu(act, acc, -1) { refresh() } }
        })
        c.addView(btns)
        return c
    }

    private fun voice() {
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED)
            Toast.makeText(act, "Microphone ready — use the mic inside a Muse account chat",
                Toast.LENGTH_LONG).show()
        else act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7101)
    }

    private fun accounts(body: LinearLayout) {
        body.addView(txt("Accounts", 24f, fg, true))
        body.addView(txt("Each account is a separate browser tab with its own saved login. " +
            "Only muse.ai opens inside.", 13f, sub))
        accountSection(body)
    }

    // ---------- Settings ----------
    private fun settings(body: LinearLayout) {
        body.addView(txt("Settings", 24f, fg, true))
        body.addView(row("Language", "English") {
            Toast.makeText(act, "English is the app language", Toast.LENGTH_SHORT).show() })
        body.addView(row("Support Center", "Help, FAQ and safety") { go("Help") })
        body.addView(txt("Background & notifications", 17f, fg, true)
            .apply { setPadding(0, dp(act, 16), 0, 0) })
        body.addView(toggleRow("Background watch",
            "Keeps account spaces ready with a status notification. " +
            "It cannot detect new Muse messages — the web version has no official push.",
            "bgWatch") { KeepAliveService.sync(act) })
        body.addView(toggleRow("Fast preload",
            "Warms account browsers when the app opens", "fastPreload") {
            if (Store.flag(act, "fastPreload")) preload() })
        body.addView(toggleRow("Notifications", "Reminders and watch status", "notif", true) {
            if (Build.VERSION.SDK_INT >= 33 &&
                act.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED)
                act.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7102)
        })
        body.addView(toggleRow("Sound effects", "Small tap sounds in this app", "sounds") {
            if (Store.flag(act, "sounds")) try {
                ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
                    .startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            } catch (e: Exception) {}
        })
        body.addView(txt("Battery", 17f, fg, true).apply { setPadding(0, dp(act, 16), 0, 0) })
        body.addView(row("Battery: ${if (batteryUnrestricted()) "Unrestricted" else "Optimised"}",
            "Unrestricted helps background watch stay alive") {
            try {
                act.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + act.packageName)))
            } catch (e: Exception) {
                act.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })
        body.addView(row("App notification settings", "System settings for this app") {
            act.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, act.packageName))
        })
        body.addView(txt("App", 17f, fg, true).apply { setPadding(0, dp(act, 16), 0, 0) })
        body.addView(row("Theme: ${Store.theme(act)}", "White / Black / Auto app colours") { go("Themes") })
        body.addView(row("App lock: ${if (AppLock.enabled(act)) "ON" else "OFF"}",
            "Phone PIN / fingerprint") { toggleAppLock(act); refresh() })
        body.addView(row("Quick messages", "Ready messages, tap to copy") { go("Quick") })
        body.addView(row("Camera and all access", "Microphone, camera, notifications, battery") { go("Permissions") })
        body.addView(row("Backup export / import",
            "Account names, settings, prompts — never logins") { go("Backup") })
        body.addView(row("Account safety tips", "Keep every account safe") { go("Safety") })
        body.addView(row("Check for updates", "Current v${Updater.currentVersion(act)}") {
            Updater.check(act, manual = true) })
        body.addView(txt("Multi Sidebar v${Updater.currentVersion(act)}", 12f, sub)
            .apply { gravity = Gravity.CENTER; setPadding(0, dp(act, 20), 0, 0) })
    }
    private fun batteryUnrestricted(): Boolean =
        act.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(act.packageName)
    private fun preload() {
        // Warm each profile process by touching its store entry; opening a
        // tab then starts faster. Sessions themselves stay untouched.
        Store.accounts(act).forEach { Store.genForSlot(act, it.slot) }
        Toast.makeText(act, "Account browsers warmed", Toast.LENGTH_SHORT).show()
    }

    // ---------- More ----------
    private fun more(body: LinearLayout) {
        body.addView(txt("More", 24f, fg, true))
        body.addView(row("Support Center · Help / FAQ", "Answers and safety") { go("Help") })
        body.addView(row("Language", "English") {
            Toast.makeText(act, "English is the app language", Toast.LENGTH_SHORT).show() })
        body.addView(row("Accounts & Sync", "How logins and sync work") { go("Sync") })
        body.addView(row("Dashboard", "Local stats for every account") { go("Dashboard") })
        body.addView(row("Account health", "Local check: session + last active") { go("Health") })
        body.addView(row("Prompt Library", "Save, copy and reuse prompts") { go("Prompts") })
        body.addView(row("Quick messages", "Tap to copy, paste in Muse") { go("Quick") })
        body.addView(row("Reminders", "Remind me to check an account") { go("Reminders") })
        body.addView(row("Focus Timer", "25 minute focus, 5 minute break") { go("Focus") })
        body.addView(row("Themes", "White / Black / Auto") { go("Themes") })
        body.addView(row("Sounds", "Sound effects on/off") { go("Settings") })
        body.addView(row("Backup", "Export / import names, settings, prompts") { go("Backup") })
    }

    private fun info(body: LinearLayout, title: String, text: String) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("More") } })
        body.addView(txt(title, 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, dp(act, 10)) })
        body.addView(txt(text, 15f, fg))
    }

    private fun dashboard(body: LinearLayout) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("More") } })
        body.addView(txt("Dashboard", 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, 0) })
        for (acc in Store.accounts(act)) {
            val c = card()
            c.addView(txt(acc.name, 17f, fg, true))
            c.addView(txt("${acc.category} · " +
                (if (connected(acc)) "Connected · Session saved" else "Not signed in yet") +
                "\nLast active: ${lastActive(acc)}\nOpened ${acc.opens} times", 13f, sub))
            c.addView(btn("Open ${acc.name}") { openProfile(act, acc.slot) })
            body.addView(c)
        }
    }
    private fun health(body: LinearLayout) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("More") } })
        body.addView(txt("Account health", 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, 0) })
        body.addView(txt("Local check only — based on saved session and last activity " +
            "on this phone, not Muse's servers.", 13f, sub))
        for (acc in Store.accounts(act)) {
            val score = (if (connected(acc)) 60 else 0) +
                (if (acc.lastActive > 0) 25 else 0) + (if (acc.opens > 0) 15 else 0)
            val c = card()
            c.addView(txt("${acc.name} · $score/100", 17f, fg, true))
            c.addView(txt(when {
                score >= 85 -> "Healthy — session saved and recently used."
                score >= 60 -> "Okay — session saved. Open it to refresh activity."
                else -> "Needs sign-in — tap the account and sign in once."
            }, 13f, sub))
            body.addView(c)
        }
    }

    // ---------- Prompts / quick ----------
    private fun textLibrary(body: LinearLayout, title: String, key: String,
                            ready: List<Pair<String, String>>) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("More") } })
        body.addView(txt(title, 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, 0) })
        body.addView(txt("Tap to copy, then paste inside Muse. Long-press a saved item to delete.",
            13f, sub))
        val input = EditText(act).apply {
            hint = "Write a new one…"; setTextColor(fg); setHintTextColor(sub)
            background = rounded(act, 14, cardBg, line)
            setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12))
            minLines = 2
        }
        body.addView(input)
        body.addView(btn("Save", true) {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) {
                val list = Store.textList(act, key); list.add(0, t)
                Store.saveTextList(act, key, list); refresh()
            }
        })
        body.addView(btn("Export / backup (share)") {
            val text = Store.textList(act, key).joinToString("\n\n---\n\n")
            act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
                putExtra(Intent.EXTRA_SUBJECT, title)
            }, title))
        })
        body.addView(txt("My saved", 18f, fg, true).apply { setPadding(0, dp(act, 14), 0, dp(act, 4)) })
        val saved = Store.textList(act, key)
        if (saved.isEmpty()) body.addView(txt("Nothing saved yet.", 14f, sub))
        for (item in saved) {
            val c = card(); c.isClickable = true
            c.setOnClickListener { copy(item) }
            c.setOnLongClickListener {
                val list = Store.textList(act, key); list.remove(item)
                Store.saveTextList(act, key, list); refresh(); true
            }
            c.addView(txt(item, 15f, fg))
            body.addView(c)
        }
        if (ready.isNotEmpty()) {
            body.addView(txt("Ready — tap to copy, long-press to save", 18f, fg, true)
                .apply { setPadding(0, dp(act, 14), 0, dp(act, 4)) })
            for ((cat, text) in ready) {
                val c = card(); c.isClickable = true
                c.setOnClickListener { copy(text) }
                c.setOnLongClickListener {
                    val list = Store.textList(act, key)
                    if (text !in list) { list.add(0, text); Store.saveTextList(act, key, list) }
                    Toast.makeText(act, "Saved", Toast.LENGTH_SHORT).show(); refresh(); true
                }
                c.addView(txt(cat.uppercase(), 11f, sub, true))
                c.addView(txt(text, 15f, fg))
                body.addView(c)
            }
        }
    }
    private fun prompts(body: LinearLayout) = textLibrary(body, "Prompt Library", "prompts", READY_PROMPTS)
    private fun quick(body: LinearLayout) = textLibrary(body, "Quick messages", "quickMessages", READY_QUICK)

    private fun reminders(body: LinearLayout) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("More") } })
        body.addView(txt("Reminders", 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, 0) })
        body.addView(txt("Pick an account and time — a notification will remind you to check it.",
            13f, sub))
        for (acc in Store.accounts(act)) {
            val c = card()
            c.addView(txt(acc.name, 17f, fg, true))
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for ((label, mins) in listOf("15 min" to 15, "1 hour" to 60, "4 hours" to 240)) {
                r.addView(txt(label, 14f, fg, true).apply {
                    gravity = Gravity.CENTER; background = rounded(act, 12, bg, line)
                    setPadding(dp(act, 8), dp(act, 10), dp(act, 8), dp(act, 10))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { setMargins(dp(act, 4), dp(act, 10), dp(act, 4), 0) }
                    isClickable = true
                    setOnClickListener { scheduleReminder(acc.name, mins) }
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
        Toast.makeText(act, "Reminder set for $name in $mins minutes", Toast.LENGTH_SHORT).show()
    }

    private var focusLeft = 25 * 60
    private var focusRunning = false
    private val handler = Handler(Looper.getMainLooper())
    private fun focus(body: LinearLayout) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { focusRunning = false; go("More") } })
        body.addView(txt("Focus Timer", 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, 0) })
        val time = txt("%02d:%02d".format(focusLeft / 60, focusLeft % 60), 56f, fg, true)
            .apply { gravity = Gravity.CENTER; setPadding(0, dp(act, 30), 0, dp(act, 10)) }
        body.addView(time)
        body.addView(btn(if (focusRunning) "Pause" else "Start focus", true) {
            focusRunning = !focusRunning
            if (focusRunning) tick(time)
            refresh()
        })
        body.addView(btn("25 min focus") { focusLeft = 25 * 60; focusRunning = false; refresh() })
        body.addView(btn("5 min break") { focusLeft = 5 * 60; focusRunning = false; refresh() })
        body.addView(btn("Reset") { focusLeft = 25 * 60; focusRunning = false; refresh() })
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
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("Settings") } })
        body.addView(txt("Themes", 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, 0) })
        body.addView(txt("App colours. muse.ai pages keep their own look.", 13f, sub))
        for (t in listOf("White", "Black", "Auto")) {
            body.addView(row((if (Store.theme(act) == t) "● " else "○ ") + t,
                when (t) { "White" -> "Black text on white (default)"
                    "Black" -> "White text on black"; else -> "Follows phone dark mode" }) {
                Store.setTheme(act, t); refresh()
            })
        }
    }

    private fun permissions(body: LinearLayout) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("Settings") } })
        body.addView(txt("Camera and all access", 24f, fg, true)
            .apply { setPadding(0, dp(act, 10), 0, 0) })
        fun status(perm: String) =
            if (act.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) "Allowed" else "Not allowed"
        body.addView(row("Microphone: ${status(Manifest.permission.RECORD_AUDIO)}",
            "Voice notes inside Muse") {
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7101); refresh() })
        body.addView(row("Camera: ${status(Manifest.permission.CAMERA)}",
            "Photos inside Muse") {
            act.requestPermissions(arrayOf(Manifest.permission.CAMERA), 7103); refresh() })
        if (Build.VERSION.SDK_INT >= 33)
            body.addView(row("Notifications: ${status(Manifest.permission.POST_NOTIFICATIONS)}",
                "Reminders and watch status") {
                act.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7102); refresh() })
        body.addView(row("Battery: ${if (batteryUnrestricted()) "Unrestricted" else "Optimised"}",
            "For background watch") {
            try {
                act.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + act.packageName)))
            } catch (e: Exception) {
                act.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })
        body.addView(row("All app settings", "System settings page") {
            act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + act.packageName)))
        })
    }

    private fun backup(body: LinearLayout) {
        body.addView(txt("‹ Back", 15f, fg, true).apply {
            isClickable = true; setOnClickListener { go("Settings") } })
        body.addView(txt("Backup", 24f, fg, true).apply { setPadding(0, dp(act, 10), 0, 0) })
        body.addView(txt("Exports account names, categories, settings, prompts and quick " +
            "messages as JSON. It never includes logins, cookies or passwords — " +
            "sign-in always happens on muse.ai.", 13f, sub))
        body.addView(btn("Export backup file", true) {
            act.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "multi-sidebar-backup.json")
                addCategory(Intent.CATEGORY_OPENABLE)
            }, MainActivity.REQ_EXPORT)
        })
        body.addView(btn("Share backup") {
            act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_TEXT, Store.exportJson(act))
                putExtra(Intent.EXTRA_SUBJECT, "Multi Sidebar backup")
            }, "Share backup"))
        })
        body.addView(btn("Import backup file") {
            act.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "application/json"; addCategory(Intent.CATEGORY_OPENABLE)
            }, MainActivity.REQ_IMPORT)
        })
    }

    private fun bottomNav(): View {
        val nav = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(bg)
            setPadding(dp(act, 8), dp(act, 8), dp(act, 8), dp(act, 12))
        }
        for (s in listOf("Home", "Accounts", "Settings", "More")) {
            val sel = screen == s || (s == "More" && screen in
                listOf("Prompts", "Quick", "Reminders", "Focus", "Dashboard", "Health", "Help", "Sync"))
            nav.addView(txt(s, 14f, if (sel) bg else fg, true).apply {
                gravity = Gravity.CENTER
                background = rounded(act, 14, if (sel) fg else bg, if (sel) null else line)
                setPadding(dp(act, 6), dp(act, 12), dp(act, 6), dp(act, 12))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(dp(act, 4), 0, dp(act, 4), 0) }
                isClickable = true; setOnClickListener { go(s) }
            })
        }
        return nav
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
