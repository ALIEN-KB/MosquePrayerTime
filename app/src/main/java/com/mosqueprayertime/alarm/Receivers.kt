package com.mosqueprayertime.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mosqueprayertime.container
import com.mosqueprayertime.data.AlarmFireLogEntity
import com.mosqueprayertime.data.toLocalDateTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.launch

/** Every alarm the app registers lands here. */
class EventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(AlarmCoordinator.EXTRA_KEY) ?: return
        val firedAt = System.currentTimeMillis()
        val prayer = intent.getStringExtra(AlarmCoordinator.EXTRA_PRAYER)?.let { runCatching { Prayer.valueOf(it) }.getOrNull() }
        val test = intent.getBooleanExtra(AlarmCoordinator.EXTRA_TEST, false)
        val checkIn = intent.getBooleanExtra(AlarmCoordinator.EXTRA_CHECK_IN, false)

        // Start ringing first and synchronously: the exact-alarm exemption that allows starting a
        // foreground service from the background is only valid while this broadcast is handled.
        if ((prayer != null || test) && !checkIn) {
            RingService.start(
                context,
                RingService.Request(
                    key = key,
                    prayer = prayer,
                    jamaatMillis = intent.getLongExtra(AlarmCoordinator.EXTRA_JAMAAT, firedAt),
                    test = test,
                ),
            )
        }

        val pending = goAsync()
        context.container.appScope.launch {
            try {
                val log = context.container.db.fireLog()
                if (log.markFired(key, firedAt) == 0) {
                    val scheduled = intent.getLongExtra(AlarmCoordinator.EXTRA_SCHEDULED, firedAt)
                    log.insertAll(listOf(AlarmFireLogEntity(eventKey = key, scheduledAtMillis = scheduled, firedAtMillis = firedAt)))
                }
                if (checkIn && prayer != null) {
                    val jamaat = intent.getLongExtra(AlarmCoordinator.EXTRA_JAMAAT, firedAt).toLocalDateTime().toLocalDate()
                    CheckIns.onDue(context, prayer, jamaat)
                }
                if (prayer != null && intent.getBooleanExtra(AlarmCoordinator.EXTRA_SNOOZED, false)) {
                    context.container.prayers.clearSnooze(prayer)
                }
                AlarmCoordinator.rescheduleAll(context)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Re-registers alarms after reboot, app update, time/zone change, or exact-alarm permission change. */
class RescheduleReceiver : BroadcastReceiver() {
    private val actions = setOf(
        Intent.ACTION_BOOT_COMPLETED,
        Intent.ACTION_MY_PACKAGE_REPLACED,
        Intent.ACTION_TIME_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED,
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in actions) return
        val pending = goAsync()
        context.container.appScope.launch {
            try { AlarmCoordinator.rescheduleAll(context) } finally { pending.finish() }
        }
    }
}
