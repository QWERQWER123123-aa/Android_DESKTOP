package com.desktop.embed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class LauncherModelTest {
    private val pins = listOf("tv", "music", "play")

    @Test fun addReplaceRemove() {
        assertEquals(pins + "store", editPins(pins, 3, "store"))
        assertEquals(listOf("tv", "store", "play"), editPins(pins, 1, "store"))
        assertEquals(listOf("tv", "play"), editPins(pins, 1, null))
        assertEquals(emptyList<String>(), editPins(listOf("tv"), 0, null))
    }

    @Test fun duplicatesAreSwappedOrIgnored() {
        assertEquals(listOf("play", "music", "tv"), editPins(pins, 2, "tv"))
        assertEquals(pins, editPins(pins, 3, "music"))
        assertEquals(pins, editPins(pins, 1, "music"))
    }

    @Test fun focusReachesPartialRows() {
        assertEquals(9, below(2, 7, 10))
        assertEquals(9, below(6, 7, 10))
        assertNull(below(9, 7, 10))
        assertNull(below(0, 7, 7))
    }

    @Test fun historyFiltersExpiredClearedAndUninstalledApps() {
        val history = mapOf("old" to 1L, "missing" to 10L, "tv" to 3L, "music" to 4L, "play" to 2L)
        assertEquals(listOf("music", "tv"), recentPackages(history, pins.toSet(), 2L))
        assertEquals(emptyList<String>(), recentPackages(history, pins.toSet(), 4L))
    }

    @Test fun timeRolloverAndFormats() {
        val cal = Calendar.getInstance().apply { set(2026, 11, 28, 0, 1, 2) }
        val regular = ClockStyle(true, false, 0)
        val twelve = ClockStyle(false, true, 2)
        assertEquals("00:01", regular.digits(cal.time))
        assertEquals("12:01:02", twelve.digits(cal.time))
        assertEquals("上午", twelve.amPm(cal.time))
        assertEquals("2026 / 12 / 28   ·   星期一", twelve.day(cal.time))
        cal.add(Calendar.HOUR_OF_DAY, 12)
        assertEquals("下午", twelve.amPm(cal.time))
        assertEquals("12:01", regular.digits(cal.time))
    }
}
