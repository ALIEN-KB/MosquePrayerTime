package com.mosqueprayertime.scanner

import java.time.DayOfWeek
import java.time.LocalDateTime

/** User's alarm configuration for one prayer. */
data class PrayerAlarm(
    val prayer: Prayer,
    val time: ClockTime,
    val enabled: Boolean = true,
    /** Ring this many minutes before the jamaat time shown on the clock. */
    val minutesBefore: Int = 0,
)

/**
 * Computes when each alarm should next ring.
 *  - Jummah rings on Fridays only.
 *  - When Jummah is enabled, Zuhr is skipped on Fridays (Jummah replaces it).
 */
object AlarmPlanner {

    fun nextTrigger(alarm: PrayerAlarm, now: LocalDateTime, jummahEnabled: Boolean): LocalDateTime? {
        if (!alarm.enabled) return null
        val minuteOfDay = alarm.prayer.toMinuteOfDay(alarm.time) - alarm.minutesBefore
        for (dayOffset in 0..8) {
            val date = now.toLocalDate().plusDays(dayOffset.toLong())
            val friday = date.dayOfWeek == DayOfWeek.FRIDAY
            if (alarm.prayer == Prayer.JUMMAH && !friday) continue
            if (alarm.prayer == Prayer.ZUHR && friday && jummahEnabled) continue
            val at = date.atStartOfDay().plusMinutes(minuteOfDay.toLong())
            if (at.isAfter(now)) return at
        }
        return null
    }

    /** Next trigger for every enabled alarm, soonest first. */
    fun schedule(alarms: List<PrayerAlarm>, now: LocalDateTime): List<Pair<PrayerAlarm, LocalDateTime>> {
        val jummahEnabled = alarms.any { it.prayer == Prayer.JUMMAH && it.enabled }
        return alarms.mapNotNull { a -> nextTrigger(a, now, jummahEnabled)?.let { a to it } }.sortedBy { it.second }
    }
}
