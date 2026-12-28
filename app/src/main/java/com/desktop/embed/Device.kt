package com.desktop.embed

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.text.format.Formatter
import android.util.LruCache
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import java.text.Collator
import java.util.Locale

internal data class App(
    val component: ComponentName, val name: String, val category: String,
    val icon: Bitmap?, val system: Boolean
) {
    val id: String get() = component.packageName
    fun intent(): Intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        .setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
}

internal class Catalog(private val context: Context) {
    private val pm = context.packageManager
    private val icons = LruCache<ComponentName, Bitmap>(96)
    private val iconSize = if (context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true) 96 else 160
    private val pixels = IntArray(iconSize * iconSize)

    // Prefer the TV entry when an application publishes both phone and TV activities.
    @Suppress("DEPRECATION")
    fun load(invalidate: Boolean): List<App> {
        if (invalidate) icons.evictAll()
        val apps = linkedMapOf<String, App>()
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (info in pm.queryIntentActivities(intent, 0)) {
                val activity = info.activityInfo ?: continue
                val id = activity.packageName
                if (!activity.exported || id == context.packageName || id in apps) continue
                val component = ComponentName(id, activity.name)
                val name = runCatching { info.loadLabel(pm).toString().trim() }.getOrNull().orEmpty()
                val icon = icons.get(component) ?: runCatching { icon(info) }.getOrNull()?.also {
                    icons.put(component, it)
                }
                apps[id] = App(component, name.ifBlank { id }, category, icon,
                    activity.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0)
            }
        }
        val collator = Collator.getInstance(Locale.CHINA)
        return apps.values.sortedWith { a, b -> collator.compare(a.name, b.name) }
    }

    private fun icon(info: ResolveInfo): Bitmap {
        val drawable = info.loadIcon(pm).mutate()
        val size = iconSize
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        if (Build.VERSION.SDK_INT >= 26 && drawable is AdaptiveIconDrawable) {
            // Use the same mask for all adaptive icons, including on vendor TV firmware.
            listOfNotNull(drawable.background, drawable.foreground).forEach {
                it.setBounds(-size / 4, -size / 4, size * 5 / 4, size * 5 / 4)
                it.draw(canvas)
            }
        } else {
            val w = drawable.intrinsicWidth.coerceAtLeast(1)
            val h = drawable.intrinsicHeight.coerceAtLeast(1)
            val scale = size * .84f / maxOf(w, h)
            val x = (size - w * scale).toInt() / 2
            val y = (size - h * scale).toInt() / 2
            drawable.setBounds(x, y, size - x, size - y)
            drawable.draw(canvas)
            legacyBackground(bitmap, canvas, info.activityInfo.packageName)
        }
        return bitmap
    }

    // Older TV icons can be plain white glyphs. Sample visible pixels so the
    // background contrasts with the artwork without tinting the app's own logo.
    private fun legacyBackground(bitmap: Bitmap, canvas: Canvas, id: String) {
        val side = bitmap.width
        bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
        var luminance = 0
        var count = 0
        for (i in pixels.indices step 9) {
            val p = pixels[i]
            if (Color.alpha(p) < 100) continue
            luminance += (Color.red(p) * 3 + Color.green(p) * 6 + Color.blue(p)) / 10
            count++
        }
        val background = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
            if (luminance > count * 149) {
                val hue = ((id.hashCode() * 137) and Int.MAX_VALUE) % 360
                val a = Color.HSVToColor(floatArrayOf(hue.toFloat(), .68f, .78f))
                val b = Color.HSVToColor(floatArrayOf((hue + 24f) % 360, .89f, .52f))
                shader = LinearGradient(0f, 0f, side * .50f, side.toFloat(), a, b, Shader.TileMode.CLAMP)
            } else color = 0xffeef3fa.toInt()
        }
        canvas.drawPaint(background)
    }
}

internal class DesktopPrefs(context: Context) {
    private val data = context.getSharedPreferences("desktop", Context.MODE_PRIVATE)
    private val records = context.getSharedPreferences("recent", Context.MODE_PRIVATE)
    fun get(key: String, fallback: Int = 0) = data.getInt(key, fallback)
    fun put(key: String, value: Int) = data.edit { putInt(key, value) }
    fun clock() = ClockStyle(
        get("hour") == 0, get("seconds") == 1, get("date"),
        ClockPosition.entries.getOrElse(get("clockPosition")) { ClockPosition.CENTER },
        ClockFont.entries.getOrElse(get("clockFont")) { ClockFont.LIGHT }
    )
    // New installs (and upgrades without these keys) apply the app wallpaper to both scopes.
    fun wallpaperOnHome() = get("wallpaperHome", 1) != 0
    fun wallpaperOnBackground() = get("wallpaperBackground", 1) != 0

    fun pins(apps: List<App>): List<String> {
        val installed = apps.map { it.id }.toSet()
        val stored = data.getString("pins", null)
        if (stored != null) return stored.split('|').filter { it in installed }
        val groups = listOf("video|youtube|jetstream|视频|影视|电视|movie|player", "music|音乐", "gallery|photos|相册|图库",
            "chrome|浏览器|\\.browser$", "documentsui|文件|filemanager", "market|商店|vending", "calendar|日历",
            "clock|时钟", "camera|相机", "settings|设置")
        val defaults = groups.mapNotNull { pattern ->
            val regex = Regex(pattern, RegexOption.IGNORE_CASE)
            apps.firstOrNull { regex.containsMatchIn(it.id) || regex.containsMatchIn(it.name) }?.id
        }
        val result = (defaults + installed).distinct().take(6)
        if (result.isNotEmpty()) savePins(result)
        return result
    }

    fun savePins(pins: List<String>) = data.edit { putString("pins", pins.joinToString("|")) }
    fun launched(app: App) = records.edit { putLong(app.id, System.currentTimeMillis()) }
    fun clearRecent() {
        data.edit { putLong("cleared", System.currentTimeMillis()) }
        records.edit { clear() }
    }

    @Suppress("DEPRECATION")
    fun recent(context: Context, apps: List<App>): List<App> {
        val now = System.currentTimeMillis()
        val start = maxOf(data.getLong("cleared", 0), now - 86_400_000L)
        val used = records.all.mapValues { it.value as Long }.toMutableMap()
        if (context.usageAllowed()) runCatching {
            val events = context.getSystemService(UsageStatsManager::class.java)?.queryEvents(start, now)
            val event = UsageEvents.Event()
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    used[event.packageName] = maxOf(used[event.packageName] ?: 0L, event.timeStamp)
                }
            }
        }
        val byId = apps.associateBy { it.id }
        return recentPackages(used, byId.keys, start).mapNotNull { byId[it] }
    }
}

@Suppress("DEPRECATION")
internal fun Context.usageAllowed() = runCatching {
    getSystemService(AppOpsManager::class.java)?.checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName
    ) == AppOpsManager.MODE_ALLOWED
}.getOrDefault(false)

@Suppress("DEPRECATION")
internal fun Context.requestCleanup(apps: List<App>): Int {
    if (Build.VERSION.SDK_INT >= 34) return 0
    val manager = getSystemService(ActivityManager::class.java) ?: return 0
    return apps.count { app -> !app.system && runCatching { manager.killBackgroundProcesses(app.id) }.isSuccess }
}

internal fun Context.availableMemory(): String? = runCatching {
    val info = ActivityManager.MemoryInfo()
    val manager = getSystemService(ActivityManager::class.java) ?: return null
    manager.getMemoryInfo(info)
    val free = Formatter.formatShortFileSize(this, info.availMem)
    val total = Formatter.formatShortFileSize(this, info.totalMem)
    "可用内存  $free / $total"
}.getOrNull()

internal data class Network(val icon: Symbol, val label: String)

internal fun Context.network(): Network = runCatching {
    val manager = getSystemService(ConnectivityManager::class.java)
    val caps = manager?.getNetworkCapabilities(manager.activeNetwork) ?: return Network(Symbol.OFFLINE, "未连接")
    val (icon, name) = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Symbol.LAN to "有线网络"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Symbol.WIFI to "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Symbol.LAN to "移动网络"
        else -> Symbol.LAN to "网络"
    }
    val state = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "已连接" else "受限"
    Network(icon, "$name $state")
}.getOrDefault(Network(Symbol.OFFLINE, "网络未知"))
