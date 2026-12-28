package com.desktop.embed

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Existing shortcuts swap positions on replacement. An app never appears twice. */
internal fun editPins(pins: List<String>, slot: Int, app: String?): List<String> {
    val result = pins.toMutableList()
    val old = result.getOrNull(slot)
    when {
        app == null -> if (old != null) result.removeAt(slot)
        old == null -> if (app !in result) result.add(app)
        else -> {
            val duplicate = result.indexOf(app)
            if (duplicate >= 0) result[duplicate] = old
            result[slot] = app
        }
    }
    return result
}

internal fun recentPackages(
    records: Map<String, Long>, installed: Set<String>, after: Long
): List<String> = records.entries.asSequence()
    .filter { it.value > after && it.key in installed }
    .sortedByDescending { it.value }
    .take(24).map { it.key }.toList()

internal fun below(index: Int, columns: Int, count: Int): Int? =
    if ((index / columns + 1) * columns >= count) null else minOf(index + columns, count - 1)

internal enum class ClockPosition(val title: String) {
    CENTER("居中"), LEFT("靠左"), RIGHT("靠右")
}

internal enum class ClockFont(val title: String) {
    LIGHT("细体"), BOLD("粗体"), SERIF("衬线体"), MONO("等宽体"), DIGITAL("数码管")
}

internal data class ClockStyle(
    val use24: Boolean, val seconds: Boolean, val dateMode: Int,
    val position: ClockPosition = ClockPosition.CENTER, val font: ClockFont = ClockFont.LIGHT
) {
    private val time = SimpleDateFormat(
        (if (use24) "HH:mm" else "hh:mm") + if (seconds) ":ss" else "", Locale.CHINA
    )
    private val date = SimpleDateFormat(
        listOf("M月d日", "yyyy年M月d日", "yyyy / MM / dd")[dateMode], Locale.CHINA
    )
    private val weekday = SimpleDateFormat("EEEE", Locale.CHINA)
    private val period = SimpleDateFormat("a", Locale.CHINA)

    fun digits(now: Date) = time.format(now)
    fun day(now: Date) = date.format(now) + "   ·   " + weekday.format(now)
    fun amPm(now: Date) = if (use24) "" else period.format(now)
}
