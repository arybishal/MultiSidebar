package com.arybishal.multisidebar

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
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

fun openProfile(ctx: Context, slot: Int) {
    Store.setLastSlot(ctx, slot); Store.touch(ctx, slot)
    // Persist reopen (closed=false) before the profile process reads
    // state, so a warm process never sees itself as still closed.
    Store.flushWrites(ctx)
    // Live WebView budget (v3.3.0): this space becomes active; excess
    // warm/closed profile processes are told to release (login kept).
    // Receivers re-check after a delay, so the space being opened and
    // the still-foreground previous space are never killed by mistake.
    try { Store.enforceWarmBudget(ctx, slot) } catch (e: Exception) {}
    val cls = Class.forName("com.arybishal.multisidebar.ProfileActivity$slot")
    // One app, one Recents card (v2.2.2): no NEW_TASK and no separate
    // taskAffinity, so every account browser opens inside the single
    // Multi Sidebar task. Isolation is per-process + WebView data
    // directory, unchanged.
    ctx.startActivity(Intent(ctx, cls).apply {
        // Warm tabs (v2.2.7 smoothness): REORDER_TO_FRONT reuses the
        // existing profile activity/WebView instead of CLEAR_TOP
        // destroying it — switching back does not reload muse.ai.
        // Isolation unchanged: own process + own data directory.
        addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
            Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    })
}

fun hostOf(ctx: Context, slot: Int): String =
    Store.lastUrl(ctx, slot)?.let { Uri.parse(it).host } ?: Store.account(ctx, slot)?.let { UrlPolicy.hostOf(it.url.ifBlank { Store.categoryFor(ctx, it).url }) } ?: "website"

fun isConnected(ctx: Context, acc: Account): Boolean = Store.lastUrl(ctx, acc.slot) != null

/** Drawer: account switcher list, new design. */
fun buildSidebar(
    activity: Activity, activeSlot: Int,
    onPick: (Account) -> Unit, onChanged: () -> Unit,
    onOverview: (() -> Unit)? = null
): View {
    val ctx = activity
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(pal(ctx).bg)
    }
    val header = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 8))
    }
    header.addView(LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        addView(label(ctx, "Spaces", 20f, pal(ctx).ink, bold = true))
        addView(label(ctx, "Each space is an isolated browser", 12f, pal(ctx).sub)
            .apply { setPadding(0, dp(ctx, 3), 0, 0) })
    })
    header.addView(iconButton(ctx, Icon.PLUS, "Add account", Color.WHITE, PURPLE) {
        addAccountDialog(activity, onChanged = onChanged)
    })
    root.addView(header)

    val listBox = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8))
    }
    for (acc in Store.accounts(ctx)) {
        val active = acc.slot == activeSlot
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = if (active) rounded(ctx, 18, pal(ctx).card, PURPLE) else rounded(ctx, 18, pal(ctx).card, pal(ctx).line)
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 8), dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(ctx, 2), 0, dp(ctx, 2)) }
            pressable(this)
            setOnClickListener { haptic(this); onPick(acc) }
            setOnLongClickListener { accountMenu(activity, acc, activeSlot, onChanged); true }
        }
        row.addView(faviconTile(ctx, Store.categoryFor(ctx, acc), 42))
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(ctx, 12), 0, 0, 0)
        }
        texts.addView(label(ctx, acc.name + if (acc.pinned) " · pinned" else "", 15f, pal(ctx).ink, medium = true)
            .apply { maxLines = 1 })
        val status = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 3), 0, 0)
        }
        status.addView(statusDot(ctx, acc.lastActive > 0))
        status.addView(label(ctx,
            if (active) "  Open now · ${Store.categoryFor(ctx, acc).name}"
            else if (acc.closed) "  Closed · login kept · tap to reopen"
            else "  ${Store.categoryFor(ctx, acc).name} · " +
                if (acc.lastActive == 0L) "Not opened yet" else relTimeLabel(acc.lastActive), 12f, pal(ctx).sub).apply { maxLines = 1 })
        texts.addView(status)
        row.addView(texts)
        row.addView(iconButton(ctx, Icon.EDIT, "Rename ${acc.name}") {
            renameTabDialog(activity, acc, onChanged)
        })
        listBox.addView(row)
    }
    root.addView(ScrollView(ctx).apply {
        addView(listBox); isVerticalScrollBarEnabled = false
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    })
    root.addView(divider(ctx))
    val footer = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 16))
    }
    if (onOverview != null) {
        footer.addView(actionButton(ctx, "Switch space", false, Icon.GRID) { onOverview() }
            .apply { layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
    }
    footer.addView(actionButton(ctx, "Add space", true, Icon.PLUS) {
        addAccountDialog(activity, onChanged = onChanged)
    }.apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, 10) }
    })
    footer.addView(label(ctx,
        "Tap + for a new tab, X on a tab closes it without logout. " +
            "Long-press a space to rename, pin or remove. You sign in yourself " +
            "on the official website — this app never sees your password.",
        12f, pal(ctx).sub).apply { setPadding(dp(ctx, 4), dp(ctx, 12), dp(ctx, 4), 0) })
    root.addView(footer)
    return root
}

/** Switch-space sheet: search + 2-col space grid (mockup v3). */
fun showOverview(
    activity: Activity, activeSlot: Int,
    onPick: (Account) -> Unit, onChanged: () -> Unit
) {
    val ctx = activity
    val dialog = Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar)
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(pal(ctx).bg)
        setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
    }
    val head = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    }
    head.addView(LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        addView(label(ctx, "Switch space", 20f, pal(ctx).ink, bold = true))
        addView(label(ctx, "Isolated login in every space. Dot = recently opened.",
            12f, pal(ctx).sub).apply { setPadding(0, dp(ctx, 3), 0, 0) })
    })
    head.addView(iconButton(ctx, Icon.CLOSE, "Close switch space") { dialog.dismiss() })
    root.addView(head)
    val grid = GridLayout(ctx).apply { columnCount = 2; setPadding(0, dp(ctx, 14), 0, 0) }
    fun render(q: String) {
        grid.removeAllViews()
        val cardW = (ctx.resources.displayMetrics.widthPixels - dp(ctx, 16 * 2 + 12)) / 2
        val shown = Store.accounts(ctx).filter {
            q.isBlank() || it.name.contains(q, true) ||
                Store.categoryFor(ctx, it).name.contains(q, true)
        }
        for (acc in shown) {
            val active = acc.slot == activeSlot
            val cat = Store.categoryFor(ctx, acc)
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = if (active) rounded(ctx, 16, Color.parseColor("#ECECFB"), PURPLE)
                             else cardBg(ctx, 16)
                elevation = dp(ctx, 1).toFloat()
                setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 14))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = cardW; height = ViewGroup.LayoutParams.WRAP_CONTENT
                    setMargins(0, 0, dp(ctx, 12), dp(ctx, 12))
                }
                pressable(this)
                setOnClickListener { dialog.dismiss(); onPick(acc) }
                setOnLongClickListener {
                    accountMenu(activity, acc, activeSlot) {
                        dialog.dismiss(); onChanged()
                        showOverview(activity, activeSlot, onPick, onChanged)
                    }; true
                }
            }
            val topRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(faviconTile(ctx, cat, 40))
            topRow.addView(View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            topRow.addView(statusDot(ctx, acc.lastActive > 0))
            card.addView(topRow)
            card.addView(label(ctx, acc.name + if (acc.pinned) " · pinned" else "",
                15f, pal(ctx).ink, medium = true)
                .apply { setPadding(0, dp(ctx, 10), 0, 0); maxLines = 1 })
            card.addView(label(ctx,
                if (active) cat.name + " · Open now"
                else if (acc.closed) "Closed · login kept"
                else cat.name + " · " + relTimeLabel(acc.lastActive),
                12f, pal(ctx).sub).apply { setPadding(0, dp(ctx, 3), 0, 0); maxLines = 1 })
            grid.addView(card)
        }
        if (shown.isEmpty()) grid.addView(label(ctx, "No spaces match.",
            13f, pal(ctx).sub))
    }
    root.addView(EditText(ctx).apply {
        hint = "Search spaces..."; textSize = 14f; maxLines = 1
        setTextColor(pal(ctx).ink); setHintTextColor(pal(ctx).sub)
        background = rounded(ctx, 999, pal(ctx).card, pal(ctx).line)
        setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, 12) }
        val debounce = android.os.Handler(android.os.Looper.getMainLooper())
        var searchGen = 0
        addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {
                val q = e?.toString()?.trim() ?: ""
                val gen = ++searchGen
                debounce.postDelayed({
                    if (gen == searchGen) render(q) // stale search cancelled
                }, 120) }
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        })
    })
    render("")
    root.addView(ScrollView(ctx).apply { addView(grid); isVerticalScrollBarEnabled = false })
    dialog.setContentView(root)
    dialog.show()
    dialog.window?.setLayout(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    applyFullscreenWindow(dialog.window, root, pal(ctx).bg)
    fadeIn(root)
}

// ---- Bottom sheets ----
data class SheetItem(val title: String, val sub: String = "",
                     val icon: Icon? = null, val checked: Boolean? = null,
                     val danger: Boolean = false, val action: () -> Unit)

/** ScrollView capped at a fraction of screen height, so long sheet
 *  content scrolls instead of pushing the action buttons off screen
 *  (v2.2.3 updater bug: What's-new text hid Download & install). */
class MaxHeightScrollView(ctx: Context, private val maxFraction: Float = 0.58f) :
    ScrollView(ctx) {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val maxH = (resources.displayMetrics.heightPixels * maxFraction).toInt()
        super.onMeasure(widthSpec,
            MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
    }
}

/** Bottom sheet: fixed header, scrollable body (subtitle + items,
 *  height-capped), STICKY bottom action bar that is always visible —
 *  primary gradient button (when given) + Cancel/Later. Long content
 *  can never push the actions off screen. */
fun showSheet(activity: Activity, title: String, subtitle: String, items: List<SheetItem>,
              primary: SheetItem? = null, cancelLabel: String = "Cancel") {
    val ctx = activity
    val dialog = Dialog(activity)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadii = floatArrayOf(
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(),
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(), 0f, 0f, 0f, 0f)
            setColor(pal(ctx).card)
        }
        setPadding(dp(ctx, 20), dp(ctx, 10), dp(ctx, 20), dp(ctx, 16))
    }
    root.addView(View(ctx).apply {
        background = rounded(ctx, 3, pal(ctx).line)
        var startY = 0f
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { startY = ev.rawY; true }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = (ev.rawY - startY).coerceAtLeast(0f)
                    root.translationY = dy; true
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> {
                    if (root.translationY > dp(ctx, 90)) dialog.dismiss()
                    else root.animate().translationY(0f).setDuration(animMs(ctx, 220)).start()
                    true
                }
                else -> false
            }
        }
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; setMargins(0, 0, 0, dp(ctx, 14))
        }
    })
    root.addView(label(ctx, title, 17f, pal(ctx).ink, bold = true))
    // Body scrolls (subtitle + items); header and actions stay fixed.
    val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    if (subtitle.isNotBlank()) list.addView(label(ctx, subtitle, 13f, pal(ctx).sub)
        .apply { setPadding(0, dp(ctx, 4), 0, dp(ctx, 6)) })
    for ((idx, item) in items.withIndex()) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 2), dp(ctx, 12), dp(ctx, 2), dp(ctx, 12))
            minimumHeight = dp(ctx, 52)
            pressable(this)
            setOnClickListener { haptic(this); dialog.dismiss(); item.action() }
        }
        if (item.icon != null) {
            row.addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(PASTELS[idx.mod(PASTELS.size)]) }
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40))
                addView(iconView(ctx, item.icon, if (item.danger) Color.parseColor("#D64545") else PASTEL_INKS[idx.mod(PASTEL_INKS.size)], 20))
            })
        }
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (item.icon != null) setPadding(dp(ctx, 12), 0, 0, 0)
        }
        texts.addView(label(ctx, item.title, 15f, if (item.danger) Color.parseColor("#D64545") else pal(ctx).ink, medium = true))
        if (item.sub.isNotBlank()) texts.addView(label(ctx, item.sub, 12f, pal(ctx).sub)
            .apply { setPadding(0, dp(ctx, 2), 0, 0); maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END })
        row.addView(texts)
        if (item.checked != null) {
            if (item.checked) row.addView(iconView(ctx, Icon.CHECK, PURPLE, 20))
        } else {
            row.addView(iconView(ctx, Icon.CHEVRON, Color.parseColor("#BDBDBD"), 18))
        }
        list.addView(row)
        if (idx < items.size - 1) list.addView(divider(ctx))
    }
    root.addView(MaxHeightScrollView(ctx).apply {
        addView(list); isVerticalScrollBarEnabled = true
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    })
    // Sticky action bar: always visible above the gesture area
    // (applySheetWindow adds the bottom inset padding to root).
    if (primary != null) {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 14) }
        }
        bar.addView(actionButton(ctx, cancelLabel) { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(ctx, 10) }
        })
        bar.addView(actionButton(ctx, primary.title, true, primary.icon) {
            dialog.dismiss(); primary.action()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f)
        })
        root.addView(bar)
    } else {
        root.addView(actionButton(ctx, cancelLabel) { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 12) }
        })
    }
    dialog.setContentView(root)
    dialog.show()
    dialog.window?.apply {
        setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        setBackgroundDrawableResource(android.R.color.transparent)
    }
    applySheetWindow(dialog.window, root)
    root.translationY = dp(ctx, 60).toFloat()
    root.animate().translationY(0f).setDuration(animMs(ctx, 240)).start()
}

fun showInfoSheet(activity: Activity, title: String, body: String,
                  button: String = "Got it", onDone: () -> Unit = {}) {
    showSheet(activity, title, body, emptyList(),
        primary = SheetItem(button, icon = Icon.CHECK) { onDone() },
        cancelLabel = "Close")
}

/** v3.2.3 (Boss): a category's name + URL are entered ONCE, on the
 *  category. Inside a category, + creates a new isolated space/tab
 *  that opens only that category URL — no manual URL is asked again.
 *  The tab can be renamed; its login is separate (own slot/gen =
 *  own WebView data directory, so sessions never mix). */

private fun sheetShell(activity: Activity, title: String,
                       message: String): Pair<Dialog, LinearLayout> {
    val ctx = activity
    val dialog = Dialog(activity)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadii = floatArrayOf(
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(),
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(), 0f, 0f, 0f, 0f)
            setColor(pal(ctx).card)
        }
        setPadding(dp(ctx, 20), dp(ctx, 10), dp(ctx, 20), dp(ctx, 16))
    }
    root.addView(label(ctx, title, 17f, pal(ctx).ink, bold = true))
    if (message.isNotBlank()) root.addView(label(ctx, message, 13f, pal(ctx).sub)
        .apply { setPadding(0, dp(ctx, 4), 0, dp(ctx, 12)) })
    return dialog to root
}

private fun sheetField(ctx: Context, hint: String, initial: String,
                       uri: Boolean = false) = EditText(ctx).apply {
    setText(initial); setSelection(text.length)
    setTextColor(pal(ctx).ink); setHintTextColor(pal(ctx).sub); textSize = 15f
    background = rounded(ctx, 16, pal(ctx).bg, pal(ctx).line)
    setPadding(dp(ctx, 14), dp(ctx, 13), dp(ctx, 14), dp(ctx, 13))
    inputType = InputType.TYPE_CLASS_TEXT or
        if (uri) InputType.TYPE_TEXT_VARIATION_URI
        else InputType.TYPE_TEXT_FLAG_CAP_WORDS
    this.hint = hint; maxLines = 1
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { setMargins(0, dp(ctx, 8), 0, dp(ctx, 14)) }
}

private fun sheetChip(ctx: Context, text: String, sel: Boolean,
                      click: () -> Unit) =
    label(ctx, text, 13f, if (sel) Color.WHITE else pal(ctx).sub, bold = sel).apply {
        background = if (sel) gradient(ctx, 999) else rounded(ctx, 999, pal(ctx).lav)
        setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 16), dp(ctx, 9))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(ctx, 8) }
        pressable(this); setOnClickListener { click() }
    }

/** Locked website row: shows the category URL, never editable here. */
private fun lockedSiteRow(ctx: Context, cat: Category): View {
    val row = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = rounded(ctx, 16, pal(ctx).lav)
        setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(ctx, 8), 0, dp(ctx, 14)) }
    }
    row.addView(faviconTile(ctx, cat, 40))
    val t = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        setPadding(dp(ctx, 12), 0, dp(ctx, 4), 0)
    }
    t.addView(label(ctx, cat.name, 15f, pal(ctx).ink, medium = true)
        .apply { maxLines = 1 })
    t.addView(label(ctx, cat.url, 12f, pal(ctx).sub).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(ctx, 2), 0, 0)
    })
    row.addView(t)
    row.addView(iconView(ctx, Icon.LOCK, pal(ctx).sub, 18))
    return row
}

private fun viewChips(ctx: Context, get: () -> String,
                      set: (String) -> Unit): View {
    val row = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(ctx, 8), 0, dp(ctx, 18))
    }
    fun render() {
        row.removeAllViews()
        row.addView(sheetChip(ctx, "Mobile view", get() == "Mobile") {
            set("Mobile"); render() })
        row.addView(sheetChip(ctx, "PC view", get() == "PC") {
            set("PC"); render() })
    }
    render(); return row
}

private fun sheetActions(ctx: Context, dialog: Dialog, positive: String,
                         onPositive: () -> Boolean): View {
    val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    row.addView(actionButton(ctx, "Cancel") { dialog.dismiss() }.apply {
        layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = dp(ctx, 10) }
    })
    row.addView(actionButton(ctx, positive, true, Icon.CHECK) {
        if (onPositive()) dialog.dismiss()
    }.apply {
        layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
    return row
}

private fun showSheetDialog(activity: Activity, dialog: Dialog, root: View) {
    dialog.setContentView(MaxHeightScrollView(activity, 0.92f).apply { addView(root) })
    dialog.show()
    dialog.window?.apply {
        setLayout(WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        setBackgroundDrawableResource(android.R.color.transparent)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    applySheetWindow(dialog.window, root)
}

/** Unique default tab name inside a category, e.g. "Facebook 2". */
private fun defaultTabName(activity: Activity, cat: Category): String {
    val taken = Store.accounts(activity).map { it.name.lowercase() }.toSet()
    var n = Store.spacesIn(activity, cat.id).size + 1
    while ("${cat.name} $n".lowercase() in taken) n++
    return "${cat.name} $n"
}

/** Create the isolated space: new slot + bumped gen = separate
 *  WebView storage/login. URL is the category URL, only. */
private fun createSpace(activity: Activity, cat: Category, name: String,
                        viewMode: String, onChanged: () -> Unit): Boolean {
    val acc = Store.add(activity, name.ifBlank { defaultTabName(activity, cat) },
        cat.id, cat.url, viewMode)
    if (acc == null) {
        Toast.makeText(activity, "Maximum ${Store.MAX_ACCOUNTS} spaces",
            Toast.LENGTH_SHORT).show(); return false
    }
    Store.setAccountSite(activity, acc.slot, cat, cat.url, viewMode)
    Toast.makeText(activity,
        "${acc.name} created in ${cat.name} — tap it to sign in separately",
        Toast.LENGTH_SHORT).show()
    onChanged(); return true
}

private fun maxSpacesToast(activity: Activity): Boolean {
    if (Store.accounts(activity).size < Store.MAX_ACCOUNTS) return false
    Toast.makeText(activity, "Maximum ${Store.MAX_ACCOUNTS} spaces",
        Toast.LENGTH_SHORT).show(); return true
}

/** Inside a category: + asks only the tab name (and view). The
 *  website is locked to the category URL entered once. */
fun addSpaceInCategoryDialog(activity: Activity, cat: Category,
                             onChanged: () -> Unit) {
    if (maxSpacesToast(activity)) return
    val ctx = activity
    var viewMode = "Mobile"
    val (dialog, root) = sheetShell(activity, "New space in ${cat.name}",
        "Opens ${UrlPolicy.hostOf(cat.url) ?: cat.url} only — the URL " +
            "is set once on the category, so it is not asked again. " +
            "This tab has its own separate login.")
    root.addView(sectionLabel(ctx, "Website (from category)"))
    root.addView(lockedSiteRow(ctx, cat))
    root.addView(sectionLabel(ctx, "Tab name"))
    val nameInput = sheetField(ctx, "e.g. Work, Personal, Page 2",
        defaultTabName(activity, cat))
    root.addView(nameInput)
    root.addView(sectionLabel(ctx, "View for this tab"))
    root.addView(viewChips(ctx, { viewMode }, { viewMode = it }))
    root.addView(sheetActions(ctx, dialog, "Create space") {
        createSpace(activity, cat, nameInput.text.toString().trim(),
            viewMode, onChanged)
    })
    showSheetDialog(activity, dialog, root)
    nameInput.requestFocus()
}

/** Global + (no category context): pick an existing category — its
 *  URL is reused, not re-typed — or create a category once with
 *  name + URL, then name the tab. No per-account URL anywhere. */
fun addAccountDialog(activity: Activity, presetCat: Category? = null,
                     onChanged: () -> Unit) {
    if (presetCat != null) {
        addSpaceInCategoryDialog(activity, presetCat, onChanged); return
    }
    if (maxSpacesToast(activity)) return
    val ctx = activity
    val cats = Store.categories(activity)
    var selectedCatId: String? = cats.firstOrNull()?.id // null = new category
    var viewMode = "Mobile"
    val (dialog, root) = sheetShell(activity, "Add space",
        "The website is set once on its category. Pick a category to " +
            "reuse its URL, or create a new category with name + URL. " +
            "Each tab then gets its own separate login.")
    root.addView(sectionLabel(ctx, "Category (website)"))
    val chipRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(ctx, 8), 0, dp(ctx, 6))
    }
    val detailBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    val newCatName = sheetField(ctx, "Category name, e.g. Facebook", "")
    val newCatUrl = sheetField(ctx, "Website URL, e.g. facebook.com", "", uri = true)
    fun renderCategory() {
        chipRow.removeAllViews()
        for (c in cats) chipRow.addView(sheetChip(ctx, c.name,
            selectedCatId == c.id) { selectedCatId = c.id; renderCategory() })
        chipRow.addView(sheetChip(ctx, "+ New category", selectedCatId == null) {
            selectedCatId = null; renderCategory() })
        detailBox.removeAllViews()
        val sel = cats.firstOrNull { it.id == selectedCatId }
        if (sel != null) {
            detailBox.addView(lockedSiteRow(ctx, sel))
        } else {
            detailBox.addView(sectionLabel(ctx, "New category name"))
            detailBox.addView(newCatName)
            detailBox.addView(sectionLabel(ctx, "Website URL (entered once)"))
            detailBox.addView(newCatUrl)
        }
    }
    renderCategory()
    root.addView(android.widget.HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false; addView(chipRow)
    })
    root.addView(detailBox)
    root.addView(sectionLabel(ctx, "Tab name"))
    val nameInput = sheetField(ctx, "e.g. Work, Personal, Page 2", "")
    root.addView(nameInput)
    root.addView(sectionLabel(ctx, "View for this tab"))
    root.addView(viewChips(ctx, { viewMode }, { viewMode = it }))
    root.addView(sheetActions(ctx, dialog, "Create space") {
        val sel = cats.firstOrNull { it.id == selectedCatId }
        val cat: Category? = if (sel != null) sel else {
            val url = Store.normalizeUrl(newCatUrl.text.toString())
            if (url == null) {
                Toast.makeText(ctx,
                    "Enter the category website URL once, e.g. facebook.com",
                    Toast.LENGTH_LONG).show()
                newCatUrl.requestFocus(); null
            } else {
                // Same website already a category? Reuse it — URL once.
                val host = UrlPolicy.hostOf(url)
                cats.firstOrNull {
                    val d = UrlPolicy.domainOf(it.url)
                    d != null && host != null && (host == d || host.endsWith(".$d"))
                } ?: Store.addCategory(activity,
                    newCatName.text.toString().trim()
                        .ifBlank { host ?: "Category" },
                    url, "Login-friendly")
            }
        }
        if (cat == null) false
        else createSpace(activity, cat, nameInput.text.toString().trim(),
            viewMode, onChanged)
    })
    showSheetDialog(activity, dialog, root)
    nameInput.requestFocus()
}

/** Rename a tab only — website, category and login untouched. */
fun renameTabDialog(activity: Activity, acc: Account, onChanged: () -> Unit) {
    val ctx = activity
    val cat = Store.categoryFor(activity, acc)
    val (dialog, root) = sheetShell(activity, "Rename tab",
        "Only the tab name changes. It still opens " +
            "${UrlPolicy.hostOf(acc.url.ifBlank { cat.url }) ?: cat.url} " +
            "with its own separate login.")
    root.addView(lockedSiteRow(ctx, cat))
    root.addView(sectionLabel(ctx, "Tab name"))
    val nameInput = sheetField(ctx, "Tab name", acc.name)
    root.addView(nameInput)
    root.addView(sheetActions(ctx, dialog, "Rename") {
        val name = nameInput.text.toString().trim()
        if (name.isBlank()) {
            Toast.makeText(ctx, "Enter a tab name", Toast.LENGTH_SHORT).show()
            false
        } else {
            Store.rename(activity, acc.slot, name)
            Toast.makeText(ctx, "Tab renamed to $name",
                Toast.LENGTH_SHORT).show()
            onChanged(); true
        }
    })
    showSheetDialog(activity, dialog, root)
    nameInput.requestFocus()
}

/** Edit a tab: name + view only. The website belongs to the
 *  category (entered once there); login/session never touched.
 *  Legacy tabs keep their own stored URL. */
fun renameAccountDialog(activity: Activity, acc: Account, onChanged: () -> Unit) {
    val ctx = activity
    val cat = Store.categoryFor(activity, acc)
    var viewMode = acc.viewMode
    val (dialog, root) = sheetShell(activity, "Edit tab",
        "Name and view only. The website is set once on the " +
            "${cat.name} category — edit the category to change it. " +
            "This tab's login is never touched.")
    root.addView(sectionLabel(ctx, "Website (from category)"))
    root.addView(lockedSiteRow(ctx, cat))
    root.addView(sectionLabel(ctx, "Tab name"))
    val nameInput = sheetField(ctx, "Tab name", acc.name)
    root.addView(nameInput)
    root.addView(sectionLabel(ctx, "View for this tab"))
    root.addView(viewChips(ctx, { viewMode }, { viewMode = it }))
    root.addView(sheetActions(ctx, dialog, "Save") {
        val name = nameInput.text.toString().trim()
        if (name.isNotBlank()) Store.rename(activity, acc.slot, name)
        Store.setViewMode(activity, acc.slot, viewMode)
        Toast.makeText(ctx, "Tab saved", Toast.LENGTH_SHORT).show()
        onChanged(); true
    })
    showSheetDialog(activity, dialog, root)
    nameInput.requestFocus()
}

/** Password sheet for encrypted full backup (v2.2.7). Password is
 *  passed to the callback only — never stored or logged. */
fun backupPasswordSheet(activity: Activity, title: String, message: String,
                        confirm: Boolean, positive: String,
                        onPassword: (CharArray) -> Unit) {
    val ctx = activity
    val dialog = Dialog(activity)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadii = floatArrayOf(
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(),
                dp(ctx, 24).toFloat(), dp(ctx, 24).toFloat(), 0f, 0f, 0f, 0f)
            setColor(pal(ctx).card)
        }
        setPadding(dp(ctx, 20), dp(ctx, 18), dp(ctx, 20), dp(ctx, 16))
    }
    root.addView(label(ctx, title, 17f, pal(ctx).ink, bold = true))
    root.addView(label(ctx, message, 13f, pal(ctx).sub)
        .apply { setPadding(0, dp(ctx, 6), 0, dp(ctx, 12)) })
    fun pwField(hint: String) = EditText(ctx).apply {
        setTextColor(pal(ctx).ink); setHintTextColor(pal(ctx).sub)
        textSize = 15f; this.hint = hint
        background = rounded(ctx, 16, pal(ctx).bg, pal(ctx).line)
        setPadding(dp(ctx, 14), dp(ctx, 13), dp(ctx, 14), dp(ctx, 13))
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_PASSWORD
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(ctx, 6), 0, dp(ctx, 6)) }
    }
    val first = pwField("Backup password (min 6 characters)")
    root.addView(first)
    val second = if (confirm) pwField("Type password again").also {
        root.addView(it)
    } else null
    val btnRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(ctx, 10), 0, 0)
    }
    btnRow.addView(actionButton(ctx, "Cancel") { dialog.dismiss() }.apply {
        layoutParams = LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = dp(ctx, 10) }
    })
    btnRow.addView(actionButton(ctx, positive, true, Icon.CHECK) {
        val pw = first.text.toString()
        when {
            pw.length < 6 -> Toast.makeText(ctx,
                "Password must be at least 6 characters",
                Toast.LENGTH_LONG).show()
            second != null && second.text.toString() != pw ->
                Toast.makeText(ctx, "Passwords do not match",
                    Toast.LENGTH_LONG).show()
            else -> { dialog.dismiss(); onPassword(pw.toCharArray()) }
        }
    }.apply {
        layoutParams = LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
    root.addView(btnRow)
    dialog.setContentView(root)
    dialog.show()
    dialog.window?.apply {
        setLayout(WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        setBackgroundDrawableResource(android.R.color.transparent)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    applySheetWindow(dialog.window, root)
    first.requestFocus()
}

/** Per-account Mobile/PC view picker (persisted on the account only). */
fun viewModeDialog(activity: Activity, acc: Account, onChanged: () -> Unit) {
    showSheet(activity, "View · ${acc.name}",
        "Applies to this account only. PC view uses a desktop browser " +
            "identity and wide layout; Mobile view uses the phone layout.",
        listOf(
            SheetItem("Mobile view", "Phone layout for this account",
                Icon.PHONE, checked = acc.viewMode != "PC") {
                Store.setViewMode(activity, acc.slot, "Mobile"); onChanged()
            },
            SheetItem("PC view", "Desktop layout for this account",
                Icon.MONITOR, checked = acc.viewMode == "PC") {
                Store.setViewMode(activity, acc.slot, "PC"); onChanged()
            }))
}

fun accountMenu(activity: Activity, acc: Account, activeSlot: Int, onChanged: () -> Unit) {
    showSheet(activity, acc.name,
        "Separate browser tab · ${hostOf(activity, acc.slot)}",
        listOf(
            SheetItem("Rename tab", "Name only — login untouched", Icon.EDIT) {
                renameTabDialog(activity, acc, onChanged)
            },
            SheetItem("Edit tab", "Name and view — website from category", Icon.GEAR) {
                renameAccountDialog(activity, acc, onChanged)
            },
            SheetItem(if (acc.pinned) "Unpin tab" else "Pin tab",
                if (acc.pinned) "Pinned tabs stay first" else "Keep this tab first in the strip",
                Icon.PIN) {
                Store.setPinned(activity, acc.slot, !acc.pinned); onChanged()
            },
            SheetItem("View: ${acc.viewMode} view",
                "Mobile or PC view for this account only", if (acc.viewMode == "PC") Icon.MONITOR else Icon.PHONE) {
                viewModeDialog(activity, acc, onChanged)
            },
            SheetItem("Open account", "Opens ${UrlPolicy.hostOf(acc.url.ifBlank { Store.categoryFor(activity, acc).url }) ?: "its website"}", Icon.FORWARD) {
                if (acc.slot != activeSlot) openProfile(activity, acc.slot)
            },
            if (acc.closed)
                SheetItem("Reopen tab", "Login kept — opens where you left it", Icon.FORWARD) {
                    Store.setClosed(activity, acc.slot, false)
                    if (acc.slot != activeSlot) openProfile(activity, acc.slot)
                    else onChanged()
                }
            else
                SheetItem("Close tab", "Closes the space only — no logout, login kept", Icon.CLOSE) {
                    if (acc.slot == activeSlot && activity is ProfileActivity)
                        activity.closeSpace(acc)
                    else {
                        Store.setClosed(activity, acc.slot, true)
                        // Closed spaces release WebView/process, login kept.
                        Store.enforceWarmBudget(activity,
                            if (activeSlot > 0) activeSlot else null)
                        Toast.makeText(activity,
                            "${acc.name} closed — login kept",
                            Toast.LENGTH_SHORT).show()
                        onChanged()
                    }
                },
            SheetItem("Remove account",
                "Deletes only this tab's saved login and browsing data",
                Icon.TRASH, danger = true) {
                showSheet(activity, "Remove ${acc.name}?",
                    "This signs this account out in this app and deletes only " +
                        "this tab's saved session and browsing data. " +
                        "Other account tabs are not touched.",
                    listOf(SheetItem("Remove this account", "Only this tab's login is cleared",
                        Icon.TRASH, danger = true) {
                        removeAccount(activity, acc, activeSlot, onChanged)
                    }))
            }
        ))
}

fun removeAccount(activity: Activity, acc: Account, activeSlot: Int, onChanged: () -> Unit) {
    Snapshot.delete(activity, acc.slot, acc.gen)
    Store.remove(activity, acc.slot)
    activity.sendBroadcast(Intent(Store.ACTION_CLEAR_PROFILE).apply {
        setPackage(activity.packageName); putExtra("slot", acc.slot)
    })
    Toast.makeText(activity, "${acc.name} removed", Toast.LENGTH_SHORT).show()
    if (acc.slot == activeSlot && activity is ProfileActivity) activity.clearAndClose()
    else onChanged()
}

/** Memory mode picker (v3.3.0): Low / Balanced (default) / Performance. */
fun memoryModeSheet(activity: Activity, foregroundSlot: Int? = null,
                    onChanged: () -> Unit = {}) {
    val current = Store.memoryMode(activity)
    val modes = listOf(
        Triple("Low", "Only the open space stays alive. Least memory, " +
            "spaces reload when reopened (login kept).", Icon.BOLT),
        Triple("Balanced", "Open space + 1 warm space. Recommended.",
            Icon.GRID),
        Triple("Performance", "Open space + 2 warm spaces. Fastest " +
            "switching, uses more memory.", Icon.STAR))
    showSheet(activity, "Memory mode",
        "Closed spaces always free their memory. Logins are never " +
            "cleared by freeing a space.",
        modes.map { (mode, sub, icon) ->
            SheetItem(mode, sub, icon, checked = mode == current) {
                Store.setMemoryMode(activity, mode, foregroundSlot)
                Toast.makeText(activity, "Memory mode: $mode",
                    Toast.LENGTH_SHORT).show()
                onChanged()
            }
        })
}

fun showSettings(
    activity: Activity,
    onTextZoom: (Int) -> Unit = {}
) {
    val version = Updater.currentVersion(activity)
    val lockOn = AppLock.enabled(activity)
    showSheet(activity, "Settings", "Multi Sidebar v$version", listOf(
        SheetItem("App lock: " + if (lockOn) "ON" else "OFF",
            "Phone PIN / fingerprint before opening accounts", Icon.LOCK) {
            toggleAppLock(activity); showSettings(activity, onTextZoom)
        },
        SheetItem("Memory mode: ${Store.memoryMode(activity)}",
            "How many spaces stay warm in memory", Icon.MEMORY) {
            memoryModeSheet(activity,
                (activity as? ProfileActivity)?.slot) {
                showSettings(activity, onTextZoom) }
        },
        SheetItem("Text size", "Current ${Store.textZoom(activity)}%", Icon.TEXT) {
            val labels = listOf("Smaller · 85%", "Default · 100%", "Larger · 115%", "Extra large · 130%")
            val zooms = listOf(85, 100, 115, 130)
            showSheet(activity, "Text size", "Applies to account pages",
                labels.mapIndexed { i, l ->
                    SheetItem(l, icon = Icon.TEXT, checked = zooms[i] == Store.textZoom(activity)) {
                        Store.setTextZoom(activity, zooms[i]); onTextZoom(zooms[i])
                    }
                })
        },
        SheetItem("How tabs work", "Each account = its own website browser", Icon.GRID) {
            showWelcome(activity)
        },
        SheetItem("Safety & how sign-in works", "Official website pages only", Icon.SHIELD) {
            showInfoSheet(activity, "Safety",
                "Sign-in happens only on the official website pages inside " +
                    "each account tab. This app never sees, stores or sends your " +
                    "password, and each account's session is kept in its own " +
                    "separate storage so accounts never mix. No script runs " +
                    "for browsing or tracking. A small download helper " +
                    "keeps generated-media files (video/photo/audio) " +
                    "available until you save them, and the download " +
                    "saver runs when you tap a download, saving to " +
                    "Downloads/MultiSidebar.\n\n" +
                    "Tip: check the lock pill at the top (muse.ai / " +
                    "auth.muse.ai) before typing any code.")
        },
        SheetItem("Check for updates", "Current v$version · installs in-app, logins kept",
            Icon.DOWNLOAD) {
            Updater.check(activity, manual = true)
        },
        SheetItem("About Multi Sidebar", "Version $version", Icon.INFO) {
            showInfoSheet(activity, "Multi Sidebar v$version",
                "Every tab is a separate browser with a its own website " +
                    "account, and every login stays saved after closing the app. " +
                    "Chats, settings and usage inside an account are that website's " +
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

fun showWelcome(activity: Activity) {
    showSheet(activity, "Welcome to Multi Sidebar",
        "Up to 12 accounts, any website, each isolated.", listOf(
            SheetItem("Every tab is a different account",
                "Sign in once per tab on the official website page " +
                    "(email/phone + code works best).", Icon.PEOPLE) {},
            SheetItem("Logins stay saved",
                "Closing the app or tapping X on a tab never signs you " +
                    "out — reopen the space and it is still logged in, " +
                    "right where you left it. + adds a new tab.", Icon.LOCK) {},
            SheetItem("Only its URL opens inside",
                "Links to other sites ask before opening in your normal browser.",
                Icon.SHIELD) {},
            SheetItem("Rename any tab",
                "Use the pencil on a card, or long-press a tab. Removing a " +
                    "tab deletes only that tab's login.", Icon.EDIT) {},
            SheetItem("Got it", "This app never sees your password", Icon.CHECK) {
                Store.setWelcomeSeen(activity)
            }
        ))
    Store.setWelcomeSeen(activity)
}
