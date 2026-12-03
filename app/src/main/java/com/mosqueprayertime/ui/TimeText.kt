package com.mosqueprayertime.ui

import com.mosqueprayertime.core.DriftIssue
import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

fun LocalTime.formatted(): String = format(timeFmt)

/** What a prayer follows when it is set to follow the calculation. */
fun Prayer.calculatedReference(): String = when (this) {
    Prayer.FAJR -> "Fajr start"
    Prayer.ZUHR, Prayer.JUMMAH -> "Zuhr start"
    Prayer.ASR -> "Asr start"
    Prayer.MAGHRIB -> "sunset"
    Prayer.ISHA -> "Isha start"
}

private fun Prayer.windowEndName(): String = when (this) {
    Prayer.FAJR -> "sunrise"
    Prayer.ZUHR, Prayer.JUMMAH -> "Asr starts"
    Prayer.ASR -> "sunset"
    Prayer.MAGHRIB -> "Isha starts"
    Prayer.ISHA -> "midnight"
}

private fun Prayer.windowStartName(): String = when (this) {
    Prayer.MAGHRIB -> "sunset"
    else -> calculatedReference().removeSuffix(" start") + " starts"
}

/** "before Asr starts (3:20 PM)" / "after sunrise (6:50 AM)" */
fun outsideWindowReason(prayer: Prayer, time: LocalTime, start: LocalTime, end: LocalTime?): String =
    if (time.isBefore(start) || end == null) "before ${prayer.windowStartName()} (${start.formatted()})"
    else "after ${prayer.windowEndName()} (${end.formatted()})"

/** "Fajr 6:50 AM will be after sunrise (6:49 AM) from Sun 6 Dec." */
fun driftMessage(issues: List<DriftIssue>, today: LocalDate = LocalDate.now()): String =
    issues.joinToString(" ") { i ->
        val reason = outsideWindowReason(i.prayer, i.time, i.window.start, i.window.end)
        if (i.firstDate.isAfter(today)) "${i.prayer.english} ${i.time.formatted()} will be $reason from ${i.firstDate.format(dayFmt)}."
        else "${i.prayer.english} ${i.time.formatted()} is $reason today."
    }
