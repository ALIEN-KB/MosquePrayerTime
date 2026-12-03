package com.mosqueprayertime.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.mosqueprayertime.MainActivity
import com.mosqueprayertime.container
import com.mosqueprayertime.core.Astronomy
import com.mosqueprayertime.core.CheckIn
import com.mosqueprayertime.core.EventPlanner
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.MissedFinalizer
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.PlannedEvent
import com.mosqueprayertime.core.PrayerRing
import com.mosqueprayertime.core.RuleValidator
import com.mosqueprayertime.data.AlarmFireLogEntity
import com.mosqueprayertime.data.toLocalDateTime
import com.mosqueprayertime.data.toMillis
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime

/**
 * Registers exactly what [EventPlanner] decides. [rescheduleAll] is idempotent: it cancels every
 * alarm it registered before and registers the fresh plan. It runs on app start, after any change,
 * after every alarm fires, and on boot / time / timezone change.
 */
object AlarmCoordinator {
    const val EXTRA_KEY = "key"
    const val EXTRA_PRAYER = "prayer"
    const val EXTRA_JAMAAT = "jamaat"
    const val EXTRA_SCHEDULED = "scheduled"
    const val EXTRA_SNOOZED = "snoozed"
    const val EXTRA_TEST = "test"
    const val EXTRA_CHECK_IN = "check_in"

    private val mutex = Mutex()
    private const val KEEP_LOG_DAYS = 30L

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    suspend fun rescheduleAll(context: Context) = mutex.withLock {
        val c = context.container
        val now = LocalDateTime.now()
        val nowMs = now.toMillis()
        c.prayers.clearExpiredSnoozes()
        val rules = c.prayers.activeRules()
        val astronomy = c.prayers.calculator(c.settings)
        markOverdueAsMissed(context, now, rules, astronomy)
        val checkIn = c.settings.checkInFlow.first()
        val events = EventPlanner.plan(now, rules, c.prayers.snoozes(), astronomy = astronomy, checkInMinutes = checkIn)

        val fireLog = c.db.fireLog()
        fireLog.pendingFuture(nowMs).forEach { cancel(context, it.eventKey) }
        fireLog.deletePendingFuture(nowMs)
        events.forEach { register(context, it) }
        fireLog.insertAll(events.map { AlarmFireLogEntity(eventKey = it.key, scheduledAtMillis = it.at.toMillis()) })
        fireLog.prune(nowMs - KEEP_LOG_DAYS * 86_400_000L)

        val drift = if (astronomy == null) emptyList() else RuleValidator.drift(rules, now.toLocalDate(), astronomy)
        TimeChangeNotifier.update(context, drift)
    }

    /** Prayers whose next prayer's jamaat has passed with nothing logged become MISSED. */
    private suspend fun markOverdueAsMissed(context: Context, now: LocalDateTime, rules: List<PrayerRule>, astronomy: Astronomy?) {
        if (rules.isEmpty()) return
        val c = context.container
        val since = c.settings.trackingSince().toLocalDateTime()
        val logged = c.prayers.loggedBetween(now.toLocalDate().minusDays(8), now.toLocalDate())
        for ((date, prayer) in MissedFinalizer.overdue(now, rules, logged, since, astronomy)) {
            c.prayers.logPrayer(date, prayer, PrayerStatus.MISSED, LogSource.AUTO_MISSED)
        }
    }

    /** Real alarm through the normal path, 60 s from now, to prove the phone lets alarms ring. */
    suspend fun scheduleTestAlarm(context: Context): Long {
        val at = System.currentTimeMillis() + 60_000L
        val key = "test:$at"
        val intent = baseIntent(context, key)
            .putExtra(EXTRA_TEST, true)
            .putExtra(EXTRA_SCHEDULED, at)
            .putExtra(EXTRA_JAMAAT, at)
        setAlarm(context, at, pending(context, intent))
        context.container.db.fireLog().insertAll(listOf(AlarmFireLogEntity(eventKey = key, scheduledAtMillis = at)))
        return at
    }

    private fun register(context: Context, event: PlannedEvent) {
        val intent = baseIntent(context, event.key).putExtra(EXTRA_SCHEDULED, event.at.toMillis())
        when (event) {
            is PrayerRing -> {
                intent.putExtra(EXTRA_PRAYER, event.prayer.name)
                    .putExtra(EXTRA_JAMAAT, event.jamaat.toMillis())
                    .putExtra(EXTRA_SNOOZED, event.snoozed)
                setAlarm(context, event.at.toMillis(), pending(context, intent))
            }
            is CheckIn -> {
                intent.putExtra(EXTRA_PRAYER, event.prayer.name)
                    .putExtra(EXTRA_JAMAAT, event.jamaat.toMillis())
                    .putExtra(EXTRA_CHECK_IN, true)
                // A reminder, not an alarm: exact, but without the alarm-clock icon.
                setReminder(context, event.at.toMillis(), pending(context, intent))
            }
        }
    }

    private fun setReminder(context: Context, atMillis: Long, operation: PendingIntent) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (canScheduleExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, operation)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, operation)
    }

    private fun setAlarm(context: Context, atMillis: Long, operation: PendingIntent) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (canScheduleExact(context)) {
            val show = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(atMillis, show), operation)
        } else {
            // Only possible on Android 12 without the exact-alarm permission; the reliability
            // screen asks the user to grant it.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, operation)
        }
    }

    private fun cancel(context: Context, key: String) {
        val pi = PendingIntent.getBroadcast(
            context, 0, baseIntent(context, key),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }

    /** The data URI makes each event's PendingIntent unique, so it can be cancelled by key alone. */
    private fun baseIntent(context: Context, key: String) =
        Intent(context, EventReceiver::class.java)
            .setData(Uri.parse("jamaat://event/" + Uri.encode(key)))
            .putExtra(EXTRA_KEY, key)

    private fun pending(context: Context, intent: Intent) = PendingIntent.getBroadcast(
        context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
