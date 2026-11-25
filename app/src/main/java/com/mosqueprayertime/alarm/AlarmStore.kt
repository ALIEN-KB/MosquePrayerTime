package com.mosqueprayertime.alarm

import android.content.Context
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import com.mosqueprayertime.scanner.PrayerAlarm

/** Persists the scanned prayer times and alarm settings in SharedPreferences. */
class AlarmStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("prayer_alarms", Context.MODE_PRIVATE)

    fun load(): List<PrayerAlarm>? {
        if (!prefs.contains("saved")) return null
        return Prayer.entries.map { p ->
            PrayerAlarm(
                prayer = p,
                time = ClockTime(prefs.getInt("h_${p.name}", 12), prefs.getInt("m_${p.name}", 0)),
                enabled = prefs.getBoolean("en_${p.name}", true),
                minutesBefore = prefs.getInt("before", 0),
            )
        }
    }

    fun save(alarms: List<PrayerAlarm>) {
        prefs.edit().apply {
            putBoolean("saved", true)
            alarms.forEach { a ->
                putInt("h_${a.prayer.name}", a.time.hour)
                putInt("m_${a.prayer.name}", a.time.minute)
                putBoolean("en_${a.prayer.name}", a.enabled)
                putInt("before", a.minutesBefore)
            }
            putLong("scanned_at", System.currentTimeMillis())
        }.apply()
    }

    /** When the clock was last scanned; mosque times change with the seasons. */
    fun scannedAt(): Long = prefs.getLong("scanned_at", 0L)
}
