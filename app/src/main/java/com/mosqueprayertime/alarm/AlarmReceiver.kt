package com.mosqueprayertime.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import com.mosqueprayertime.R
import com.mosqueprayertime.scanner.Prayer

/** Fires when a prayer alarm is due: shows a ringing notification and schedules the next one. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayer = intent.getStringExtra(AlarmScheduler.EXTRA_PRAYER)?.let { runCatching { Prayer.valueOf(it) }.getOrNull() } ?: return
        AlarmNotifications.showRinging(context, prayer)
        AlarmScheduler.scheduleAll(context)
    }
}

/** Re-registers alarms after reboot, app update, time/zone change, or permission change. */
class RescheduleReceiver : BroadcastReceiver() {
    private val actions = setOf(
        Intent.ACTION_BOOT_COMPLETED,
        Intent.ACTION_MY_PACKAGE_REPLACED,
        Intent.ACTION_TIME_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED,
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in actions) AlarmScheduler.scheduleAll(context)
    }
}

object AlarmNotifications {
    private const val CHANNEL_ID = "prayer_alarm"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "Prayer alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Rings at the jamaat times scanned from the mosque clock"
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            enableVibration(true)
            setBypassDnd(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun showRinging(context: Context, prayer: Prayer) {
        ensureChannel(context)
        val fullScreen = PendingIntent.getActivity(
            context, prayer.ordinal,
            Intent(context, AlarmActivity::class.java)
                .putExtra(AlarmScheduler.EXTRA_PRAYER, prayer.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("${prayer.english} jamaat")
            .setContentText("${prayer.arabic} — time for prayer")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .setAutoCancel(true)
            .build()
        notification.flags = notification.flags or android.app.Notification.FLAG_INSISTENT // repeat sound until dismissed
        context.getSystemService(NotificationManager::class.java).notify(prayer.ordinal + 1, notification)
    }

    fun dismiss(context: Context, prayer: Prayer) {
        context.getSystemService(NotificationManager::class.java).cancel(prayer.ordinal + 1)
    }
}
