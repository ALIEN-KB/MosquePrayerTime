package com.mosqueprayertime.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mosqueprayertime.MainActivity
import com.mosqueprayertime.scanner.AlarmPlanner
import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Registers one exact alarm per prayer with [AlarmManager.setAlarmClock]. setAlarmClock is the
 * most reliable API for user-visible alarms: it fires in Doze and shows the alarm icon in the
 * status bar. Each alarm reschedules itself after it rings (see [AlarmReceiver]).
 */
object AlarmScheduler {
    const val EXTRA_PRAYER = "prayer"

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    /** (Re)schedules every prayer from the stored settings. Returns prayer → trigger time. */
    fun scheduleAll(context: Context): Map<Prayer, LocalDateTime> {
        val am = context.getSystemService(AlarmManager::class.java)
        Prayer.entries.forEach { am.cancel(alarmIntent(context, it)) }
        val alarms = AlarmStore(context).load() ?: return emptyMap()
        val planned = AlarmPlanner.schedule(alarms, LocalDateTime.now())
        for ((alarm, at) in planned) {
            val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val operation = alarmIntent(context, alarm.prayer)
            if (canScheduleExact(context)) {
                val show = PendingIntent.getActivity(
                    context, 100, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(millis, show), operation)
            } else {
                // Without exact-alarm permission (Android 12 only) fall back to a near-exact alarm.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
            }
        }
        return planned.associate { it.first.prayer to it.second }
    }

    private fun alarmIntent(context: Context, prayer: Prayer): PendingIntent =
        PendingIntent.getBroadcast(
            context, prayer.ordinal,
            Intent(context, AlarmReceiver::class.java).putExtra(EXTRA_PRAYER, prayer.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
