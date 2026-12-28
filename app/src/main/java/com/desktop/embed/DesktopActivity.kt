package com.desktop.embed

import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.Executors
import kotlin.math.abs

internal enum class Page { HOME, DRAWER, RECENT, PICKER, CLEAN, SETTINGS, THEME, TIME, WALLPAPER, NETWORK }

class DesktopActivity : ComponentActivity() {
    internal val prefs by lazy { DesktopPrefs(this) }
    internal var apps: List<App> = emptyList()
        private set
    internal var pins: List<String> = emptyList()
        private set
    internal var recent: List<App> = emptyList()
        private set
    internal var loaded = false
        private set
    internal var selectedSlot = 0
    internal var page = Page.HOME
        private set
    private val catalog by lazy { Catalog(applicationContext) }
    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var ui: DesktopUi
    private var active = false
    private var revision = 0
    private var wallpaperRevision = 0
    private var previousFocus = mutableMapOf<Page, String>()
    private var pressed: View? = null
    private var startX = 0f
    private var startY = 0f
    private var networkOrigin = Page.SETTINGS
    private var gesturePage: Page? = null
    private var skipTouch = false
    private var allowSwipeToRecent = false
    private var allowSwipeToHome = false

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && uri.scheme == "content") setWallpaper(CUSTOM, uri)
    }
    // RequestRoleActivity uses getCallingPackage(), which requires a result contract.
    private val homeRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            go(Page.HOME, "pin0")
            toast("已设为默认桌面")
        } else if (page == Page.SETTINGS) {
            ui.render("option4")
        }
    }
    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) || intent.action != Intent.ACTION_PACKAGE_REMOVED) {
                refresh(true)
            }
        }
    }
    private val timeChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = ui.updateClock()
    }
    private val networkChanges = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) = changed()
        override fun onCapabilitiesChanged(network: android.net.Network, caps: NetworkCapabilities) = changed()
        override fun onLost(network: android.net.Network) = changed()
        private fun changed() { handler.post { if (active) ui.updateNetwork() } }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            ui.tick()
            if (Build.VERSION.SDK_INT < 24 && System.currentTimeMillis() / 1000 % 5 == 0L) ui.updateNetwork()
            handler.postDelayed(this, 1010L - System.currentTimeMillis() % 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ui = DesktopUi(this)
        setContentView(ui.root)
        ui.root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) ui.render(ui.focusKey)
        }
        setWallpaper(prefs.get("wallpaper"))
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })
        ContextCompat.registerReceiver(this, packageChanges, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) {
            selectedSlot = 0
            previousFocus.clear()
            go(Page.HOME, "pin0")
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        } else releasePress()
    }

    override fun onResume() {
        super.onResume()
        active = true
        ContextCompat.registerReceiver(this, timeChanges, IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= 24) runCatching {
            getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networkChanges)
        }
        ui.updateNetwork()
        ui.updateClock()
        tick.run()
        refresh(false)
    }

    override fun onPause() {
        active = false
        handler.removeCallbacks(tick)
        releasePress()
        unregisterReceiver(timeChanges)
        if (Build.VERSION.SDK_INT >= 24) runCatching {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkChanges)
        }
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(packageChanges)
        handler.removeCallbacksAndMessages(null)
        io.shutdownNow()
        super.onDestroy()
    }

    private fun refresh(invalidate: Boolean) {
        val ticket = ++revision
        io.execute {
            val list = runCatching { catalog.load(invalidate) }.getOrNull()
            val history = list?.let { prefs.recent(applicationContext, it) }.orEmpty()
            handler.post {
                if (isDestroyed || ticket != revision) return@post
                if (list == null) {
                    toast("无法读取应用列表，请稍后重试")
                    return@post
                }
                val refreshUi = !loaded || list != apps || page in listOf(Page.RECENT, Page.SETTINGS, Page.CLEAN)
                apps = list
                recent = history
                pins = prefs.pins(list)
                loaded = true
                if (refreshUi) ui.render(ui.focusKey)
            }
        }
    }

    internal fun go(target: Page, key: String? = null) {
        releasePress()
        val last = page
        if (target == Page.NETWORK && last != target) networkOrigin = last
        if (last != target) previousFocus[last] = ui.focusKey
        page = target
        ui.render(key, last)
    }

    internal fun back() {
        when (page) {
            Page.HOME -> if (isDefaultHome()) go(Page.HOME, "pin0") else moveTaskToBack(true)
            Page.CLEAN -> go(Page.RECENT, "clean")
            Page.NETWORK -> go(networkOrigin, previousFocus[networkOrigin])
            Page.DRAWER, Page.RECENT, Page.PICKER, Page.SETTINGS -> go(Page.HOME, previousFocus[Page.HOME])
            else -> go(Page.SETTINGS, previousFocus[Page.SETTINGS])
        }
    }

    internal fun launch(app: App) {
        if (open(app.intent())) prefs.launched(app) else refresh(true)
    }

    internal fun edit(slot: Int) {
        selectedSlot = slot
        go(Page.PICKER)
    }

    internal fun choose(app: App?) {
        pins = editPins(pins, selectedSlot, app?.id)
        prefs.savePins(pins)
        go(Page.HOME, "pin${selectedSlot.coerceAtMost(pins.size)}")
    }

    internal fun clean() {
        val candidates = recent
        prefs.clearRecent()
        revision++
        recent = emptyList()
        go(Page.RECENT)
        // Avoid blocking input on a sequence of calls into ActivityManager.
        io.execute {
            val requests = applicationContext.requestCleanup(candidates)
            handler.post {
                if (active) toast(if (requests == 0) "已清空桌面记录" else "已清空记录，已向系统提交 $requests 个清理请求")
            }
        }
    }

    internal fun setWallpaper(index: Int, uri: Uri? = null) {
        val ticket = ++wallpaperRevision
        io.execute {
            val bitmap = runCatching {
                if (uri == null) wallpaperBitmap(index) else importWallpaper(uri)
            }.getOrNull()
            handler.post {
                if (isDestroyed || ticket != wallpaperRevision) return@post
                if (bitmap == null) {
                    toast("图片读取失败，请尝试其他图片")
                    if (ui.wallpaper.drawable == null && index != 0) setWallpaper(0)
                    return@post
                }
                prefs.put("wallpaper", index)
                ui.wallpaper.setImageBitmap(bitmap)
                ui.updateShade()
                if (page == Page.WALLPAPER) ui.render("option$index")
            }
        }
    }

    internal fun selectImage() {
        runCatching { picker.launch("image/*") }.onFailure { toast("未安装可用的图片选择器") }
    }

    private fun tryOpen(intent: Intent) = runCatching { startActivity(intent) }.isSuccess

    internal fun open(vararg intents: Intent): Boolean = intents.any(::tryOpen).also {
        if (!it) toast("此设备不支持该操作")
    }

    @Suppress("DEPRECATION")
    internal fun isDefaultHome(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == packageName
    }

    internal fun requestHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            val request = runCatching {
                getSystemService(RoleManager::class.java)?.takeIf {
                    it.isRoleAvailable(RoleManager.ROLE_HOME) && !it.isRoleHeld(RoleManager.ROLE_HOME)
                }?.createRequestRoleIntent(RoleManager.ROLE_HOME)
            }.getOrNull()
            if (request != null && runCatching { homeRequest.launch(request) }.isSuccess) return
        }
        if (tryOpen(Intent(Settings.ACTION_HOME_SETTINGS))) return
        if (Build.VERSION.SDK_INT >= 24 && tryOpen(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) return
        // Early Android TV builds often expose neither settings screen. Only show
        // the system Home resolver if it hasn't already selected another launcher.
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        @Suppress("DEPRECATION")
        val current = packageManager.resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        if (current == "android" && tryOpen(home)) return
        if (current == packageName) {
            toast("岚境桌面已是默认桌面")
        } else if (open(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS), Intent(Settings.ACTION_SETTINGS))) {
            Toast.makeText(this, "请清除原桌面的默认设置，再按 Home 键选择岚境桌面", Toast.LENGTH_LONG).show()
        }
    }

    internal fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    // Some remotes don't send repeated DOWN events. Detect holds independently of repeats.
    private val hold = Runnable {
        pressed?.takeIf { it.isLongClickable && it.isAttachedToWindow }?.let {
            releasePress()
            it.performLongClick()
        }
    }
    private fun releasePress() {
        handler.removeCallbacks(hold)
        pressed?.isPressed = false
        pressed = null
    }

    internal fun handleRemote(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        when (code) {
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> {
                if (down && event.repeatCount == 0) {
                    releasePress()
                    val target = ui.focused
                    if (code == KeyEvent.KEYCODE_MENU && page == Page.HOME && target?.isLongClickable == true) {
                        target.performLongClick()
                    } else go(Page.SETTINGS)
                }
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) {
                releasePress()
                ui.direction(code)
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (down && event.repeatCount == 0) {
                    releasePress()
                    pressed = ui.focused?.also { it.isPressed = true }
                    if (pressed?.isLongClickable == true) {
                        handler.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                } else if (down && event.isLongPress) {
                    hold.run()
                } else if (event.action == KeyEvent.ACTION_UP) {
                    val target = pressed
                    releasePress()
                    if (!event.isCanceled && target?.isAttachedToWindow == true) {
                        val held = event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
                        if (held && target.isLongClickable) target.performLongClick() else target.performClick()
                    }
                }
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> if (down && event.repeatCount == 0) back()
            else -> return false
        }
        return true
    }

    // A window in touch mode can have no focused child when a remote connects.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        handleRemote(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        handleRemote(event) || super.onKeyUp(keyCode, event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                releasePress()
                startX = event.x
                startY = event.y
                gesturePage = page
                // A list dragged back to its start must not also change pages in that gesture.
                allowSwipeToRecent = !ui.inDock(startY) || ui.dockAtStart
                allowSwipeToHome = ui.gridAtStart
                skipTouch = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> gesturePage = null
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (!skipTouch && gesturePage == page) {
                val dx = (event.x - startX) / ui.u
                val dy = (event.y - startY) / ui.u
                val horizontal = abs(dx) > abs(dy) * 1.4f
                val vertical = abs(dy) > abs(dx) * 1.4f
                val target = when (page) {
                    Page.HOME -> when {
                        vertical && dy < -57 -> Page.DRAWER
                        horizontal && dx > 75 && allowSwipeToRecent -> Page.RECENT
                        else -> null
                    }
                    Page.DRAWER -> if (vertical && dy > 72 && allowSwipeToHome) Page.HOME else null
                    Page.RECENT -> if (horizontal && dx < -75) Page.HOME else null
                    else -> null
                }
                if (target != null) {
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    skipTouch = true
                    if (target == Page.HOME) back() else go(target)
                }
            }
        }
        if (!skipTouch) super.dispatchTouchEvent(event)
        return true
    }
}
