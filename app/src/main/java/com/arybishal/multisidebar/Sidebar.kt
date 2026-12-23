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
    Store.lastUrl(ctx, slot)?.let { Uri.parse(it).host } ?: "muse.ai"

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
        addView(label(ctx, "Accounts", 20f, pal(ctx).ink, bold = true))
        addView(label(ctx, "Each tab is a different Muse account", 12f, pal(ctx).sub)
            .apply { setPadding(0, dp(ctx, 3), 0, 0) })
    })
    header.addView(iconButton(ctx, Icon.PLUS, "Add account", Color.WHITE, PURPLE) {
        addAccountDialog(activity, onChanged)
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
        row.addView(avatarView(ctx, acc, 42))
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
        status.addView(statusDot(ctx, isConnected(ctx, acc)))
        status.addView(label(ctx,
            if (active) "  Open now · ${hostOf(ctx, acc.slot)}"
            else if (isConnected(ctx, acc)) "  Login saved · ${hostOf(ctx, acc.slot)}"
            else "  Not signed in yet", 12f, pal(ctx).sub).apply { maxLines = 1 })
        texts.addView(status)
        row.addView(texts)
        row.addView(iconButton(ctx, Icon.EDIT, "Rename ${acc.name}") {
            renameAccountDialog(activity, acc, onChanged)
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
        footer.addView(actionButton(ctx, "All account browsers", false, Icon.GRID) { onOverview() }
            .apply { layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
    }
    footer.addView(actionButton(ctx, "Add account tab", true, Icon.PLUS) {
        addAccountDialog(activity, onChanged)
    }.apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, 10) }
    })
    footer.addView(label(ctx,
        "Long-press a tab to rename, pin or remove. You sign in yourself " +
            "on the official muse.ai page — this app never sees your password.",
        12f, pal(ctx).sub).apply { setPadding(dp(ctx, 4), dp(ctx, 12), dp(ctx, 4), 0) })
    root.addView(footer)
    return root
}

/** All-spaces overview grid. */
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
        addView(label(ctx, "All account browsers", 20f, pal(ctx).ink, bold = true))
        addView(label(ctx, "Tap a card to open — every tab stays logged in", 12f, pal(ctx).sub)
            .apply { setPadding(0, dp(ctx, 3), 0, 0) })
    })
    head.addView(iconButton(ctx, Icon.CLOSE, "Close overview") { dialog.dismiss() })
    root.addView(head)

    val grid = GridLayout(ctx).apply { columnCount = 2; setPadding(0, dp(ctx, 16), 0, 0) }
    val cardW = (ctx.resources.displayMetrics.widthPixels - dp(ctx, 16 * 2 + 12)) / 2
    for (acc in Store.accounts(ctx)) {
        val active = acc.slot == activeSlot
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = if (active) gradient(ctx, 20) else cardBg(ctx, 20)
            elevation = dp(ctx, 2).toFloat()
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
        topRow.addView(avatarView(ctx, acc, 40, inverted = active))
        topRow.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        topRow.addView(iconButton(ctx, Icon.EDIT, "Rename ${acc.name}",
            if (active) Color.WHITE else PURPLE) {
            renameAccountDialog(activity, acc) {
                dialog.dismiss(); onChanged()
                showOverview(activity, activeSlot, onPick, onChanged)
            }
        })
        card.addView(topRow)
        card.addView(label(ctx, acc.name + if (acc.pinned) " · pinned" else "", 15f,
            if (active) Color.WHITE else pal(ctx).ink, medium = true)
            .apply { setPadding(0, dp(ctx, 10), 0, 0); maxLines = 1 })
        val st = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 5), 0, 0)
        }
        st.addView(statusDot(ctx, isConnected(ctx, acc), if (active) Color.WHITE else GREEN))
        st.addView(label(ctx,
            if (active) "  Open now" else if (isConnected(ctx, acc)) "  Login saved" else "  Not signed in",
            12f, if (active) Color.WHITE else pal(ctx).sub))
        card.addView(st)
        val host = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 3), 0, 0)
        }
        host.addView(iconView(ctx, Icon.LOCK, if (active) Color.WHITE else pal(ctx).sub, 13))
        host.addView(label(ctx, "  " + hostOf(ctx, acc.slot), 12f,
            if (active) Color.WHITE else pal(ctx).sub).apply { maxLines = 1 })
        card.addView(host)
        grid.addView(card)
    }
    val addCard = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = rounded(ctx, 20, pal(ctx).card, pal(ctx).line)
        setPadding(dp(ctx, 14), dp(ctx, 22), dp(ctx, 14), dp(ctx, 22))
        layoutParams = GridLayout.LayoutParams().apply {
            width = cardW; height = ViewGroup.LayoutParams.WRAP_CONTENT
            setMargins(0, 0, dp(ctx, 12), dp(ctx, 12))
        }
        pressable(this)
        setOnClickListener {
            addAccountDialog(activity) {
                dialog.dismiss(); onChanged()
                showOverview(activity, activeSlot, onPick, onChanged)
            }
        }
    }
    addCard.addView(iconView(ctx, Icon.PLUS, PURPLE, 26))
    addCard.addView(label(ctx, "Add account", 13f, pal(ctx).ink, medium = true)
        .apply { setPadding(0, dp(ctx, 8), 0, 0) })
    grid.addView(addCard)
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
                    else root.animate().translationY(0f).setDuration(200).start()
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
            .apply { setPadding(0, dp(ctx, 2), 0, 0) })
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
    root.animate().translationY(0f).setDuration(230).start()
}

fun showInfoSheet(activity: Activity, title: String, body: String,
                  button: String = "Got it", onDone: () -> Unit = {}) {
    showSheet(activity, title, body, emptyList(),
        primary = SheetItem(button, icon = Icon.CHECK) { onDone() },
        cancelLabel = "Close")
}

/** Custom input sheet (add / rename) with category picker. */
private fun accountInputSheet(
    activity: Activity, title: String, message: String,
    initialName: String, initialCategory: String, positive: String,
    onSave: (String, String) -> Unit
) {
    val ctx = activity
    var category = initialCategory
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
                    else root.animate().translationY(0f).setDuration(200).start()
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
    if (message.isNotBlank()) root.addView(label(ctx, message, 13f, pal(ctx).sub)
        .apply { setPadding(0, dp(ctx, 4), 0, dp(ctx, 12)) })
    root.addView(sectionLabel(ctx, "Tab name"))
    val input = EditText(ctx).apply {
        setText(initialName); setSelection(text.length)
        setTextColor(pal(ctx).ink); setHintTextColor(pal(ctx).sub); textSize = 15f
        background = rounded(ctx, 16, pal(ctx).bg, pal(ctx).line)
        setPadding(dp(ctx, 14), dp(ctx, 13), dp(ctx, 14), dp(ctx, 13))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        hint = "e.g. Work account"
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(ctx, 8), 0, dp(ctx, 16)) }
    }
    root.addView(input)
    root.addView(sectionLabel(ctx, "Category"))
    val chipRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(ctx, 8), 0, dp(ctx, 18))
    }
    fun renderChips() {
        chipRow.removeAllViews()
        for (c in listOf("Work", "Personal", "Labour")) {
            val sel = category == c
            chipRow.addView(label(ctx, c, 13f, if (sel) Color.WHITE else pal(ctx).sub, bold = sel).apply {
                background = if (sel) gradient(ctx, 999) else rounded(ctx, 999, pal(ctx).lav)
                setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 16), dp(ctx, 9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(ctx, 8) }
                pressable(this)
                setOnClickListener { category = c; renderChips() }
            })
        }
    }
    renderChips()
    root.addView(chipRow)
    val btnRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    btnRow.addView(actionButton(ctx, "Cancel") { dialog.dismiss() }.apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = dp(ctx, 10) }
    })
    btnRow.addView(actionButton(ctx, positive, true, Icon.CHECK) {
        dialog.dismiss(); onSave(input.text.toString().trim(), category)
    }.apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
    root.addView(btnRow)
    dialog.setContentView(root)
    dialog.show()
    dialog.window?.apply {
        setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        setBackgroundDrawableResource(android.R.color.transparent)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    applySheetWindow(dialog.window, root)
    input.requestFocus()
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

fun addAccountDialog(activity: Activity, onChanged: () -> Unit) {
    if (Store.accounts(activity).size >= Store.MAX_ACCOUNTS) {
        Toast.makeText(activity, "Maximum ${Store.MAX_ACCOUNTS} accounts", Toast.LENGTH_SHORT).show()
        return
    }
    accountInputSheet(activity, "Add account tab",
        "Name this tab for its Muse account. It is a separate browser " +
            "space — sign in on the official muse.ai page after opening it, " +
            "and the login stays saved in this tab.",
        "", "Personal", "Add tab") { name, cat ->
        val acc = Store.add(activity, name)
        if (acc != null) {
            Store.setCategory(activity, acc.slot, cat)
            Toast.makeText(activity, "${acc.name} added — tap it to sign in", Toast.LENGTH_SHORT).show()
            onChanged()
        }
    }
}

fun renameAccountDialog(activity: Activity, acc: Account, onChanged: () -> Unit) {
    accountInputSheet(activity, "Rename tab",
        "Renaming never touches this tab's login or session.",
        acc.name, acc.category, "Save") { name, cat ->
        if (name.isNotBlank()) Store.rename(activity, acc.slot, name)
        Store.setCategory(activity, acc.slot, cat)
        Toast.makeText(activity, "Tab renamed", Toast.LENGTH_SHORT).show()
        onChanged()
    }
}

fun accountMenu(activity: Activity, acc: Account, activeSlot: Int, onChanged: () -> Unit) {
    showSheet(activity, acc.name,
        "Separate browser tab · ${hostOf(activity, acc.slot)}",
        listOf(
            SheetItem("Rename tab", "Name and category", Icon.EDIT) {
                renameAccountDialog(activity, acc, onChanged)
            },
            SheetItem(if (acc.pinned) "Unpin tab" else "Pin tab",
                if (acc.pinned) "Pinned tabs stay first" else "Keep this tab first in the strip",
                Icon.PIN) {
                Store.setPinned(activity, acc.slot, !acc.pinned); onChanged()
            },
            SheetItem("Open account", "Open this Muse account browser", Icon.FORWARD) {
                if (acc.slot != activeSlot) openProfile(activity, acc.slot)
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
    Store.remove(activity, acc.slot)
    activity.sendBroadcast(Intent(Store.ACTION_CLEAR_PROFILE).apply {
        setPackage(activity.packageName); putExtra("slot", acc.slot)
    })
    Toast.makeText(activity, "${acc.name} removed", Toast.LENGTH_SHORT).show()
    if (acc.slot == activeSlot && activity is ProfileActivity) activity.clearAndClose()
    else onChanged()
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
        SheetItem("Text size", "Current ${Store.textZoom(activity)}%", Icon.TEXT) {
            val labels = listOf("Smaller · 85%", "Default · 100%", "Larger · 115%", "Extra large · 130%")
            val zooms = listOf(85, 100, 115, 130)
            showSheet(activity, "Text size", "Applies to muse.ai pages",
                labels.mapIndexed { i, l ->
                    SheetItem(l, icon = Icon.TEXT, checked = zooms[i] == Store.textZoom(activity)) {
                        Store.setTextZoom(activity, zooms[i]); onTextZoom(zooms[i])
                    }
                })
        },
        SheetItem("How tabs work", "Each tab = a different Muse account", Icon.GRID) {
            showWelcome(activity)
        },
        SheetItem("Safety & how sign-in works", "Official muse.ai pages only", Icon.SHIELD) {
            showInfoSheet(activity, "Safety",
                "Sign-in happens only on the official muse.ai pages inside " +
                    "each account tab. This app never sees, stores or sends your " +
                    "password, and each account's session is kept in its own " +
                    "separate storage so accounts never mix.\n\n" +
                    "Tip: check the lock pill at the top (muse.ai / " +
                    "auth.muse.ai) before typing any code.")
        },
        SheetItem("Check for updates", "Current v$version · installs in-app, logins kept",
            Icon.DOWNLOAD) {
            Updater.check(activity, manual = true)
        },
        SheetItem("About Multi Sidebar", "Version $version", Icon.INFO) {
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

fun showWelcome(activity: Activity) {
    showSheet(activity, "Welcome to Multi Sidebar",
        "Up to 8 Muse accounts, each in its own browser tab.", listOf(
            SheetItem("Every tab is a different account",
                "Sign in once per tab on the official muse.ai page " +
                    "(email/phone + code works best).", Icon.PEOPLE) {},
            SheetItem("Logins stay saved",
                "Closing the app never signs you out — reopen and every " +
                    "tab is still logged in, right where you left it.", Icon.LOCK) {},
            SheetItem("Only muse.ai opens inside",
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
