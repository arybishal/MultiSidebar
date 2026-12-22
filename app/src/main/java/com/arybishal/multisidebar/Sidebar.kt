package com.arybishal.multisidebar

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

// Approved v2.1 design tokens: black text, white background, grays only.
val INK: Int = Color.parseColor("#111111")
val GRAY: Int = Color.parseColor("#666666")
val FAINT: Int = Color.parseColor("#F5F5F5")
val BORDER: Int = Color.parseColor("#D9D9D9")

fun rounded(ctx: Context, radiusDp: Int, fill: Int, stroke: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = dp(ctx, radiusDp).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(ctx, 1), stroke)
    }

/** Black circle, white initial (white circle/black initial on a black tab). */
fun avatarView(ctx: Context, account: Account, sizeDp: Int = 44, inverted: Boolean = false): TextView {
    val tv = TextView(ctx)
    tv.text = account.name.trim().firstOrNull()?.uppercase() ?: "A"
    tv.setTextColor(if (inverted) Color.BLACK else Color.WHITE)
    tv.textSize = sizeDp * 0.42f
    tv.typeface = Typeface.DEFAULT_BOLD
    tv.gravity = Gravity.CENTER
    tv.background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (inverted) Color.WHITE else Color.BLACK)
    }
    tv.layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
    return tv
}

fun openProfile(ctx: Context, slot: Int) {
    Store.setLastSlot(ctx, slot); Store.touch(ctx, slot)
    val cls = Class.forName("com.arybishal.multisidebar.ProfileActivity$slot")
    val intent = Intent(ctx, cls).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    ctx.startActivity(intent)
}

private fun label(ctx: Context, text: String, size: Float, color: Int = INK,
                  bold: Boolean = false): TextView = TextView(ctx).apply {
    this.text = text; textSize = size; setTextColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

private fun hostOf(ctx: Context, slot: Int): String =
    Store.lastUrl(ctx, slot)?.let { Uri.parse(it).host } ?: "muse.ai"

/**
 * Sidebar account list. Every row is a different Muse account in its own
 * browser space. Tap opens it; long-press opens its bottom sheet.
 */
fun buildSidebar(
    activity: Activity,
    activeSlot: Int,
    onPick: (Account) -> Unit,
    onChanged: () -> Unit,
    onOverview: (() -> Unit)? = null
): View {
    val ctx = activity
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.WHITE)
    }
    val header = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 20), dp(ctx, 24), dp(ctx, 20), dp(ctx, 16))
    }
    header.addView(label(ctx, "Multi Sidebar", 22f, INK, bold = true))
    header.addView(label(ctx,
        "Each tab is a separate browser with a different Muse account. " +
            "Logins stay saved after closing the app.",
        13f, GRAY).apply { setPadding(0, dp(ctx, 6), 0, 0) })
    root.addView(header)

    val listBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    for (acc in Store.accounts(ctx)) {
        val active = acc.slot == activeSlot
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            isClickable = true
            if (active) background = rounded(ctx, 14, FAINT, BORDER)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(ctx, 10), dp(ctx, 3), dp(ctx, 10), dp(ctx, 3)) }
        }
        row.addView(avatarView(ctx, acc))
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(ctx, 14), 0, 0, 0)
        }
        texts.addView(label(ctx, acc.name + if (acc.pinned) "  · pinned" else "", 17f, INK, bold = active))
        texts.addView(label(ctx,
            if (active) "● Open now · ${hostOf(ctx, acc.slot)}"
            else "● Login saved in this tab · ${hostOf(ctx, acc.slot)}",
            12f, GRAY).apply { setPadding(0, dp(ctx, 2), 0, 0) })
        row.addView(texts)
        row.addView(label(ctx, "›", 22f, GRAY))
        row.setOnClickListener { onPick(acc) }
        row.setOnLongClickListener { accountMenu(activity, acc, activeSlot, onChanged); true }
        listBox.addView(row)
    }
    root.addView(ScrollView(ctx).apply {
        addView(listBox)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    })

    if (onOverview != null) {
        root.addView(label(ctx, "▦  All account browsers", 15f, INK, bold = true).apply {
            setPadding(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 6))
            isClickable = true; setOnClickListener { onOverview() }
        })
    }
    root.addView(label(ctx, "+  Add account tab", 16f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        background = rounded(ctx, 14, Color.BLACK)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 6)) }
        setPadding(dp(ctx, 16), dp(ctx, 15), dp(ctx, 16), dp(ctx, 15))
        isClickable = true
        setOnClickListener { addAccountDialog(activity, onChanged) }
    })
    root.addView(label(ctx, "⚙  Settings  ·  App lock", 15f, INK, bold = true).apply {
        setPadding(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 8))
        isClickable = true
        setOnClickListener { showSettings(activity) }
    })
    root.addView(label(ctx,
        "Long-press a tab or name to rename, pin or remove.\n" +
            "You sign in yourself on the official muse.ai page — " +
            "this app never sees your password.",
        12f, GRAY).apply { setPadding(dp(ctx, 20), 0, dp(ctx, 20), dp(ctx, 18)) })
    return root
}

/** All-spaces overview: every account browser as a card. */
fun showOverview(
    activity: Activity,
    activeSlot: Int,
    onPick: (Account) -> Unit,
    onChanged: () -> Unit
) {
    val ctx = activity
    val dialog = Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar)
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.WHITE)
        setPadding(dp(ctx, 18), dp(ctx, 20), dp(ctx, 18), dp(ctx, 18))
    }
    val head = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    }
    head.addView(label(ctx, "All account browsers", 21f, INK, bold = true).apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
    head.addView(label(ctx, "✕", 20f, INK, bold = true).apply {
        setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 4), dp(ctx, 6))
        isClickable = true; contentDescription = "Close overview"
        setOnClickListener { dialog.dismiss() }
    })
    root.addView(head)
    root.addView(label(ctx,
        "Each card is a separate browser tab with a different Muse account. " +
            "Tap a card to open it — it stays logged in.",
        13f, GRAY).apply { setPadding(0, dp(ctx, 6), 0, dp(ctx, 14)) })

    val grid = GridLayout(ctx).apply { columnCount = 2 }
    val cardW = (ctx.resources.displayMetrics.widthPixels - dp(ctx, 18 * 2 + 12)) / 2
    for (acc in Store.accounts(ctx)) {
        val active = acc.slot == activeSlot
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = if (active) rounded(ctx, 18, Color.BLACK)
                         else rounded(ctx, 18, Color.WHITE, BORDER)
            setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
            layoutParams = GridLayout.LayoutParams().apply {
                width = cardW; height = ViewGroup.LayoutParams.WRAP_CONTENT
                setMargins(0, 0, dp(ctx, 12), dp(ctx, 12))
            }
            isClickable = true
        }
        card.addView(avatarView(ctx, acc, 44, inverted = active))
        card.addView(label(ctx, acc.name + if (acc.pinned) "  · pinned" else "", 17f,
            if (active) Color.WHITE else INK, bold = true)
            .apply { setPadding(0, dp(ctx, 12), 0, 0); maxLines = 2 })
        card.addView(label(ctx,
            if (active) "● Open now" else "● Separate login",
            12f, if (active) Color.WHITE else GRAY)
            .apply { setPadding(0, dp(ctx, 4), 0, 0) })
        card.addView(label(ctx, "🔒 " + hostOf(ctx, acc.slot), 12f,
            if (active) Color.WHITE else GRAY)
            .apply { setPadding(0, dp(ctx, 2), 0, 0) })
        card.setOnClickListener { dialog.dismiss(); onPick(acc) }
        card.setOnLongClickListener {
            accountMenu(activity, acc, activeSlot) {
                dialog.dismiss(); onChanged()
                showOverview(activity, activeSlot, onPick, onChanged)
            }
            true
        }
        grid.addView(card)
    }
    // + Add card
    val addCard = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = rounded(ctx, 18, FAINT, BORDER)
        setPadding(dp(ctx, 16), dp(ctx, 22), dp(ctx, 16), dp(ctx, 22))
        layoutParams = GridLayout.LayoutParams().apply {
            width = cardW; height = ViewGroup.LayoutParams.WRAP_CONTENT
            setMargins(0, 0, dp(ctx, 12), dp(ctx, 12))
        }
        isClickable = true
    }
    addCard.addView(label(ctx, "+", 30f, INK, bold = true).apply { gravity = Gravity.CENTER })
    addCard.addView(label(ctx, "Add account", 14f, INK, bold = true).apply { gravity = Gravity.CENTER })
    addCard.setOnClickListener {
        addAccountDialog(activity) {
            dialog.dismiss(); onChanged()
            showOverview(activity, activeSlot, onPick, onChanged)
        }
    }
    grid.addView(addCard)
    root.addView(ScrollView(ctx).apply { addView(grid) })
    dialog.setContentView(root)
    dialog.show()
    dialog.window?.setLayout(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
}

// ---------- Bottom sheets (black on white) ----------

data class SheetItem(val title: String, val sub: String = "", val action: () -> Unit)

fun showSheet(activity: Activity, title: String, subtitle: String, items: List<SheetItem>) {
    val ctx = activity
    val dialog = Dialog(activity)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadii = floatArrayOf(
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(),
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(), 0f, 0f, 0f, 0f)
            setColor(Color.WHITE)
        }
        setPadding(dp(ctx, 22), dp(ctx, 12), dp(ctx, 22), dp(ctx, 18))
    }
    root.addView(View(ctx).apply {
        background = rounded(ctx, 3, BORDER)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 5)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, 0, 0, dp(ctx, 16))
        }
    })
    root.addView(label(ctx, title, 19f, INK, bold = true))
    if (subtitle.isNotBlank()) {
        root.addView(label(ctx, subtitle, 13f, GRAY)
            .apply { setPadding(0, dp(ctx, 5), 0, dp(ctx, 8)) })
    }
    val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    for (item in items) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 4), dp(ctx, 13), dp(ctx, 4), dp(ctx, 13))
            isClickable = true
            setOnClickListener { dialog.dismiss(); item.action() }
        }
        row.addView(label(ctx, item.title, 16f, INK))
        if (item.sub.isNotBlank()) {
            row.addView(label(ctx, item.sub, 12f, GRAY)
                .apply { setPadding(0, dp(ctx, 2), 0, 0) })
        }
        list.addView(row)
        list.addView(View(ctx).apply {
            setBackgroundColor(BORDER)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        })
    }
    root.addView(ScrollView(ctx).apply { addView(list) })
    root.addView(label(ctx, "Cancel", 16f, INK, bold = true).apply {
        gravity = Gravity.CENTER
        background = rounded(ctx, 14, FAINT, BORDER)
        setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, 14) }
        isClickable = true
        setOnClickListener { dialog.dismiss() }
    })
    dialog.setContentView(root)
    dialog.show()
    dialog.window?.apply {
        setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        setBackgroundDrawableResource(android.R.color.transparent)
    }
}

fun showInfoSheet(activity: Activity, title: String, body: String,
                  button: String = "Got it", onDone: () -> Unit = {}) {
    showSheet(activity, title, body, listOf(SheetItem(button) { onDone() }))
}

private fun nameInput(ctx: Context, initial: String): EditText = EditText(ctx).apply {
    setText(initial); setSelection(text.length)
    setTextColor(INK); setHintTextColor(GRAY)
    background = rounded(ctx, 12, Color.WHITE, BORDER)
    setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
    hint = "Account name"
}

private fun inputSheet(activity: Activity, title: String, message: String,
                       initial: String, positive: String, onSave: (String) -> Unit) {
    val ctx = activity
    val input = nameInput(ctx, initial)
    val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 22), dp(ctx, 8), dp(ctx, 22), 0)
        addView(input)
    }
    AlertDialog.Builder(activity)
        .setTitle(title).setMessage(message).setView(box)
        .setPositiveButton(positive) { _, _ -> onSave(input.text.toString().trim()) }
        .setNegativeButton("Cancel", null)
        .show()
}

fun addAccountDialog(activity: Activity, onChanged: () -> Unit) {
    if (Store.accounts(activity).size >= Store.MAX_ACCOUNTS) {
        Toast.makeText(activity, "Maximum ${Store.MAX_ACCOUNTS} accounts", Toast.LENGTH_SHORT).show()
        return
    }
    inputSheet(activity, "Add account tab",
        "Name this tab for its Muse account. It is a separate browser " +
            "space — you sign in on the official muse.ai page after opening it, " +
            "and the login stays saved in this tab.",
        "", "Add") { name ->
        val acc = Store.add(activity, name)
        if (acc != null) {
            Toast.makeText(activity, "${acc.name} added — tap it to sign in", Toast.LENGTH_SHORT).show()
            onChanged()
        }
    }
}

fun accountMenu(activity: Activity, acc: Account, activeSlot: Int, onChanged: () -> Unit) {
    showSheet(activity, acc.name,
        "Separate browser tab · 🔒 " + hostOf(activity, acc.slot),
        listOf(
            SheetItem("Rename", "Change the name shown on this tab") {
                inputSheet(activity, "Rename account", "", acc.name, "Save") { name ->
                    Store.rename(activity, acc.slot, name); onChanged()
                }
            },
            SheetItem("Category: ${acc.category}", "Work / Personal / Labour") {
                showSheet(activity, "Category for ${acc.name}", "",
                    listOf("Work", "Personal", "Labour").map { c ->
                        SheetItem((if (acc.category == c) "● " else "○ ") + c) {
                            Store.setCategory(activity, acc.slot, c); onChanged()
                        }
                    })
            },
            SheetItem(if (acc.pinned) "Unpin tab" else "Pin tab",
                if (acc.pinned) "Pinned tabs stay first" else "Keep this tab first in the strip") {
                Store.setPinned(activity, acc.slot, !acc.pinned); onChanged()
            },
            SheetItem("Remove account",
                "Deletes only this tab's saved login and browsing data") {
                showSheet(activity, "Remove ${acc.name}?",
                    "This signs this account out in this app and deletes only " +
                        "this tab's saved session and browsing data. " +
                        "Other account tabs are not touched.",
                    listOf(SheetItem("Remove this account", "Only this tab's login is cleared") {
                        removeAccount(activity, acc, activeSlot, onChanged)
                    }))
            }
        ))
}

fun removeAccount(activity: Activity, acc: Account, activeSlot: Int, onChanged: () -> Unit) {
    Store.remove(activity, acc.slot)
    activity.sendBroadcast(
        Intent(Store.ACTION_CLEAR_PROFILE).apply {
            setPackage(activity.packageName)
            putExtra("slot", acc.slot)
        }
    )
    Toast.makeText(activity, "${acc.name} removed", Toast.LENGTH_SHORT).show()
    if (acc.slot == activeSlot && activity is ProfileActivity) {
        activity.clearAndClose()
    } else {
        onChanged()
    }
}

/** Settings as a clean black/white bottom sheet. */
fun showSettings(
    activity: Activity,
    onToolbarChanged: () -> Unit = {},
    onTextZoom: (Int) -> Unit = {},
    reopenAfterToolbarChange: Boolean = true
) {
    val version = Updater.currentVersion(activity)
    val lockOn = AppLock.enabled(activity)
    val bottom = Store.toolbarBottom(activity)
    showSheet(activity, "Settings", "Multi Sidebar v$version", listOf(
        SheetItem("App lock: " + if (lockOn) "ON" else "OFF",
            "Phone PIN / fingerprint before opening accounts") {
            toggleAppLock(activity)
            showSettings(activity, onToolbarChanged, onTextZoom)
        },
        SheetItem("Toolbar position: " + if (bottom) "Bottom" else "Top",
            "Bottom is easier with one thumb") {
            Store.setToolbarBottom(activity, !bottom)
            onToolbarChanged()
            if (reopenAfterToolbarChange) {
                showSettings(activity, onToolbarChanged, onTextZoom, reopenAfterToolbarChange)
            }
        },
        SheetItem("Text size", "Current ${Store.textZoom(activity)}%") {
            val labels = listOf("Smaller · 85%", "Default · 100%", "Larger · 115%", "Extra large · 130%")
            val zooms = listOf(85, 100, 115, 130)
            showSheet(activity, "Text size", "Applies to muse.ai pages",
                labels.mapIndexed { i, l ->
                    SheetItem((if (zooms[i] == Store.textZoom(activity)) "● " else "○ ") + l) {
                        Store.setTextZoom(activity, zooms[i]); onTextZoom(zooms[i])
                    }
                })
        },
        SheetItem("How tabs work", "Each tab = a different Muse account") {
            showWelcome(activity)
        },
        SheetItem("Safety & how sign-in works", "Official muse.ai pages only") {
            showInfoSheet(activity, "Safety",
                "Sign-in happens only on the official muse.ai pages inside " +
                    "each account tab. This app never sees, stores or sends your " +
                    "password, and each account's session is kept in its own " +
                    "separate storage so accounts never mix.\n\n" +
                    "Tip: check the address shown at the top (muse.ai / " +
                    "auth.muse.ai) before typing any code.")
        },
        SheetItem("Check for updates", "Current v$version · installs in-app, logins kept") {
            Updater.check(activity, manual = true)
        },
        SheetItem("About Multi Sidebar", "Version $version") {
            showInfoSheet(activity, "Multi Sidebar v$version",
                "Every tab is a separate browser with a different Muse " +
                    "account, and every login stays saved after closing the app. " +
                    "Chats, settings and usage inside an account are muse.ai's " +
                    "own screens. Updates install in-app without uninstalling.")
        }
    ))
}

fun toggleAppLock(activity: Activity) {
    val km = activity.getSystemService(Context.KEYGUARD_SERVICE)
        as android.app.KeyguardManager
    when {
        AppLock.enabled(activity) -> {
            AppLock.setEnabled(activity, false)
            Toast.makeText(activity, "App lock off", Toast.LENGTH_SHORT).show()
        }
        !km.isDeviceSecure -> Toast.makeText(activity,
            "Set a phone screen lock (PIN/fingerprint) first, then turn app lock on",
            Toast.LENGTH_LONG).show()
        else -> {
            AppLock.setEnabled(activity, true)
            Toast.makeText(activity, "App lock on", Toast.LENGTH_SHORT).show()
        }
    }
}

/** First-open orientation; also reachable later from menu/settings. */
fun showWelcome(activity: Activity) {
    showInfoSheet(activity, "Welcome to Multi Sidebar",
        "• Every tab at the top is a separate browser with a DIFFERENT " +
            "Muse account.\n\n" +
            "• Sign in once in each tab on the official muse.ai page " +
            "(email/phone + code works best). Closing the app never signs " +
            "you out — reopen and every tab is still logged in, right " +
            "where you left it.\n\n" +
            "• Only muse.ai opens inside this app. Links to other sites " +
            "ask before opening in your normal browser.\n\n" +
            "• Tap ▦ in the toolbar to see all account browsers. " +
            "Long-press a tab to rename, pin or remove it — removing a " +
            "tab deletes only that tab's login.\n\n" +
            "This app never sees your password. Push notifications are " +
            "only in the official Muse app.",
        "Got it") { Store.setWelcomeSeen(activity) }
    // Cancelling the sheet also counts as seen, so it never nags.
    Store.setWelcomeSeen(activity)
}
