package com.desktop.embed

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.core.net.toUri

internal fun DesktopUi.home() {
    val apps = host.apps.associateBy { it.id }
    val shortcuts = host.pins.mapNotNull { apps[it] }
    initial = "pin0"
    button("recent", "后台管理", Symbol.RECENT, edge, 35, 148) { host.go(Page.RECENT) }
    val network = surface.place(frame(), width - edge - 261, 35, 187, 50)
    network.background = highlight(25, 0, 0)
    networkIcon = network.symbol(Symbol.WIFI, 12, 12, 26)
    networkText = network.text("", 18f, 48, 0, 139, 50, bold = true)
    register(network, "network") { host.go(Page.NETWORK) }
    surface.place(View(host).apply { setBackgroundColor(0x55ffffff) }, width - edge - 67, 48, 1, 24)
    button("setup", "", Symbol.GEAR, width - edge - 50, 35, 50) { host.go(Page.SETTINGS) }
        .contentDescription = "桌面设置"

    clockBlock(edge, ((height - 80) * .36f).toInt(), inner)

    val y = height - 246
    val visible = minOf(7, (inner - 44) / 131)
    val step = minOf(145, (inner - 44) / visible)
    val count = shortcuts.size + 1
    val span = minOf(visible, count) * step
    // Use normal child clipping here so the scrolling row stays between the arrows.
    val strip = surface.place(FrameLayout(host), mid - span / 2 - 22, y, span + 44, 178)
    strip.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(palette.accent.alpha(48), palette.dark.alpha(105), palette.dark.alpha(159))).apply {
        cornerRadius = 36 * u
        setStroke(maxOf(px(1), 1), 0x37ffffff)
    }
    val row = frame()
    dock = strip.place(HorizontalScrollView(host).apply {
        isHorizontalScrollBarEnabled = false
        isFocusable = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(row, px(step * count), px(170))
    }, 22, 4, span, 170)
    if (count > visible) {
        val left = strip.symbol(Symbol.LEFT, 4, 78, 22, muted)
        val right = strip.symbol(Symbol.RIGHT, span + 18, 78, 22, muted)
        left.visibility = View.INVISIBLE
        dock?.setOnScrollChangeListener { v, _, _, _, _ ->
            onListScrolled()
            left.visibility = if (v.canScrollHorizontally(-1)) View.VISIBLE else View.INVISIBLE
            right.visibility = if (v.canScrollHorizontally(1)) View.VISIBLE else View.INVISIBLE
        }
    }
    for (i in 0 until count) {
        val app = shortcuts.getOrNull(i)
        val name = app?.name ?: if (host.loaded) "添加应用" else "正在加载"
        val tile = row.place(Tile(host, name, app?.icon, Symbol.PLUS, u, 87f, palette, false),
            step * i, 13, step, 146)
        register(tile, "pin$i", { if (host.loaded) host.edit(i) }) {
            if (app != null) host.launch(app) else if (host.loaded) host.edit(i)
        }
        routes("pin$i") { code ->
            when (code) {
                LEFT -> if (i > 0) focus("pin${i-1}") else host.go(Page.RECENT)
                RIGHT -> if (i < count-1) focus("pin${i+1}") else focus("setup")
                UP -> host.go(Page.DRAWER)
                DOWN -> focus("setup")
            }
        }
    }
    val drawer = surface.place(frame(), mid - 84, height - 61, 168, 49)
    drawer.symbol(Symbol.UP, 30, 13, 23)
    drawer.text("全部应用", 18f, 62, 0, 98, 49).letterSpacing = .08f
    drawer.setOnClickListener { host.go(Page.DRAWER) }
    for (key in listOf("setup", "recent", "network")) routes(key) { code ->
        when (code) {
            UP -> host.go(Page.DRAWER)
            DOWN -> focus("pin0")
            LEFT -> when (key) {
                "setup" -> focus("network")
                "network" -> focus("recent")
                else -> host.go(Page.RECENT)
            }
            RIGHT -> when (key) {
                "recent" -> focus("network")
                "network" -> focus("setup")
                else -> focus("pin0")
            }
        }
    }
}

internal fun DesktopUi.header(title: String, subtitle: String) {
    button("back", "", Symbol.BACK, edge, 51, 52, 52) { host.back() }.contentDescription = "返回"
    surface.text(title, 36f, edge + 76, 42, inner - 80, 53, bold = true)
    surface.text(subtitle, 17.5f, edge + 77, 97, inner - 80, 30, muted)
    surface.place(View(host).apply { setBackgroundColor(0x34ffffff) }, edge, 150, inner, 1)
}

internal fun DesktopUi.drawer() {
    val picking = host.page == Page.PICKER
    val editing = picking && host.selectedSlot < host.pins.size
    val apps = if (picking && !editing) host.apps.filterNot { it.id in host.pins } else host.apps
    val description = when {
        editing -> "选择应用来替换，选择已添加的应用可交换位置"
        picking -> "选择一个应用，添加到桌面快捷栏"
        else -> "${apps.size} 个应用   ·   长按确定键或图标可添加到桌面"
    }
    header(if (picking) "设置快捷方式" else "全部应用", description)
    if (editing) button("remove", "移除快捷方式", Symbol.REMOVE, width - edge - 191, 57, 191) { host.choose(null) }
    val first = if (apps.isEmpty()) "back" else "app0"
    initial = first
    routes("back") { key -> when (key) {
        RIGHT -> focus(if (editing) "remove" else first)
        DOWN -> focus(first)
        LEFT -> host.back()
    } }
    routes("remove") { key -> if (key == LEFT) focus("back") else if (key == DOWN) focus(first) }
    if (apps.isEmpty()) {
        val text = when {
            !host.loaded -> "正在读取应用…"
            picking -> "所有应用都已在桌面上"
            else -> "未找到可启动的应用"
        }
        surface.text(text, 24f, 0, height / 2, width, 50, muted, center)
        return
    }
    appGrid(apps, 177, height - 211, "back", if (editing) "remove" else "back")
}

private fun DesktopUi.appGrid(apps: List<App>, top: Int, room: Int, before: String, above: String) {
    val columns = minOf(7, inner / 139)
    val step = inner / columns
    val itemHeight = 162
    val list = frame()
    grid = surface.place(ScrollView(host).apply {
        isFocusable = false
        setOnScrollChangeListener { _, _, _, _, _ -> onListScrolled() }
        isVerticalScrollBarEnabled = apps.size * itemHeight / columns > room
        addView(list, px(inner), px((apps.size + columns - 1) / columns * itemHeight))
    }, edge, top, inner, room)
    apps.forEachIndexed { i, app ->
        val pinned = host.page != Page.RECENT && app.id in host.pins
        val tile = list.place(Tile(host, app.name, app.icon, Symbol.HOME, u, 84f, palette, pinned),
            i % columns * step, i / columns * itemHeight, step, itemHeight)
        register(tile, "app$i", hold = when (host.page) {
            Page.RECENT -> ({
                host.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${app.id}".toUri()))
            })
            Page.DRAWER -> ({
                if (pinned) host.toast("已在桌面快捷栏") else {
                    host.selectedSlot = host.pins.size
                    host.choose(app)
                }
            })
            else -> null
        }) {
            if (host.page == Page.PICKER) host.choose(app) else host.launch(app)
        }
        routes("app$i") { key -> when (key) {
            LEFT -> focus(if (i == 0) before else "app${i-1}")
            RIGHT -> if (i < apps.lastIndex) focus("app${i+1}") else if (host.page == Page.RECENT) host.back()
            UP -> if (i >= columns) focus("app${i-columns}") else focus(if (i == 0) before else above)
            DOWN -> {
                val next = below(i, columns, apps.size)
                when {
                    next != null -> focus("app$next")
                    host.page == Page.DRAWER -> host.back()
                    host.page == Page.RECENT -> focus("manage")
                }
            }
        } }
    }
}

internal fun DesktopUi.backgroundApps() {
    val history = host.recent
    val granted = host.usageAllowed()
    header("后台管理", if (granted) "近 24 小时使用的应用，不代表仍在运行" else "近 24 小时从桌面打开的应用，不代表仍在运行")
    val clean = if (history.isEmpty()) "manage" else "clean"
    val first = if (history.isEmpty()) "manage" else "app0"
    initial = clean
    val cleanup = button("clean", "清理后台", Symbol.CLEAN, width - edge - 157, 58, 157, solid = true) {
        if (history.isNotEmpty()) host.go(Page.CLEAN)
    }
    cleanup.isEnabled = history.isNotEmpty()
    cleanup.alpha = if (cleanup.isEnabled) 1f else .45f
    surface.text("最近使用", 23f, edge + 5, 168, 174, 48, bold = true)
    host.availableMemory()?.let { surface.text(it, 17f, edge + 133, 168, inner - 414, 48, palette.accent) }
    if (history.isNotEmpty()) surface.text("长按应用可打开系统详情", 17f, width - edge - 280, 168, 280, 48, muted, end)
    if (history.isNotEmpty()) appGrid(history, 233, height - 352, "back", clean)
    else {
        surface.symbol(Symbol.RECENT, mid - 35, height / 2 - 23, 70, palette.accent)
        surface.text("暂无最近使用的应用", 23f, 0, height / 2 + 65, width, 42, muted, center)
    }
    val foot = height - 91
    if (!granted) button("access", "允许查看使用记录", Symbol.CLOCK, edge, foot, 221) {
        host.open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:${host.packageName}".toUri()),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }
    button("manage", "系统应用管理", Symbol.OPEN, if (!granted) edge + 237 else edge, foot, 193) {
        host.open(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    }
    button("home", "回到桌面", Symbol.RIGHT, width - edge - 157, foot, 157) { host.back() }
    routes("back") { key -> if (key == RIGHT) focus(clean) else if (key == DOWN) focus(first) }
    routes("clean") { key -> when (key) {
        RIGHT -> host.back()
        DOWN -> focus(first)
        LEFT -> focus("back")
        UP -> focus("manage")
    } }
    routes("access") { key -> if (key == RIGHT) focus("manage") else if (key == UP) focus("back") }
    routes("manage") { key -> when (key) {
        LEFT -> focus(if (!granted) "access" else "back")
        RIGHT -> if (history.isEmpty()) host.back() else focus("home")
        UP -> focus(if (history.isEmpty()) "back" else clean)
    } }
    routes("home") { key -> if (key == LEFT) focus("manage") else if (key == RIGHT) host.back() else focus(clean) }
}

internal fun DesktopUi.confirmCleanup() {
    val top = height / 2 - 167
    surface.place(frame().apply { background = shape(palette.dark.alpha(226), 32, 0x37ffffff) }, mid-342, top, 684, 334)
    surface.symbol(Symbol.CLEAN, mid - 22, top + 30, 44, palette.accent)
    surface.text("清理后台", 30f, 0, top + 83, width, 51, align = center, bold = true)
    val modern = Build.VERSION.SDK_INT >= 34
    val note = if (modern) "系统限制了结束其他应用的权限。这里只会清空桌面记录。"
        else "将清空记录，并请求系统回收最近使用的非系统应用进程。"
    surface.text(note, 18f, 0, top + 143, width, 35, muted, center)
    surface.text(if (modern) "如需停止应用，请在系统应用管理中操作。" else "系统决定是否执行清理，请先保存工作。",
        18f, 0, top + 178, width, 33, muted, center)
    button("cancel", "取消", Symbol.BACK, mid-282, top+245, 143) { host.back() }
    button("manage", "系统应用管理", Symbol.OPEN, mid-122, top+245, 194) {
        host.open(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    }
    button("confirm", if (modern) "清空记录" else "确认清理", Symbol.CLEAN, mid+89, top+245, 185, solid = true) { host.clean() }
    initial = "confirm"
    val keys = listOf("cancel", "manage", "confirm")
    keys.forEachIndexed { i, name -> routes(name) { key -> focus(keys[(i + if (key == LEFT || key == UP) 2 else 1) % 3]) } }
}
