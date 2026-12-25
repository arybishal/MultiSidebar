package com.arybishal.multisidebar

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

// ---- Design system v3.2 redesign (Boss-approved mockup v3) ----
// Warm white #FAFAF8, ink #17181C, solid indigo #5B5BD6 accent.
// No gradients anywhere; category colours only as small dots/tiles.
val INK: Int = Color.parseColor("#17181C")
val INK2: Int = Color.parseColor("#2B2C31")
val GRAY: Int = Color.parseColor("#64676E")
val FAINT: Int = Color.parseColor("#ECECFB")
val BORDER: Int = Color.parseColor("#ECECE8")
val HAIRLINE: Int = Color.parseColor("#ECECE8")
val LAV_BG: Int = Color.parseColor("#FAFAF8")
val PURPLE: Int = Color.parseColor("#5B5BD6") // solid indigo primary
val BLUE: Int = Color.parseColor("#5B5BD6")
val GREEN: Int = Color.parseColor("#1F9D66")
val GREEN_BG: Int = Color.parseColor("#E2F4EA")
val PASTELS = intArrayOf(
    Color.parseColor("#ECECFB"), Color.parseColor("#E8EEF9"),
    Color.parseColor("#E2F4EA"), Color.parseColor("#F9E8EC"),
    Color.parseColor("#F7EEDD"), Color.parseColor("#E6F2F0"))
val PASTEL_INKS = intArrayOf(
    Color.parseColor("#5B5BD6"), Color.parseColor("#2F6BFF"),
    Color.parseColor("#1F9D66"), Color.parseColor("#C2437E"),
    Color.parseColor("#9A6A0B"), Color.parseColor("#0E7C86"))

data class Pal(val bg: Int, val card: Int, val ink: Int, val sub: Int,
               val line: Int, val lav: Int, val dark: Boolean)

fun pal(ctx: Context): Pal {
    val dark = when (Store.theme(ctx)) {
        "Black" -> true
        "Auto" -> (ctx.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        else -> false
    }
    return if (dark) Pal(Color.parseColor("#131316"), Color.parseColor("#1E1E22"),
        Color.WHITE, Color.parseColor("#B8B8BE"), Color.parseColor("#2E2E33"),
        Color.parseColor("#26264A"), true)
    else Pal(LAV_BG, Color.WHITE, INK, GRAY, BORDER, FAINT, false)
}

fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

fun rounded(ctx: Context, radiusDp: Int, fill: Int, stroke: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = dp(ctx, radiusDp).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(ctx, 1), stroke)
    }

fun gradient(ctx: Context, radiusDp: Int): GradientDrawable =
    rounded(ctx, radiusDp, Color.parseColor("#5B5BD6")) // solid indigo, no gradients

fun cardBg(ctx: Context, radius: Int = 16, fill: Int = pal(ctx).card): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(Color.parseColor("#1A5B5BD6")),
        rounded(ctx, radius, fill, pal(ctx).line), rounded(ctx, radius, Color.WHITE))

fun pressable(v: View) {
    v.isClickable = true; v.isFocusable = true
    v.setOnTouchListener { view, ev ->
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN ->
                view.animate().scaleX(0.98f).scaleY(0.98f).setDuration(90).start()
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                view.animate().scaleX(1f).scaleY(1f).setDuration(140)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
        false
    }
}

fun haptic(v: View) {
    try { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) } catch (e: Exception) {}
}

fun label(ctx: Context, text: String, size: Float = 14f, color: Int = pal(ctx).ink,
          bold: Boolean = false, medium: Boolean = false): TextView = TextView(ctx).apply {
    this.text = text; textSize = size; setTextColor(color)
    typeface = when {
        bold -> Typeface.create("sans-serif", Typeface.BOLD)
        medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }
    includeFontPadding = false
    setLineSpacing(0f, 1.18f)
}

fun sectionLabel(ctx: Context, text: String): TextView =
    label(ctx, text.uppercase(), 11f, pal(ctx).sub, bold = true).apply { letterSpacing = 0.12f }

/** True immersive fullscreen, edge-to-edge (v2.2.2).
 *  Root cause of the white top/bottom strips in v2.2.1: the bars were
 *  hidden, but the insets listener still padded the root by the full
 *  system-bar height, and the window background behind that padding was
 *  the white splash drawable. Now: window/decor/root backgrounds are the
 *  app lavender, bar colours transparent with contrast enforcement off,
 *  and padding is cutout-only (top/sides) + IME/gesture (bottom), so the
 *  lavender reaches every screen edge with no white band. */
fun applyFullscreen(activity: Activity, root: View) =
    applyFullscreenWindow(activity.window, root, pal(activity).bg)

fun applyFullscreenWindow(w: Window?, root: View, bg: Int) {
    // Non-essential chrome: must never crash launch (MIUI/API variance).
    try {
        root.setBackgroundColor(bg)
        if (w == null) return
        w.setBackgroundDrawable(ColorDrawable(bg))
        w.decorView.setBackgroundColor(bg)
        w.clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN or
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
        @Suppress("DEPRECATION")
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        w.statusBarColor = Color.TRANSPARENT
        w.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            w.isStatusBarContrastEnforced = false
            w.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
            hideBars(w)
            val baseL = root.paddingLeft; val baseT = root.paddingTop
            val baseR = root.paddingRight; val baseB = root.paddingBottom
            root.setOnApplyWindowInsetsListener { v, insets ->
                val cut = insets.getInsets(WindowInsets.Type.displayCutout())
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val gesture = insets.getInsets(WindowInsets.Type.systemGestures())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                // v2.2.4: use the notification/status area. The display-
                // cutout safe inset reserves the full status-bar height
                // even with bars hidden, leaving a huge empty lavender
                // band above the header (user screenshot). While bars are
                // hidden, cap the top inset to a small cutout-safe margin
                // so the header sits near the top edge; when the user
                // swipes the bars back in, pad by the real status-bar
                // height so content never sits under the clock/camera.
                val statusVisible = insets.isVisible(WindowInsets.Type.statusBars())
                val topInset = if (statusVisible) maxOf(bars.top, cut.top)
                    else minOf(cut.top, dp(v.context, 6))
                val navVisible = insets.isVisible(WindowInsets.Type.navigationBars())
                val bottomInset = maxOf(ime.bottom,
                    if (navVisible) bars.bottom
                    else minOf(gesture.bottom, dp(v.context, 16)))
                v.setPadding(baseL + cut.left, baseT + topInset,
                    baseR + cut.right, baseB + bottomInset)
                insets
            }
            root.requestApplyInsets()
        } else {
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
    } catch (e: Exception) { /* fullscreen is best-effort */ }
}

private fun hideBars(w: Window) {
    if (Build.VERSION.SDK_INT >= 30) {
        w.insetsController?.apply {
            systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            hide(WindowInsets.Type.systemBars())
        }
    }
}

fun rehideBars(activity: Activity) {
    try {
        if (Build.VERSION.SDK_INT >= 30) hideBars(activity.window)
        else {
            @Suppress("DEPRECATION")
            activity.window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
    } catch (e: Exception) { /* best-effort */ }
}

/** Bottom sheet/dialog window: edge-to-edge to the screen bottom, no
 *  white navigation strip under the sheet. Call after dialog.show(). */
fun applySheetWindow(w: Window?, root: View) {
    try {
        if (w == null) return
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.statusBarColor = Color.TRANSPARENT
        w.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            w.isStatusBarContrastEnforced = false
            w.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
            hideBars(w)
            val baseBottom = root.paddingBottom
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val gesture = insets.getInsets(WindowInsets.Type.systemGestures())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                val navVisible = insets.isVisible(WindowInsets.Type.navigationBars())
                v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight,
                    baseBottom + maxOf(ime.bottom,
                        if (navVisible) bars.bottom
                        else minOf(gesture.bottom, dp(v.context, 16))))
                insets
            }
            root.requestApplyInsets()
        }
    } catch (e: Exception) { /* best-effort */ }
}

/** Double-back-to-exit guard: first back only warns. */
class BackGuard {
    private var last = 0L
    fun shouldExit(): Boolean {
        val now = System.currentTimeMillis()
        val ok = now - last < 2000
        last = now
        return ok
    }
}

// ---- Line icons (one stroke weight, drawn, no emoji) ----
enum class Icon {
    HOME, PEOPLE, GEAR, GRID, MIC, CHAT, PALETTE, SOUND, BOLT, SEARCH, PLUS,
    DOTS, BACK, FORWARD, RELOAD, LOCK, CHECK, MENU, CLOSE, CHEVRON, EDIT,
    PIN, TRASH, COPY, SHARE, CLOCK, BELL, SHIELD, DOWNLOAD, UPLOAD, TEXT,
    EYE, REFRESH, LOGO, TIMER, BOOK, KEY, MOON, INFO, STAR, PAUSE, PLAY,
    UP, DOWN, HEART, GLOBE, FOLDER, ARCHIVE, IMAGE, VIDEO, WRITING,
    CODE, BUSINESS, JOB, SPACES, PHONE, MONITOR, MEMORY, FILE
}

class IconView(ctx: Context, var icon: Icon, private val tint: Int = INK,
               sizeDp: Int = 22) : View(ctx) {
    init {
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        contentDescription = icon.name.lowercase()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val u = s / 24f
        paint.color = tint; paint.strokeWidth = 1.8f * u
        fill.color = tint
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            c.drawLine(x1 * u, y1 * u, x2 * u, y2 * u, paint)
        fun circle(x: Float, y: Float, r: Float, filled: Boolean = false) =
            c.drawCircle(x * u, y * u, r * u, if (filled) fill else paint)
        fun rect(x: Float, y: Float, w: Float, h: Float, r: Float = 2f) =
            c.drawRoundRect(RectF(x * u, y * u, (x + w) * u, (y + h) * u), r * u, r * u, paint)
        fun path(vararg pts: Float, close: Boolean = false) {
            val p = Path(); p.moveTo(pts[0] * u, pts[1] * u)
            var i = 2; while (i < pts.size) { p.lineTo(pts[i] * u, pts[i + 1] * u); i += 2 }
            if (close) p.close(); c.drawPath(p, paint)
        }
        fun arc(x: Float, y: Float, w: Float, h: Float, start: Float, sweep: Float) =
            c.drawArc(RectF(x * u, y * u, (x + w) * u, (y + h) * u), start, sweep, false, paint)
        when (icon) {
            Icon.HOME -> { path(4f,11f,12f,4f,20f,11f); path(6f,9.5f,6f,20f,18f,20f,18f,9.5f) }
            Icon.PEOPLE -> { circle(9f,8f,3.2f); path(3.5f,20f,3.5f,16.5f,6f,14.5f,9f,14.5f,12f,14.5f,14.5f,16.5f,14.5f,20f)
                arc(14.5f,4.8f,6f,6.4f,-70f,140f); path(17f,14.8f,19.5f,16.8f,19.5f,20f) }
            Icon.GEAR -> { // true gear: 8 teeth polygon + hub hole (not a sun)
                val gp = Path()
                for (t in 0..7) {
                    val a = t * 45.0
                    val pts = listOf(-16.0 to 6.9f, -9.0 to 9.4f, 9.0 to 9.4f, 16.0 to 6.9f)
                    for ((da, r) in pts) {
                        val rad = Math.toRadians(a + da)
                        val x = (12f + r * Math.cos(rad).toFloat()) * u
                        val y = (12f + r * Math.sin(rad).toFloat()) * u
                        if (t == 0 && da == -16.0) gp.moveTo(x, y) else gp.lineTo(x, y)
                    }
                }
                gp.close(); c.drawPath(gp, paint); circle(12f,12f,3.1f) }
            Icon.FOLDER -> { path(3f,7f,9f,7f,11f,9.5f,21f,9.5f,21f,18.5f,3f,18.5f, close = true) }
            Icon.ARCHIVE -> { rect(3.5f,4.5f,17f,4f); path(5f,8.5f,5f,19.5f,19f,19.5f,19f,8.5f); line(9.5f,12.5f,14.5f,12.5f) }
            Icon.GRID -> { rect(4f,4f,7f,7f); rect(13f,4f,7f,7f); rect(4f,13f,7f,7f); rect(13f,13f,7f,7f) }
            Icon.MIC -> { rect(9f,3f,6f,11f,3f); arc(5.5f,8f,13f,11f,0f,180f); line(12f,19f,12f,21.5f); line(8.5f,21.5f,15.5f,21.5f) }
            Icon.CHAT -> { path(4f,5f,20f,5f,20f,16f,12f,16f,7f,20f,7f,16f,4f,16f, close = true)
                line(8f,9f,16f,9f); line(8f,12.5f,13f,12.5f) }
            Icon.PALETTE -> { circle(12f,12f,8.5f); circle(8.5f,10f,1.1f,true); circle(12f,7.8f,1.1f,true); circle(15.5f,10f,1.1f,true) }
            Icon.SOUND -> { path(4f,10f,8f,10f,13f,5f,13f,19f,8f,14f,4f,14f, close = true)
                arc(14f,8f,7f,8f,-55f,110f); arc(15.5f,5.5f,9f,13f,-55f,110f) }
            Icon.BOLT -> path(13f,3f,5f,13.5f,11f,13.5f,10f,21f,18.5f,10f,12.5f,10f, close = true)
            Icon.SEARCH -> { circle(11f,11f,6.5f); line(16f,16f,20.5f,20.5f) }
            Icon.PLUS -> { line(12f,5f,12f,19f); line(5f,12f,19f,12f) }
            Icon.DOTS -> { circle(12f,5.5f,1.4f,true); circle(12f,12f,1.4f,true); circle(12f,18.5f,1.4f,true) }
            Icon.BACK -> path(14.5f,5f,8f,12f,14.5f,19f)
            Icon.FORWARD -> path(9.5f,5f,16f,12f,9.5f,19f)
            Icon.RELOAD, Icon.REFRESH -> { arc(5f,5f,14f,14f,-40f,290f); path(19.5f,4.5f,19.3f,9f,15f,8.2f) }
            Icon.LOCK -> { rect(5.5f,10.5f,13f,9.5f,2.5f); arc(8f,4f,8f,10f,180f,180f); circle(12f,15.2f,1.4f,true) }
            Icon.CHECK -> path(5f,12.5f,10f,17.5f,19f,6.5f)
            Icon.MENU -> { line(4f,7f,20f,7f); line(4f,12f,20f,12f); line(4f,17f,20f,17f) }
            Icon.CLOSE -> { line(6f,6f,18f,18f); line(18f,6f,6f,18f) }
            Icon.CHEVRON -> path(9.5f,5.5f,16f,12f,9.5f,18.5f)
            Icon.EDIT -> { path(15.5f,4.5f,19.5f,8.5f,9f,19f,4.5f,19.5f,5f,15f, close = true); line(13.5f,6.5f,17.5f,10.5f) }
            Icon.PIN -> { path(9f,4f,15f,4f,14f,10f,18f,14f,6f,14f,10f,10f, close = true); line(12f,14f,12f,20.5f) }
            Icon.TRASH -> { line(4.5f,6.5f,19.5f,6.5f); path(7f,6.5f,8f,20f,16f,20f,17f,6.5f); path(9.5f,6.5f,10f,4f,14f,4f,14.5f,6.5f) }
            Icon.COPY -> { rect(9f,9f,11f,11f); path(5f,15f,5f,4f,15f,4f) }
            Icon.SHARE -> { circle(6f,12f,2.6f); circle(17.5f,5.5f,2.6f); circle(17.5f,18.5f,2.6f)
                line(8.3f,10.8f,15.2f,6.7f); line(8.3f,13.2f,15.2f,17.3f) }
            Icon.CLOCK, Icon.TIMER -> { circle(12f,12f,8.5f); path(12f,7.5f,12f,12f,15.5f,14f) }
            Icon.BELL -> { arc(6.5f,4f,11f,11f,180f,180f)
                path(6.5f,9.5f,5f,16.5f,19f,16.5f,17.5f,9.5f)
                arc(9.8f,16.8f,4.4f,4f,0f,180f) }
            Icon.SHIELD -> { path(12f,3.5f,19f,6f,19f,12f,12f,20.5f,5f,12f,5f,6f, close = true); path(9f,12f,11.2f,14.2f,15.5f,9.5f) }
            Icon.DOWNLOAD -> { line(12f,4f,12f,15f); path(6.5f,10f,12f,15.5f,17.5f,10f); line(5f,20f,19f,20f) }
            Icon.UPLOAD -> { line(12f,15f,12f,4f); path(6.5f,9f,12f,3.5f,17.5f,9f); line(5f,20f,19f,20f) }
            Icon.TEXT -> { line(5f,6f,19f,6f); line(12f,6f,12f,19f); line(9f,19f,15f,19f) }
            Icon.EYE -> { arc(3f,6f,18f,12f,15f,150f); arc(3f,6f,18f,12f,195f,150f); circle(12f,12f,3f) }
            Icon.LOGO -> { rect(4f,4f,10f,10f,3f); rect(10f,10f,10f,10f,3f) }
            Icon.BOOK -> { path(6f,4f,18f,4f,18f,20f,6f,20f, close = true); line(6f,4f,6f,20f); line(9.5f,8f,15f,8f) }
            Icon.KEY -> { circle(8f,15f,4.5f); line(11.2f,11.8f,19.5f,3.5f); line(16f,7f,19f,10f) }
            Icon.MOON -> arc(5f,4f,15f,16f,100f,230f)
            Icon.INFO -> { circle(12f,12f,8.5f); line(12f,11f,12f,16f); circle(12f,8f,1.2f,true) }
            Icon.STAR -> path(12f,4f,14.5f,9.5f,20f,10f,16f,14f,17.2f,19.5f,12f,16.8f,6.8f,19.5f,8f,14f,4f,10f,9.5f,9.5f, close = true)
            Icon.PAUSE -> { line(9f,5f,9f,19f); line(15f,5f,15f,19f) }
            Icon.PLAY -> path(8f,5f,19f,12f,8f,19f, close = true)
            Icon.UP -> path(5f,14.5f,12f,8f,19f,14.5f)
            Icon.DOWN -> path(5f,9.5f,12f,16f,19f,9.5f)
            Icon.HEART -> path(12f,20f,4.5f,13f,6f,6.5f,12f,8.5f,18f,6.5f,19.5f,13f, close = true)
            Icon.GLOBE -> { circle(12f,12f,8.5f); arc(8f,3.5f,8f,17f,90f,180f); arc(8f,3.5f,8f,17f,270f,180f); line(3.5f,12f,20.5f,12f) }
            // Material-style glyphs for Library folders / Spaces nav.
            Icon.IMAGE -> { rect(3.5f,5f,17f,14f,2.5f); circle(8.5f,10f,1.6f)
                path(4f,17.5f,9.5f,12.5f,13f,15.5f,16f,13f,20f,17.5f) }
            Icon.VIDEO -> { rect(3f,5.5f,18f,13f,2.5f)
                val vp = Path(); vp.moveTo(10f*u,9f*u); vp.lineTo(16f*u,12f*u)
                vp.lineTo(10f*u,15f*u); vp.close(); c.drawPath(vp, fill) }
            Icon.WRITING -> { path(15.5f,4.5f,19.5f,8.5f,9f,19f,4.5f,19.5f,5f,15f, close = true)
                line(13.5f,6.5f,17.5f,10.5f) }
            Icon.CODE -> { path(8.5f,7f,4f,12f,8.5f,17f); path(15.5f,7f,20f,12f,15.5f,17f)
                line(13.5f,5f,10.5f,19f) }
            Icon.BUSINESS -> { path(4.5f,10f,5.5f,4.5f,18.5f,4.5f,19.5f,10f)
                arc(4.5f,7f,5f,5f,0f,180f); arc(9.5f,7f,5f,5f,0f,180f); arc(14.5f,7f,5f,5f,0f,180f)
                path(6f,12.5f,6f,20f,18f,20f,18f,12.5f); rect(10f,15f,4f,5f,0.5f) }
            Icon.JOB -> { rect(3.5f,8f,17f,11.5f,2.5f)
                path(9f,8f,9f,5.5f,15f,5.5f,15f,8f); line(3.5f,13f,20.5f,13f)
                rect(10.2f,11.8f,3.6f,2.6f,0.6f) }
            Icon.SPACES -> { circle(8.5f,12f,4.8f); circle(15.5f,12f,4.8f) }
            Icon.PHONE -> { rect(7f,2.5f,10f,19f,2.5f); line(10.5f,18.8f,13.5f,18.8f) }
            Icon.MONITOR -> { rect(3f,4.5f,18f,12f,2f); line(12f,16.5f,12f,20f); line(8.5f,20.5f,15.5f,20.5f) }
            Icon.FILE -> { // document with folded corner (Media files)
                path(7f,3.5f,14f,3.5f,17.5f,7f,17.5f,20.5f,7f,20.5f, close = true)
                path(14f,3.5f,14f,7f,17.5f,7f); line(9.5f,12f,15f,12f)
                line(9.5f,15.5f,15f,15.5f) }
            Icon.MEMORY -> { // memory chip: body, core, pins (distinct from BOLT)
                rect(7f,7f,10f,10f,2f); rect(10f,10f,4f,4f,1f)
                line(9.5f,7f,9.5f,4f); line(12f,7f,12f,4f); line(14.5f,7f,14.5f,4f)
                line(9.5f,20f,9.5f,17f); line(12f,20f,12f,17f); line(14.5f,20f,14.5f,17f)
                line(7f,9.5f,4f,9.5f); line(7f,12f,4f,12f); line(7f,14.5f,4f,14.5f)
                line(20f,9.5f,17f,9.5f); line(20f,12f,17f,12f); line(20f,14.5f,17f,14.5f) }
        }
    }
}

fun iconView(ctx: Context, icon: Icon, tint: Int = pal(ctx).ink, sizeDp: Int = 22): IconView =
    IconView(ctx, icon, tint, sizeDp)

/** 48dp touch-target icon button, optional pastel/gradient circle. */
fun iconButton(ctx: Context, icon: Icon, desc: String, tint: Int = pal(ctx).ink,
               bgFill: Int? = null, sizeDp: Int = 48, onClick: () -> Unit): View {
    val box = FrameLayout(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        contentDescription = desc
        background = RippleDrawable(
            ColorStateList.valueOf(Color.parseColor("#265B5BD6")),
            if (bgFill != null) GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(bgFill)
            } else null,
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
        )
        pressable(this)
        setOnClickListener { haptic(this); onClick() }
    }
    box.addView(iconView(ctx, icon, tint, 23).apply {
        layoutParams = FrameLayout.LayoutParams(dp(ctx, 23), dp(ctx, 23), Gravity.CENTER)
    })
    return box
}

/** Generic plush mascot, drawn in code (own artwork, not copied). */
class MascotView(ctx: Context, sizeDp: Int = 48) : View(ctx) {
    init { layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp)) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8DCC8") }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D9C6A5") }
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A2E22") }
    private val cheek = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F2B8A0") }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        // ears
        c.drawCircle(w * 0.24f, h * 0.16f, w * 0.11f, shade)
        c.drawCircle(w * 0.76f, h * 0.16f, w * 0.11f, shade)
        // body: rounded plush blob
        c.drawRoundRect(RectF(w * 0.14f, h * 0.08f, w * 0.86f, h * 0.96f),
            w * 0.34f, w * 0.34f, body)
        // belly
        c.drawOval(RectF(w * 0.32f, h * 0.58f, w * 0.68f, h * 0.90f), shade)
        // eyes + smile + cheeks
        c.drawCircle(w * 0.38f, h * 0.40f, w * 0.045f, face)
        c.drawCircle(w * 0.62f, h * 0.40f, w * 0.045f, face)
        val smile = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = face.color; style = Paint.Style.STROKE
            strokeWidth = w * 0.035f; strokeCap = Paint.Cap.ROUND
        }
        c.drawArc(RectF(w * 0.42f, h * 0.40f, w * 0.58f, h * 0.56f), 20f, 140f, false, smile)
        c.drawCircle(w * 0.27f, h * 0.52f, w * 0.06f, cheek)
        c.drawCircle(w * 0.73f, h * 0.52f, w * 0.06f, cheek)
        // feet
        c.drawOval(RectF(w * 0.18f, h * 0.88f, w * 0.40f, h * 0.99f), shade)
        c.drawOval(RectF(w * 0.60f, h * 0.88f, w * 0.82f, h * 0.99f), shade)
    }
}

private var mascotBitmap: android.graphics.Bitmap? = null

/** In-app mascot uses the same plush artwork as the launcher icon.
 *  Perf (v2.2.7): decode once, downsampled, reuse everywhere —
 *  previously every avatar re-decoded the full artwork. */
fun mascotView(ctx: Context, sizeDp: Int = 48): View =
    android.widget.ImageView(ctx).apply {
        val bmp = mascotBitmap ?: run {
            val opts = android.graphics.BitmapFactory.Options()
                .apply { inSampleSize = 2 }
            android.graphics.BitmapFactory.decodeResource(
                ctx.resources, R.drawable.mascot, opts)
                .also { mascotBitmap = it }
        }
        if (bmp != null) setImageBitmap(bmp)
        else setImageResource(R.drawable.mascot)
        // Artwork is square with coloured corners; clip to a true circle
        // so no square corners show inside round avatars (v2.2.2).
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                o.setOval(0, 0, v.width, v.height)
            }
        }
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        contentDescription = "Mascot"
    }

/** Account avatar: mascot in lavender circle, blue check badge when the
 *  session is saved locally. */
fun avatarView(ctx: Context, account: Account, sizeDp: Int = 52,
               inverted: Boolean = false): View {
    val p = pal(ctx)
    val box = FrameLayout(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        contentDescription = account.name
    }
    box.addView(View(ctx).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (inverted) Color.WHITE else p.lav)
            setStroke(dp(ctx, 1), if (inverted) Color.WHITE else p.line)
        }
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    })
    box.addView(mascotView(ctx, sizeDp).apply {
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER)
    })
    // Dot = recently opened (last used) only; never a sign-in claim.
    if (account.lastActive > 0) {
        box.addView(View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(GREEN)
                setStroke(dp(ctx, 2), Color.WHITE)
            }
            layoutParams = FrameLayout.LayoutParams(
                dp(ctx, 12), dp(ctx, 12), Gravity.BOTTOM or Gravity.END)
        })
    }
    return box
}

fun statusDot(ctx: Context, on: Boolean, onColor: Int = GREEN): View = View(ctx).apply {
    background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (on) onColor else Color.parseColor("#C9C9C4"))
    }
    layoutParams = LinearLayout.LayoutParams(dp(ctx, 8), dp(ctx, 8))
}

/** Pill badge (Current green tint / Inactive gray / gradient premium). */
fun badge(ctx: Context, text: String, kind: String): TextView {
    val p = pal(ctx)
    return label(ctx, text, 11f, when (kind) {
        "current" -> GREEN; "gradient" -> Color.WHITE; else -> p.sub
    }, bold = true).apply {
        background = when (kind) {
            "current" -> rounded(ctx, 999, GREEN_BG)
            "gradient" -> gradient(ctx, 999)
            else -> rounded(ctx, 999, p.lav)
        }
        setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
        // Never wrap letter-by-letter when squeezed (v2.2.2 card bug).
        maxLines = 1; setSingleLine(true)
        ellipsize = null
        // v2.2.1 crash fix: callers set margins via layoutParams before
        // addView; label() leaves it null and the cast crashed launch.
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}

/** Material-style switch, purple when on. Updates in place (no re-render,
 *  so selecting it never scrolls the screen). */
class SwitchView(ctx: Context, initial: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
    var checked = initial
        set(v) { field = v; invalidate() }
    init {
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 50), dp(ctx, 30))
        isClickable = true
        contentDescription = "Toggle"
        setOnClickListener { haptic(this); checked = !checked; onChange(checked) }
    }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (checked) Color.parseColor("#5B5BD6") else Color.parseColor("#C9CED6")
        }
        c.drawRoundRect(RectF(0f, h * 0.12f, w, h * 0.88f), h / 2, h / 2, track)
        val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val cx = if (checked) w - h * 0.5f else h * 0.5f
        c.drawCircle(cx, h / 2, h * 0.34f, thumb)
    }
}

fun divider(ctx: Context): View = View(ctx).apply {
    setBackgroundColor(pal(ctx).line)
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
}

/** Gradient primary button / white outline secondary, icon optional. */
fun actionButton(ctx: Context, text: String, filled: Boolean = false,
                 icon: Icon? = null, onClick: () -> Unit): View {
    val p = pal(ctx)
    val row = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        background = RippleDrawable(
            ColorStateList.valueOf(Color.parseColor(if (filled) "#33FFFFFF" else "#1A6D4BD8")),
            if (filled) gradient(ctx, 999) else rounded(ctx, 999, p.card, p.line),
            rounded(ctx, 999, Color.WHITE))
        setPadding(dp(ctx, 16), dp(ctx, 13), dp(ctx, 16), dp(ctx, 13))
        minimumHeight = dp(ctx, 48)
        pressable(this)
        setOnClickListener { haptic(this); onClick() }
    }
    if (icon != null) row.addView(iconView(ctx, icon,
        if (filled) Color.WHITE else PURPLE, 19).apply {
        (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(ctx, 8)
    })
    row.addView(label(ctx, text, 14f, if (filled) Color.WHITE else p.ink, bold = true))
    return row
}

/** Pastel circle icon (quick actions / list rows). */
fun pastelIcon(ctx: Context, icon: Icon, index: Int, sizeDp: Int = 46): View {
    val i = index.mod(PASTELS.size)
    val box = FrameLayout(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(PASTELS[i])
        }
    }
    box.addView(iconView(ctx, icon, PASTEL_INKS[i], 22).apply {
        layoutParams = FrameLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22), Gravity.CENTER)
    })
    return box
}

fun fadeIn(v: View) {
    val ms = animMs(v.context, 220)
    if (ms == 0L) { v.alpha = 1f; return }
    v.alpha = 0f
    v.animate().alpha(1f).setDuration(ms).start()
}

fun slideIn(v: View, ctx: Context) {
    try { slideInInner(v, ctx) } catch (e: Exception) { v.alpha = 1f; v.translationY = 0f }
}
private fun slideInInner(v: View, ctx: Context) {
    // Reduced motion / Low mode: no stagger, content appears at once.
    if (reducedMotion(ctx)) { v.alpha = 1f; v.translationY = 0f; return }
    // 260ms fade+slide, staggered children capped at 12 (no lag).
    v.alpha = 0f; v.translationY = dp(ctx, 16).toFloat()
    v.animate().alpha(1f).translationY(0f).setDuration(260)
        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    if (v is ViewGroup) for (i in 0 until minOf(v.childCount, 12)) {
        val c = v.getChildAt(i); c.alpha = 0f; c.translationY = dp(ctx, 10).toFloat()
        c.animate().alpha(1f).translationY(0f).setDuration(240)
            .setStartDelay((i * 22).toLong())
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }
}

/** Relative last-used label (never a sign-in claim). */
fun relTimeLabel(ts: Long): String {
    if (ts == 0L) return "Never"
    val mins = (System.currentTimeMillis() - ts) / 60000
    return when {
        mins < 1 -> "Just now"; mins < 60 -> "${mins}m ago"
        mins < 1440 -> "${mins / 60}h ago"
        mins < 2880 -> "Yesterday"; else -> "${mins / 1440} days ago"
    }
}

/** Website favicon tile; letter tile only as fallback until loaded. */
fun faviconTile(ctx: Context, cat: Category, size: Int = 46): View {
    val box = FrameLayout(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(dp(ctx, size), dp(ctx, size))
    }
    box.addView(FrameLayout(ctx).apply {
        background = rounded(ctx, 12, cat.color)
        layoutParams = FrameLayout.LayoutParams(dp(ctx, size), dp(ctx, size))
        addView(label(ctx, cat.name.trim().firstOrNull()?.uppercase() ?: "?",
            size * 0.42f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        })
    })
    val host = UrlPolicy.hostOf(cat.url) ?: return box
    val img = android.widget.ImageView(ctx).apply {
        layoutParams = FrameLayout.LayoutParams(dp(ctx, size), dp(ctx, size))
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
    }
    box.addView(img)
    Favicon.load(ctx, host) { bmp ->
        if (bmp != null) { img.setImageBitmap(bmp); img.visibility = View.VISIBLE }
    }
    return box
}
