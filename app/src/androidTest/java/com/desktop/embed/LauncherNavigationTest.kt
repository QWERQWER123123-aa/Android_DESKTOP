package com.desktop.embed

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class LauncherNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun DesktopActivity.key(code: Int) {
        window.callback.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        window.callback.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun DesktopActivity.swipe(x: Float, y: Float, toX: Float, toY: Float) {
        val windowView = window.decorView
        val time = SystemClock.uptimeMillis()
        fun send(action: Int, offset: Long, x: Float, y: Float) {
            val event = MotionEvent.obtain(time, time + offset, action, x * windowView.width, y * windowView.height, 0)
            try {
                dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        send(MotionEvent.ACTION_DOWN, 0, x, y)
        send(MotionEvent.ACTION_MOVE, 80, (x + toX) / 2, (y + toY) / 2)
        send(MotionEvent.ACTION_UP, 160, toX, toY)
    }

    @Test fun directionsBackAndHome() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setClass(instrumentation.targetContext, DesktopActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<DesktopActivity>(home).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                assertEquals(Configuration.ORIENTATION_LANDSCAPE, a.resources.configuration.orientation)
                assertEquals(Page.HOME, a.page)
                a.key(KeyEvent.KEYCODE_DPAD_UP)
                assertEquals(Page.DRAWER, a.page)
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals(Page.HOME, a.page)
                a.key(KeyEvent.KEYCODE_DPAD_LEFT)
                assertEquals(Page.RECENT, a.page)
                // Deliver the same explicit MAIN/HOME launch as a selected system launcher.
                instrumentation.callActivityOnNewIntent(a, Intent(home))
                assertEquals(Page.HOME, a.page)
                a.key(KeyEvent.KEYCODE_DPAD_DOWN)
                a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(Page.SETTINGS, a.page)
                a.key(KeyEvent.KEYCODE_DPAD_DOWN)
                a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(Page.THEME, a.page)
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals(Page.SETTINGS, a.page)
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals(Page.HOME, a.page)
            }
        }
    }

    @Test fun gesturesOpenAndCloseBothPages() {
        ActivityScenario.launch(DesktopActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                assertTrue(a.window.decorView.width > 0)
                a.swipe(.5f, .60f, .5f, .18f)
                assertEquals(Page.DRAWER, a.page)
                a.swipe(.5f, .20f, .5f, .7f)
                assertEquals(Page.HOME, a.page)
                a.swipe(.2f, .35f, .8f, .35f)
                assertEquals(Page.RECENT, a.page)
                a.swipe(.8f, .35f, .2f, .35f)
                assertEquals(Page.HOME, a.page)
            }
        }
    }

    @Test fun wideShortcutRowStaysInsideScrollViewport() {
        ActivityScenario.launch(DesktopActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                val content = a.findViewById<ViewGroup>(android.R.id.content)
                val dock = content.descendants.filterIsInstance<HorizontalScrollView>().single()
                val strip = dock.parent as ViewGroup
                val row = dock.getChildAt(0)
                // Simulate three screens of shortcuts without changing the user's pins.
                row.layout(0, 0, 3 * dock.width, dock.height)
                row.foreground = ColorDrawable(Color.MAGENTA)
                dock.scrollTo(dock.width, 0)
                val image = createBitmap(strip.width, strip.height)
                strip.draw(Canvas(image))
                val y = strip.height / 3
                assertEquals(Color.MAGENTA, image.getPixel(strip.width / 2, y))
                assertTrue("Overflow on left", image.getPixel(dock.left - 1, y) != Color.MAGENTA)
                assertTrue("Overflow on right", image.getPixel(dock.right, y) != Color.MAGENTA)
            }
        }
    }

    private fun DesktopActivity.backgroundAlpha(x: Float, y: Float): Int {
        val view = window.decorView
        val image = createBitmap(view.width, view.height)
        view.draw(Canvas(image))
        return Color.alpha(image.getPixel((view.width * x).toInt(), (view.height * y).toInt()))
    }

    private fun DesktopActivity.textCount(value: String) = findViewById<ViewGroup>(android.R.id.content)
        .descendants.filterIsInstance<TextView>().count { it.text.toString() == value }

    private fun DesktopActivity.openWallpapers() {
        key(KeyEvent.KEYCODE_SETTINGS)
        repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Page.WALLPAPER, page)
    }

    private fun awaitBackground(
        scenario: ActivityScenario<DesktopActivity>, x: Float, y: Float, check: (Int) -> Boolean
    ) {
        var alpha = -1
        val deadline = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { a -> alpha = a.backgroundAlpha(x, y) }
            if (check(alpha)) return
            Thread.sleep(40)
        }
        assertTrue("Background alpha was $alpha", check(alpha))
    }

    @Test fun firstLaunchDefaultsToAppWallpaperOnHomeAndBackground() {
        val context = instrumentation.targetContext
        val data = context.getSharedPreferences("desktop", Context.MODE_PRIVATE)
        val hadHome = data.contains("wallpaperHome")
        val hadBackground = data.contains("wallpaperBackground")
        val oldHome = data.getInt("wallpaperHome", 1)
        val oldBackground = data.getInt("wallpaperBackground", 1)
        val oldWallpaper = data.getInt("wallpaper", 0)
        try {
            data.edit().remove("wallpaperHome").remove("wallpaperBackground").putInt("wallpaper", 0).commit()
            val prefs = DesktopPrefs(context)
            assertTrue(prefs.wallpaperOnHome())
            assertTrue(prefs.wallpaperOnBackground())
            ActivityScenario.launch(DesktopActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertTrue((a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) != 0)
                }
                awaitBackground(scenario, .06f, .8f) { it > 200 }
                scenario.onActivity { a -> a.key(KeyEvent.KEYCODE_SETTINGS) }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals(Page.SETTINGS, a.page)
                    assertTrue("Background should use the app wallpaper", a.backgroundAlpha(.06f, .8f) > 200)
                    a.openWallpapers()
                    assertEquals(2, a.textCount("开启"))
                    assertEquals(0, a.textCount("关闭"))
                }
            }
        } finally {
            val edit = data.edit()
            if (hadHome) edit.putInt("wallpaperHome", oldHome) else edit.remove("wallpaperHome")
            if (hadBackground) edit.putInt("wallpaperBackground", oldBackground) else edit.remove("wallpaperBackground")
            edit.putInt("wallpaper", oldWallpaper).commit()
        }
    }

    @Test fun wallpaperScopeSwitchesControlHomeAndBackground() {
        val prefs = DesktopPrefs(instrumentation.targetContext)
        val oldHome = prefs.get("wallpaperHome", 1)
        val oldBackground = prefs.get("wallpaperBackground", 1)
        val oldWallpaper = prefs.get("wallpaper")
        try {
            prefs.put("wallpaper", 0)
            prefs.put("wallpaperHome", 0)
            prefs.put("wallpaperBackground", 0)
            ActivityScenario.launch(DesktopActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals("Home is transparent when its switch is off", 0, a.backgroundAlpha(.06f, .8f))
                    a.key(KeyEvent.KEYCODE_SETTINGS)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals(Page.SETTINGS, a.page)
                    assertEquals("Background is transparent when its switch is off", 0, a.backgroundAlpha(.06f, .8f))
                    a.openWallpapers()
                    assertEquals(2, a.textCount("关闭"))
                }
                // "背景" is the last row; toggle it on.
                scenario.onActivity { a ->
                    repeat(12) { a.key(KeyEvent.KEYCODE_DPAD_DOWN) }
                    a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertTrue(prefs.wallpaperOnBackground())
                    assertEquals(1, a.textCount("关闭"))
                    assertTrue("Background should render the app wallpaper", a.backgroundAlpha(.06f, .8f) > 200)
                    a.key(KeyEvent.KEYCODE_DPAD_UP)
                    a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertTrue(prefs.wallpaperOnHome())
                    assertEquals(0, a.textCount("关闭"))
                    a.back()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals(Page.SETTINGS, a.page)
                    a.back()
                }
                instrumentation.waitForIdleSync()
                awaitBackground(scenario, .06f, .8f) { it > 200 }
                // Turn both scopes off again through the same switches.
                scenario.onActivity { a ->
                    assertEquals(Page.HOME, a.page)
                    a.openWallpapers()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    repeat(12) { a.key(KeyEvent.KEYCODE_DPAD_DOWN) }
                    a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertTrue(!prefs.wallpaperOnBackground())
                    assertEquals("Background should be transparent again", 0, a.backgroundAlpha(.06f, .8f))
                    a.key(KeyEvent.KEYCODE_DPAD_UP)
                    a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertTrue(!prefs.wallpaperOnHome())
                    a.back()
                    a.back()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals(Page.HOME, a.page)
                    assertEquals("Home should be transparent again", 0, a.backgroundAlpha(.06f, .8f))
                }
            }
        } finally {
            prefs.put("wallpaper", oldWallpaper)
            prefs.put("wallpaperHome", oldHome)
            prefs.put("wallpaperBackground", oldBackground)
        }
    }

    private fun ActivityScenario<DesktopActivity>.awaitCatalog() {
        val ready = CountDownLatch(1)
        onActivity { a ->
            if (a.loaded) ready.countDown() else {
                val decor = a.window.decorView
                decor.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        if (a.loaded) {
                            decor.viewTreeObserver.removeOnGlobalLayoutListener(this)
                            ready.countDown()
                        }
                    }
                })
            }
        }
        assertTrue("App catalog did not load", ready.await(10, TimeUnit.SECONDS))
    }

    @Test fun menuEditsTheFocusedSlotAndSettingsKeyStillOpensSettings() {
        ActivityScenario.launch(DesktopActivity::class.java).use { scenario ->
            scenario.awaitCatalog()
            scenario.onActivity { a ->
                val slot = (a.pins.size - 1).coerceAtLeast(0)
                repeat(slot) { a.key(KeyEvent.KEYCODE_DPAD_RIGHT) }
                a.key(KeyEvent.KEYCODE_MENU)
                assertEquals(Page.PICKER, a.page)
                assertEquals(slot, a.selectedSlot)
                a.back()
                a.key(KeyEvent.KEYCODE_SETTINGS)
                assertEquals(Page.SETTINGS, a.page)
                a.back()
                a.key(KeyEvent.KEYCODE_DPAD_DOWN)
                a.key(KeyEvent.KEYCODE_MENU)
                assertEquals(Page.SETTINGS, a.page)
            }
        }
    }

    @Test fun clockChangesArePreviewedAndSurviveRecreation() {
        val prefs = DesktopPrefs(instrumentation.targetContext)
        val old = prefs.clock()
        fun DesktopActivity.face() = findViewById<ViewGroup>(android.R.id.content)
            .descendants.filterIsInstance<ClockFace>().single()
        try {
            prefs.put("clockPosition", 0)
            prefs.put("clockFont", 0)
            ActivityScenario.launch(DesktopActivity::class.java).use { scenario ->
                scenario.awaitCatalog()
                scenario.onActivity { a ->
                    assertEquals(ClockFont.LIGHT, a.face().font)
                    a.key(KeyEvent.KEYCODE_SETTINGS)
                    repeat(2) { a.key(KeyEvent.KEYCODE_DPAD_DOWN) }
                    a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                    assertEquals(Page.TIME, a.page)
                    repeat(3) { a.key(KeyEvent.KEYCODE_DPAD_DOWN) }
                    a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                    assertEquals(ClockPosition.LEFT, prefs.clock().position)
                    a.key(KeyEvent.KEYCODE_DPAD_RIGHT)
                    assertEquals(ClockPosition.RIGHT, prefs.clock().position)
                    a.key(KeyEvent.KEYCODE_DPAD_DOWN)
                    for (font in ClockFont.entries.drop(1)) {
                        a.key(KeyEvent.KEYCODE_DPAD_CENTER)
                        assertEquals(font, a.face().font)
                    }
                    a.back()
                    a.back()
                }
                scenario.recreate()
                scenario.awaitCatalog()
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    val face = a.face()
                    assertEquals(ClockFont.DIGITAL, face.font)
                    val screen = a.window.decorView.width
                    assertTrue(face.left + face.right > screen && face.right < screen)
                }
            }
        } finally {
            prefs.put("clockPosition", old.position.ordinal)
            prefs.put("clockFont", old.font.ordinal)
        }
    }

    @Test fun remoteHoldOpensShortcutEditorWithoutLaunchingTheApp() {
        ActivityScenario.launch(DesktopActivity::class.java).use { scenario ->
            scenario.awaitCatalog()
            var hasShortcut = false
            scenario.onActivity { a -> hasShortcut = a.pins.isNotEmpty() }
            assumeTrue(hasShortcut)
            scenario.onActivity { a ->
                val end = SystemClock.uptimeMillis()
                val start = end - ViewConfiguration.getLongPressTimeout() - 50
                val key = KeyEvent.KEYCODE_DPAD_CENTER
                val callback = a.window.callback
                callback.dispatchKeyEvent(KeyEvent(start, start, KeyEvent.ACTION_DOWN, key, 0))
                callback.dispatchKeyEvent(KeyEvent(start, end, KeyEvent.ACTION_UP, key, 0))
                assertEquals(Page.PICKER, a.page)
                assertEquals(0, a.selectedSlot)
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals(Page.HOME, a.page)
            }
        }
    }
}
