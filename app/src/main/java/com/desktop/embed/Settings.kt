package com.desktop.embed

import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import java.io.File
import java.util.Date

private class Option(
    val title: String, val value: String, val icon: Symbol,
    val chosen: Boolean = false, val tint: Int? = null, val toggle: Boolean = false, val action: () -> Unit
)

private fun DesktopUi.set(key: String, index: Int, option: Int = index) {
    prefs.put(key, index)
    render("option$option")
}

private fun DesktopUi.options(): List<Option> {
    val wallpaper = prefs.get("wallpaper")
    val clock = prefs.clock()
    val hour = if (clock.use24) "24 小时制" else "12 小时制"
    return when (host.page) {
        Page.SETTINGS -> listOf(
            Option("网络设置", "", Symbol.WIFI) { host.go(Page.NETWORK) },
            Option("桌面主题", palette.name, Symbol.PALETTE) { host.go(Page.THEME, "option${prefs.get("theme")}") },
            Option("时间与日期", hour, Symbol.CLOCK) { host.go(Page.TIME) },
            Option("背景壁纸", wallpapers.getOrNull(wallpaper)?.name ?: "本地图片", Symbol.PHOTO) {
                host.go(Page.WALLPAPER, "option$wallpaper")
            },
            Option("默认桌面", if (host.isDefaultHome()) "岚境桌面" else "设置 Home 键", Symbol.HOME) { host.requestHome() },
            Option("安卓系统设置", "", Symbol.GEAR) { host.open(Intent(Settings.ACTION_SETTINGS)) }
        )
        Page.NETWORK -> listOf(
            Option("Wi-Fi 设置", "", Symbol.WIFI) {
                host.open(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            },
            Option("以太网设置", "", Symbol.LAN) {
                host.open(Intent("android.settings.ETHERNET_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS),
                    Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            },
            Option("网络与互联网", "", Symbol.OPEN) {
                host.open(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            }
        )
        Page.THEME -> palettes.mapIndexed { i, p ->
            Option(p.name, "", Symbol.PALETTE, i == prefs.get("theme"), p.accent) { set("theme", i) }
        }
        Page.TIME -> listOf(
            Option("时间格式", hour, Symbol.CLOCK) { set("hour", 1 - prefs.get("hour"), 0) },
            Option("显示秒数", if (clock.seconds) "开启" else "关闭", Symbol.CLOCK) {
                set("seconds", 1 - prefs.get("seconds"), 1)
            },
            Option("日期格式", clock.day(Date()).substringBefore("   ·"), Symbol.RECENT) {
                set("date", (clock.dateMode + 1) % 3, 2)
            },
            Option("时钟位置", clock.position.title, Symbol.ALIGN) {
                set("clockPosition", (clock.position.ordinal + 1) % ClockPosition.entries.size, 3)
            },
            Option("时钟字体", clock.font.title, Symbol.FONT) {
                set("clockFont", (clock.font.ordinal + 1) % ClockFont.entries.size, 4)
            },
            Option("系统日期和时间", "", Symbol.OPEN) { host.open(Intent(Settings.ACTION_DATE_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
        )
        Page.WALLPAPER -> buildList {
            wallpapers.forEachIndexed { i, item ->
                add(Option(item.name, "", Symbol.PHOTO, i == wallpaper) { host.setWallpaper(i) })
            }
            if (File(host.filesDir, "wallpaper.jpg").exists()) {
                add(Option("本地图片", "", Symbol.PHOTO, wallpaper == CUSTOM) { host.setWallpaper(CUSTOM) })
            }
            add(Option("选择本地图片", "", Symbol.PLUS) { host.selectImage() })
            fun state(on: Boolean) = if (on) "开启" else "关闭"
            val homeIndex = size
            add(Option("主页", state(prefs.wallpaperOnHome()), Symbol.HOME, toggle = true) {
                set("wallpaperHome", if (prefs.wallpaperOnHome()) 0 else 1, homeIndex)
            })
            val backgroundIndex = size
            add(Option("背景", state(prefs.wallpaperOnBackground()), Symbol.PHOTO, toggle = true) {
                set("wallpaperBackground", if (prefs.wallpaperOnBackground()) 0 else 1, backgroundIndex)
            })
        }
        else -> emptyList()
    }
}

internal fun DesktopUi.settings() {
    val page = host.page
    val options = options()
    val (title, detail) = when (page) {
        Page.TIME -> "时间与日期" to "点按或按确定键切换"
        Page.NETWORK -> "网络设置" to ""
        Page.WALLPAPER -> "背景壁纸" to "选择壁纸并设置应用范围"
        Page.THEME -> "桌面主题" to "更改桌面配色与焦点颜色"
        else -> "桌面设置" to "岚境桌面"
    }
    val wide = inner >= 990
    val formWidth = if (wide) 580 else inner
    val formLeft = width - edge - formWidth
    val step = if (wide) minOf(92, (height - 88) / options.size) else minOf(80, (height - 218) / options.size)
    val top = if (wide) (height - options.size * step) / 2 else 175
    val rowHeight = step - 12
    val panel = surface.place(frame(), formLeft - 24, top - 22, formWidth + 48, step * options.size + 32)
    panel.background = shape(palette.dark.alpha(if (page == Page.WALLPAPER) 225 else 135), 33, 0x2affffff)
    val backY = if (wide) 73 else 43
    button("back", "", Symbol.BACK, edge, backY, 52, 52) { host.back() }.contentDescription = "返回"
    initial = "option0"
    routes("back") { code -> when (code) {
        LEFT -> host.back()
        DOWN, RIGHT -> focus(initial)
    } }
    val textLeft = if (wide) edge else edge + 72
    val y = if (!wide) 35 else if (page == Page.TIME) height / 2 - 145 else height / 2 - 81
    val textWidth = if (wide) inner - formWidth - 40 else inner - 86
    surface.text(title, if (wide) 48f else 35f, textLeft, y, textWidth, 66, bold = true).apply {
        setShadowLayer(9*u, 0f, 3*u, 0x66000000)
    }
    val subtitle = surface.text(detail, 20f, textLeft + 2, y + 70, textWidth, 36, Color.WHITE).apply {
        setShadowLayer(7*u, 0f, 2*u, 0x88000000.toInt())
    }
    if (page == Page.TIME) {
        val previewX = if (wide) textLeft else edge + 316
        val previewY = if (wide) y + 134 else 18
        val previewWidth = if (wide) textWidth else inner - 316
        val previewHeight = if (wide) 158 else 120
        surface.place(View(host).apply { background = shape(palette.dark.alpha(132), 24, 0x36ffffff) },
            previewX, previewY, previewWidth, previewHeight)
        val space = previewWidth - 36
        clockBlock(previewX + 18, previewY + if (wide) 71 else 52, space,
            minOf(if (wide) .53f else .42f, space / 925f))
    }
    if (page == Page.NETWORK) networkText = subtitle
    options.forEachIndexed { i, option ->
        val key = "option$i"
        val row = surface.place(frame(), formLeft, top + i * step, formWidth, rowHeight)
        row.background = highlight(19, if (option.chosen) palette.accent.alpha(54) else 0x12ffffff, 0x14ffffff)
        if (option.tint != null) {
            row.place(View(host).apply { background = shape(option.tint, 17, 0x45ffffff) }, 23, rowHeight/2 - 16, 32, 32)
        } else if (page == Page.WALLPAPER && i < wallpapers.size) {
            row.place(ImageView(host).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(wallpapers[i].thumbnail)
                background = shape(Color.BLACK, 7)
                clipToOutline = true
            }, 18, rowHeight/2 - 20, 65, 40)
        } else {
            val icon = row.symbol(option.icon, 25, rowHeight/2 - 14, 28, palette.accent)
            if (page == Page.SETTINGS && i == 0) networkIcon = icon
        }
        row.text(option.title, 22f, if (page == Page.WALLPAPER) 104 else 76, 0, 226, rowHeight, bold = true)
        val descWidth = if (option.toggle) formWidth - 372 else formWidth - 347
        val desc = row.text(option.value, 18f, 282, 0, descWidth, rowHeight, muted, end)
        if (page == Page.SETTINGS && i == 0) networkText = desc
        val external = option.icon == Symbol.OPEN || page == Page.NETWORK || (page == Page.SETTINGS && i >= 4)
        if (option.toggle) {
            val on = option.value == "开启"
            val track = row.place(frame(), formWidth - 78, rowHeight/2 - 15, 52, 30)
            track.background = shape(if (on) palette.accent else 0x33ffffff, 15)
            track.place(View(host).apply {
                background = shape(if (on) palette.dark else 0xccffffff.toInt(), 11)
            }, if (on) 26 else 4, 4, 22, 22)
        } else {
            val arrow = when {
                option.chosen -> Symbol.CHECK
                external -> Symbol.OPEN
                else -> Symbol.RIGHT
            }
            row.symbol(arrow, formWidth - 45, rowHeight/2 - 11, 22, if (option.chosen) palette.accent else muted)
        }
        register(row, key, press = option.action)
        routes(key) { code -> when (code) {
            LEFT -> host.back()
            RIGHT -> if (!external && option.icon != Symbol.PLUS) option.action()
            UP -> focus(if (i == 0) "back" else "option${i-1}")
            DOWN -> if (i < options.lastIndex) focus("option${i+1}")
        } }
    }
}
