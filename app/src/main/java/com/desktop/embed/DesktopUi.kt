package com.desktop.embed

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import java.util.Date
import kotlin.math.roundToInt

internal const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
internal const val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT
internal const val UP = KeyEvent.KEYCODE_DPAD_UP
internal const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
internal val muted = 0xc4ffffff.toInt()

/** Measurements use a 1280 × 720 design space; the safe margins grow on wider screens. */
internal class DesktopUi(val host: DesktopActivity) {
    val root: FrameLayout = object : FrameLayout(host) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            host.handleRemote(event) || super.dispatchKeyEvent(event)
    }
    val wallpaper = ImageView(host).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val shade = View(host)
    lateinit var surface: FrameLayout
    val prefs get() = host.prefs
    val palette get() = palettes[prefs.get("theme")]
    var u = 1f
        private set
    val width get() = (root.width / u).roundToInt()
    val height get() = (root.height / u).roundToInt()
    val mid get() = width / 2
    val edge get() = maxOf(44, mid - 580)
    val inner get() = width - edge * 2
    val center get() = Gravity.CENTER
    val start get() = Gravity.START or Gravity.CENTER_VERTICAL
    val end get() = Gravity.END or Gravity.CENTER_VERTICAL
    private val controls = linkedMapOf<String, View>()
    private val directions = mutableMapOf<String, (Int) -> Unit>()
    private var current = ""
    var initial = ""
    val focusKey get() = current
    val focused get() = controls[current]
    var dock: HorizontalScrollView? = null
    var grid: ScrollView? = null
    val gridAtStart get() = grid?.canScrollVertically(-1) != true
    val dockAtStart get() = dock?.canScrollHorizontally(-1) != true
    fun inDock(y: Float) = y / u in (height - 252f)..(height - 64f)
    var networkIcon: Mark? = null
    var networkText: TextView? = null
    private var face: ClockFace? = null
    private var date: TextView? = null
    private var amPm: TextView? = null
    private var clockStyle = prefs.clock()

    init {
        root.addView(wallpaper, -1, -1)
        root.addView(shade, -1, -1)
    }

    /** Home and the live settings preview use the same clock and alignment rules. */
    fun clockBlock(left: Int, centerY: Int, space: Int, scale: Float = 1f) {
        val clock = prefs.clock()
        fun scaled(value: Int) = (value * scale).roundToInt()
        val w = scaled(if (clock.seconds) 556 else 448)
        val h = scaled(if (clock.seconds) 154 else 196)
        val periodWidth = if (clock.use24) 0 else maxOf(36, scaled(66))
        val x = left + when (clock.position) {
            ClockPosition.CENTER -> (space - w) / 2
            ClockPosition.LEFT -> 0
            ClockPosition.RIGHT -> space - w - periodWidth
        }
        face = surface.place(ClockFace(host, clock.font), x, centerY - h / 2, w, h)
        if (!clock.use24) {
            amPm = surface.text("", maxOf(12f, 24f * scale), x + w + scaled(4), centerY + scaled(15),
                periodWidth - scaled(4), maxOf(23, scaled(44)))
        }
        val dayWidth = maxOf(216, w)
        val dayLeft = (x + (w - dayWidth) / 2).coerceIn(left, left + space - dayWidth)
        val dayHeight = maxOf(28, scaled(50))
        date = surface.text("", maxOf(13.5f, 25f * scale), dayLeft, centerY + scaled(106) - dayHeight / 2,
            dayWidth, dayHeight, Color.WHITE, center).apply {
            letterSpacing = .085f
            setShadowLayer(12 * u * scale, 0f, 2 * u * scale, 0x78211b40)
        }
    }

    fun updateClock() {
        clockStyle = prefs.clock()
        tick()
    }

    fun tick() {
        val clock = face ?: return
        val now = Date()
        clock.digits = clockStyle.digits(now)
        date?.apply { val day = clockStyle.day(now); if (text != day) text = day }
        amPm?.apply { val part = clockStyle.amPm(now); if (text != part) text = part }
    }

    fun updateNetwork() {
        if (networkIcon == null && networkText == null) return
        val status = host.network()
        networkIcon?.apply { icon = status.icon; invalidate() }
        networkText?.text = status.label
    }

    fun updateShade() {
        val home = host.page == Page.HOME
        val applied = if (home) prefs.wallpaperOnHome() else prefs.wallpaperOnBackground()
        // A scope with the app wallpaper switched off is fully transparent, showing system wallpaper.
        if (!applied) {
            wallpaper.visibility = View.GONE
            shade.visibility = View.GONE
            shade.background = null
            return
        }
        wallpaper.visibility = View.VISIBLE
        shade.visibility = View.VISIBLE
        val dark = palette.dark
        val sunset = home && prefs.get("wallpaper") == 0
        val levels = when {
            home -> if (sunset) listOf(28, 8, 9, 87) else listOf(145, 83, 97, 188)
            host.page == Page.WALLPAPER -> listOf(85, 54, 42, 97)
            else -> listOf(215, 197, 210, 244)
        }
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            levels.map { dark.alpha(it) }.toIntArray())
        // The right-aligned date crosses the sun on the default wallpaper.
        shade.background = if (sunset && prefs.get("clockPosition") == ClockPosition.RIGHT.ordinal) {
            val contrast = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                setGradientCenter(.78f, .44f)
                gradientRadius = 350 * u
                colors = intArrayOf(dark.alpha(125), dark.alpha(0))
            }
            LayerDrawable(arrayOf(base, contrast))
        } else base
    }

    fun render(preferred: String? = null, from: Page? = null) {
        if (root.width == 0 || root.height == 0) return
        u = minOf(root.height / 720f, root.width / 860f)
        if (::surface.isInitialized) root.removeView(surface)
        surface = frame()
        controls.clear()
        directions.clear()
        current = ""
        initial = ""
        dock = null
        grid = null
        networkText = null
        networkIcon = null
        date = null
        amPm = null
        face = null
        updateShade()
        when (host.page) {
            Page.HOME -> home()
            Page.DRAWER, Page.PICKER -> drawer()
            Page.RECENT -> backgroundApps()
            Page.CLEAN -> confirmCleanup()
            else -> settings()
        }
        updateNetwork()
        updateClock()
        root.addView(surface, -1, -1)
        if (from != null && host.page != from) {
            surface.alpha = .26f
            when {
                host.page == Page.DRAWER -> surface.translationY = 85 * u
                host.page == Page.RECENT && from == Page.HOME -> surface.translationX = -110 * u
                host.page == Page.HOME && from == Page.RECENT -> surface.translationX = 95 * u
                host.page == Page.HOME && from == Page.DRAWER -> surface.translationY = -55 * u
                else -> surface.translationY = 15 * u
            }
            surface.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(215)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        current = preferred?.takeIf { it in controls } ?: initial.takeIf { it in controls }
            ?: controls.keys.firstOrNull().orEmpty()
        preserveFocus()
        val page = surface
        page.post {
            if (surface === page) {
                preserveFocus()
                reveal(animated = false)
            }
        }
    }

    fun px(v: Int) = (v * u).roundToInt()
    fun frame() = FrameLayout(host).apply { clipChildren = false; clipToPadding = false }
    fun <T : View> FrameLayout.place(view: T, x: Int, y: Int, w: Int, h: Int): T {
        addView(view, FrameLayout.LayoutParams(px(w), px(h)).apply {
            leftMargin = px(x)
            topMargin = px(y)
        })
        return view
    }

    fun FrameLayout.text(
        value: String, size: Float, x: Int, y: Int, w: Int, h: Int, color: Int = Color.WHITE,
        align: Int = start, bold: Boolean = false
    ): TextView = place(TextView(host).apply {
        text = value
        gravity = align
        includeFontPadding = false
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u)
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }, x, y, w, h)

    fun FrameLayout.symbol(icon: Symbol, x: Int, y: Int, size: Int, color: Int = Color.WHITE) =
        place(Mark(host, icon, color), x, y, size, size)

    fun shape(fill: Int, radius: Int, stroke: Int = 0, line: Float = 1f) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius * u
        if (stroke != 0) setStroke(maxOf(1, (line * u).roundToInt()), stroke)
    }

    fun highlight(radius: Int = 18, fill: Int = 0x18ffffff, line: Int = 0x24ffffff) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), shape(palette.accent.alpha(130), radius, Color.WHITE, 2f))
        addState(intArrayOf(android.R.attr.state_focused), shape(palette.accent.alpha(73), radius, palette.accent, 2.5f))
        addState(intArrayOf(), shape(fill, radius, line))
    }

    fun register(view: View, key: String, hold: (() -> Unit)? = null, press: () -> Unit) {
        controls[key] = view
        view.isFocusable = true
        if (android.os.Build.VERSION.SDK_INT >= 26) view.defaultFocusHighlightEnabled = false
        view.setOnClickListener {
            if (current != key || !it.isFocused) focus(key)
            press()
        }
        if (hold != null) view.setOnLongClickListener {
            if (current != key || !it.isFocused) focus(key)
            hold()
            true
        }
        view.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) current = key else v.isFocusableInTouchMode = false
            val scale = if (!hasFocus) 1f else if (v is Tile) 1.07f else 1.025f
            v.animate().scaleX(scale).scaleY(scale).setDuration(145).start()
            v.invalidate()
        }
    }

    fun button(
        key: String, caption: String, icon: Symbol, x: Int, y: Int, w: Int,
        h: Int = 50, solid: Boolean = false, action: () -> Unit
    ): FrameLayout {
        val color = if (solid) palette.dark else Color.WHITE
        val item = surface.place(frame(), x, y, w, h)
        item.background = if (!solid) highlight(h / 2) else StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(Color.WHITE, h / 2))
            addState(intArrayOf(android.R.attr.state_focused), shape(palette.accent, h / 2, Color.WHITE, 3f))
            addState(intArrayOf(), shape(palette.accent, h / 2))
        }
        if (caption.isBlank()) item.symbol(icon, (w - 26) / 2, (h - 26) / 2, 26, color)
        else {
            val pad = maxOf(12, (w - 31 - caption.length * 18) / 2)
            item.symbol(icon, pad, (h - 22) / 2, 22, color)
            item.text(caption, 18f, pad + 31, 0, w - pad - 32, h, color, bold = true)
        }
        register(item, key, press = action)
        return item
    }

    fun routes(key: String, onDirection: (Int) -> Unit) { directions[key] = onDirection }
    fun direction(code: Int) {
        val old = current
        directions[current]?.invoke(code)
        if (old != current) root.playSoundEffect(when (code) {
            UP -> SoundEffectConstants.NAVIGATION_UP
            DOWN -> SoundEffectConstants.NAVIGATION_DOWN
            LEFT -> SoundEffectConstants.NAVIGATION_LEFT
            else -> SoundEffectConstants.NAVIGATION_RIGHT
        })
    }

    // Keep one target focused through touch/DPAD mode changes. Other controls must
    // remain clickable on the first tap without requiring a preliminary focus tap.
    private fun preserveFocus() {
        focused?.apply {
            isFocusableInTouchMode = true
            requestFocus()
        }
    }

    fun focus(key: String) {
        if (key !in controls) return
        current = key
        preserveFocus()
        reveal(animated = true)
    }

    // A touch fling can leave the selected app outside the viewport. Keep the same
    // column (or row in the dock) and select the nearest fully visible app.
    private val alignSelection = Runnable {
        val old = focused as? Tile ?: return@Runnable
        val viewport = dock ?: grid ?: return@Runnable
        val left = viewport.scrollX
        val top = viewport.scrollY
        fun visible(item: View) = item.left >= left - 1 && item.top >= top - 1 &&
            item.right <= left + viewport.width + 1 && item.bottom <= top + viewport.height + 1
        if (visible(old)) return@Runnable
        controls.entries.asSequence().filter { it.value is Tile && visible(it.value) }
            .minByOrNull { (_, item) -> kotlin.math.abs(item.left - old.left) + kotlin.math.abs(item.top - old.top) }
            ?.let { focus(it.key) }
    }

    fun onListScrolled() {
        root.removeCallbacks(alignSelection)
        if (root.isInTouchMode) root.postDelayed(alignSelection, 130L)
    }

    private fun reveal(animated: Boolean) {
        val item = focused ?: return
        if (item !is Tile) return
        dock?.let {
            val x = when {
                item.left < it.scrollX -> item.left
                item.right > it.scrollX + it.width -> item.right - it.width
                else -> it.scrollX
            }
            if (animated) it.smoothScrollTo(x, 0) else it.scrollTo(x, 0)
        }
        grid?.let {
            val y = when {
                item.top < it.scrollY -> item.top
                item.bottom > it.scrollY + it.height -> item.bottom - it.height
                else -> it.scrollY
            }
            if (animated) it.smoothScrollTo(0, y) else it.scrollTo(0, y)
        }
    }
}
