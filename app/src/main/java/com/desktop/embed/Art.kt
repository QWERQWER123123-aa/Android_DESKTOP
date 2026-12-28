package com.desktop.embed

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.graphics.PathParser
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import java.io.File

internal data class Palette(val name: String, val accent: Int, val dark: Int)
internal val palettes = listOf(
    Palette("月光蓝", 0xff9adfff.toInt(), 0xff101d38.toInt()),
    Palette("松石绿", 0xff7ef0cd.toInt(), 0xff072c2d.toInt()),
    Palette("晚霞橙", 0xffffbe8c.toInt(), 0xff36202b.toInt()),
    Palette("鸢尾紫", 0xffc6afff.toInt(), 0xff241a40.toInt())
)
internal fun Int.alpha(value: Int) = (this and 0xffffff) or (value shl 24)

internal data class Wallpaper(val name: String, val image: Int, val thumbnail: Int)
internal val wallpapers = listOf(
    Wallpaper("落日帆影", R.drawable.bay, R.drawable.mini_bay),
    Wallpaper("暮色湖光", R.drawable.dusk, R.drawable.mini_dusk),
    Wallpaper("山间小屋", R.drawable.lake, R.drawable.mini_lake),
    Wallpaper("雾林清晨", R.drawable.forest, R.drawable.mini_forest),
    Wallpaper("远峰", R.drawable.peak, R.drawable.mini_peak)
)
internal val CUSTOM = wallpapers.size

private fun Context.wallpaperLimit(): Int {
    val memory = getSystemService(android.app.ActivityManager::class.java)
    if (memory?.isLowRamDevice == true || (memory?.memoryClass ?: 128) <= 96) return 1280
    val screen = resources.displayMetrics
    return maxOf(screen.widthPixels, screen.heightPixels).coerceIn(1280, 2560)
}

private fun BitmapFactory.Options.sampleTo(limit: Int) {
    require(outWidth > 0 && outHeight > 0) { "Invalid wallpaper dimensions" }
    inJustDecodeBounds = false
    inSampleSize = 1
    while (maxOf(outWidth, outHeight) / inSampleSize > limit) inSampleSize *= 2
}

internal fun Context.wallpaperBitmap(index: Int): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    fun decode(): Bitmap? = if (index == CUSTOM) {
        BitmapFactory.decodeFile(File(filesDir, "wallpaper.jpg").path, options)
    } else {
        BitmapFactory.decodeResource(resources, wallpapers[index].image, options)
    }
    decode()
    // Allow modest oversampling to keep a 1080p background sharp on Full HD sets.
    options.sampleTo(wallpaperLimit() * 5 / 4)
    return decode()
}

/** Sample before decoding and keep a private copy, so a USB drive can be removed. */
internal fun Context.importWallpaper(uri: Uri): Bitmap {
    val limit = wallpaperLimit()
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            val size = info.size
            val ratio = minOf(1f, limit.toFloat() / maxOf(size.width, size.height))
            decoder.setTargetSize(maxOf(1, (size.width * ratio).toInt()), maxOf(1, (size.height * ratio).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
        opts.sampleTo(limit * 5 / 4)
        checkNotNull(contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) })
    }
    val temp = File(filesDir, "wallpaper.tmp")
    temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) }
    check(temp.renameTo(File(filesDir, "wallpaper.jpg")))
    return bitmap
}

internal enum class Symbol(data: String) {
    WIFI("M2 8Q12 0 22 8M5.5 12Q12 6.5 18.5 12M9 16Q12 13.3 15 16M11.8 19.5h.4"),
    OFFLINE("M2 8Q4 6.5 6 6M10 4.3Q16 3.4 22 8M5.5 12Q8 10 10 10M15 10Q17 10.5 18.5 12M9 16Q12 13.3 15 16M11.8 19.5h.4M3 3L21 21"),
    LAN("M3 4h18v12H3ZM12 16v4M7 20h10M7 8h2M12 8h1"),
    GEAR("M9.7 2h4.6l.8 2.8 2 .9 2.5-1.1 2.3 4-2.1 2v2.8l2.1 2-2.3 4-2.5-1.1-2 .9-.8 2.8H9.7l-.8-2.8-2-.9-2.5 1.1-2.3-4 2.1-2v-2.8l-2.1-2 2.3-4 2.5 1.1 2-.9ZM15.5 12a3.5 3.5 0 1 1-7 0a3.5 3.5 0 1 1 7 0"),
    LEFT("M14.5 5.5L8 12l6.5 6.5"), RIGHT("M9.5 5.5L16 12l-6.5 6.5"), UP("M5 15l7-7 7 7"),
    BACK("M20 12H4M11 5l-7 7 7 7"), PLUS("M4 12h16M12 4v16"),
    CHECK("M4 12l5 5L20 6"), REMOVE("M5 12h14"),
    PALETTE("M21.5 11A9.5 9.5 0 1 0 12 21.5q3 0 1.6-3.5Q12 14 16 14h2q3.5 0 3.5-3ZM7 12h.3M9 7.5h.3M14.5 7.5h.3"),
    CLOCK("M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0M12 6v6l4 2"),
    ALIGN("M3 5h18M3 10h12M3 15h18M3 20h12"),
    FONT("M3 19L9 5l6 14M5.4 14h7.2M16 10h6M19 10v9"),
    PHOTO("M5 3h14q2 0 2 2v14q0 2-2 2H5q-2 0-2-2V5q0-2 2-2M3 17l5-5 4 4 4-5 5 5M14 7.5h.1"),
    HOME("M2 11L12 2.5 22 11M5 10v11h5v-7h4v7h5V10"),
    CLEAN("M4 14l6-6 6 6-6 7H3l2-3-3 .5ZM13 11l8-9M7 12l6 6M18 20h4M19 16h1"),
    RECENT("M2 6v5h5M2.7 10A9.5 9.5 0 1 1 5 19M12 7v5l4 2"),
    OPEN("M13 4h7v7M20 4L10 14M9 5H4v15h15v-5");

    private val path = PathParser.createPathFromPathData(data)!!
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.85f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    fun draw(canvas: Canvas, cx: Float, cy: Float, size: Float, tint: Int) {
        canvas.withTranslation(cx - size / 2f, cy - size / 2f) {
            scale(size / 24, size / 24)
            ink.color = tint
            drawPath(path, ink)
        }
    }
}

internal class Mark(context: Context, var icon: Symbol, var tint: Int = Color.WHITE) : View(context) {
    override fun onDraw(canvas: Canvas) = icon.draw(canvas, width / 2f, height / 2f, minOf(width, height).toFloat(), tint)
}

/** Draw digits with tabular advances and optically centred round colon dots. */
internal class ClockFace @JvmOverloads constructor(
    context: Context, val font: ClockFont = ClockFont.LIGHT
) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = when (font) {
            ClockFont.LIGHT -> Typeface.create("sans-serif-light", Typeface.NORMAL)
            ClockFont.BOLD -> Typeface.DEFAULT_BOLD
            ClockFont.SERIF -> Typeface.SERIF
            ClockFont.MONO -> Typeface.MONOSPACE
            ClockFont.DIGITAL -> Typeface.DEFAULT
        }
        textSize = 100f
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }
    // Keep the clock still when a second changes, even on proportional vendor fonts.
    private val digitWidth = if (font == ClockFont.DIGITAL) .54f else
        ('0'..'9').maxOf { ink.measureText(it.toString()) } / 100f * .97f
    var digits = ""
        set(value) {
            if (value == field) return
            field = value
            contentDescription = value
            invalidate()
        }
    override fun onDraw(canvas: Canvas) {
        if (digits.isEmpty()) return
        val separators = digits.count { it == ':' }
        val units = digitWidth * (digits.length - separators) + .238f * separators
        val size = minOf(height * .92f, width / units)
        ink.textSize = size
        ink.setShadowLayer(size * .12f, 0f, size * .025f, 0x3b14254d)
        val digit = digitWidth * size
        val colon = size * .238f
        val dot = size * when (font) {
            ClockFont.BOLD -> .06f
            ClockFont.DIGITAL -> .041f
            else -> .033f
        }
        var left = (width - units * size) / 2f
        val middle = height * .5f
        digits.forEachIndexed { i, c ->
            if (c == ':') {
                canvas.drawCircle(left + colon / 2, middle - size * .14f, dot, ink)
                canvas.drawCircle(left + colon / 2, middle + size * .14f, dot, ink)
                left += colon
            } else {
                if (font == ClockFont.DIGITAL) drawSegments(canvas, c, left + digit / 2, middle, size)
                else canvas.drawText(digits, i, i + 1, left + digit / 2, middle + size * .354f, ink)
                left += digit
            }
        }
    }

    private fun drawSegments(canvas: Canvas, c: Char, x: Float, y: Float, size: Float) {
        val mask = segments[c - '0']
        val r = size * .032f
        val w = size * .183f
        val h = size * .32f
        fun bar(bit: Int, left: Float, top: Float, right: Float, bottom: Float) {
            if (mask and bit != 0) canvas.drawRoundRect(x + left, y + top, x + right, y + bottom, r, r, ink)
        }
        // Clockwise from the top, then the middle bar.
        bar(1, -w + r, -h - r, w - r, -h + r)
        bar(2, w - r, -h + r, w + r, -r)
        bar(4, w - r, r, w + r, h - r)
        bar(8, -w + r, h - r, w - r, h + r)
        bar(16, -w - r, r, -w + r, h - r)
        bar(32, -w - r, -h + r, -w + r, -r)
        bar(64, -w + r, -r, w - r, r)
    }

    private companion object {
        val segments = intArrayOf(0x3f, 0x06, 0x5b, 0x4f, 0x66, 0x6d, 0x7d, 0x07, 0x7f, 0x6f)
    }
}

internal class Tile(
    context: Context, val title: String, private val bitmap: Bitmap?, private val fallback: Symbol,
    private val u: Float, private val side: Float, private val palette: Palette, private val pinned: Boolean
) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 17.5f * u
        setShadowLayer(5 * u, 0f, 2 * u, 0xa0000000.toInt())
    }
    private val bounds = RectF()
    private val mask = Path()
    private val glass = LinearGradient(0f, 0f, side * u, side * u, 0x45ffffff, 0x14ffffff, Shader.TileMode.CLAMP)
    private var shortName = ""
    init { contentDescription = title }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shortName = TextUtils.ellipsize(title, label, w - 8 * u, TextUtils.TruncateAt.END).toString()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = (side / 2 + 13) * u
        val half = side * u / 2
        val radius = half * .47f
        bounds.set(cx - half, cy - half, cx + half, cy + half)
        if (isFocused) {
            bounds.inset(-6*u, -6*u)
            ink.style = Paint.Style.STROKE
            ink.color = palette.accent.alpha(80)
            ink.strokeWidth = 8*u
            canvas.drawRoundRect(bounds, radius + 6*u, radius + 6*u, ink)
            ink.strokeWidth = 3*u
            ink.color = Color.WHITE
            canvas.drawRoundRect(bounds, radius + 6*u, radius + 6*u, ink)
            bounds.inset(6*u, 6*u)
        }
        ink.style = Paint.Style.FILL
        ink.color = Color.WHITE
        if (bitmap != null) {
            mask.rewind()
            mask.addRoundRect(bounds, radius, radius, Path.Direction.CW)
            canvas.withClip(mask) { drawBitmap(bitmap, null, bounds, ink) }
        } else {
            ink.shader = glass
            canvas.drawRoundRect(bounds, radius, radius, ink)
            ink.shader = null
            fallback.draw(canvas, cx, cy, half * .91f, Color.WHITE)
        }
        ink.style = Paint.Style.STROKE
        ink.color = if (bitmap == null) 0x62ffffff else 0x26ffffff
        ink.strokeWidth = u
        canvas.drawRoundRect(bounds, radius, radius, ink)
        if (isPressed) {
            ink.style = Paint.Style.FILL
            ink.color = 0x48ffffff
            canvas.drawRoundRect(bounds, radius, radius, ink)
        }
        if (pinned) {
            ink.style = Paint.Style.FILL
            ink.color = palette.accent
            canvas.drawCircle(bounds.right - 5*u, bounds.top + 5*u, 12*u, ink)
            Symbol.CHECK.draw(canvas, bounds.right - 5*u, bounds.top + 5*u, 16*u, palette.dark)
        }
        label.color = if (isFocused) Color.WHITE else 0xefffffff.toInt()
        canvas.drawText(shortName, cx, bounds.bottom + 32*u, label)
    }
}
