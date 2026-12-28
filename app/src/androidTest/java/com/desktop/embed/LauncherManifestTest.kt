package com.desktop.embed

import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

@RunWith(AndroidJUnit4::class)
class LauncherManifestTest {
    @Suppress("DEPRECATION")
    @Test
    fun homeAndTvEntriesResolveToTheSameLandscapeActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (category in listOf(Intent.CATEGORY_HOME, Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).setPackage(context.packageName).addCategory(category)
            if (category == Intent.CATEGORY_HOME) intent.addCategory(Intent.CATEGORY_DEFAULT)
            val info = context.packageManager.queryIntentActivities(intent, 0).single().activityInfo
            assertEquals(DesktopActivity::class.java.name, info.name)
            assertTrue(info.exported)
            assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, info.screenOrientation)
        }
    }
}
