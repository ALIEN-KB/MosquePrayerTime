package com.mosqueprayertime.alarm

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.mosqueprayertime.MainActivity
import com.mosqueprayertime.R
import com.mosqueprayertime.container
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.launch
import java.time.LocalDate

/** "Did you pray Asr?" a while after the jamaat, only when nothing was logged for it yet. */
object CheckIns {
    const val EXTRA_DATE = "date"
    const val EXTRA_STATUS = "status"
    private const val BASE_ID = 3000

    private fun id(prayer: Prayer) = BASE_ID + prayer.ordinal

    suspend fun onDue(context: Context, prayer: Prayer, date: LocalDate) {
        if (context.container.prayers.logOf(date, prayer) != null) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return

        fun answer(status: PrayerStatus) = PendingIntent.getBroadcast(
            context, id(prayer) * 10 + status.ordinal,
            Intent(context, CheckInReceiver::class.java)
                .setData(Uri.parse("jamaat://checkin/${prayer.name}/$date/${status.name}"))
                .putExtra(AlarmCoordinator.EXTRA_PRAYER, prayer.name)
                .putExtra(EXTRA_DATE, date.toString())
                .putExtra(EXTRA_STATUS, status.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            context, id(prayer), Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, AlarmNotifications.CHECK_IN_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Did you pray ${prayer.english}?")
            .setContentText("Tap an answer to keep your prayer record.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "Yes", answer(PrayerStatus.PRAYED)).build())
            .addAction(Notification.Action.Builder(null, "Prayed late", answer(PrayerStatus.PRAYED_LATE)).build())
            .addAction(Notification.Action.Builder(null, "No", answer(PrayerStatus.MISSED)).build())
            .build()
        try { nm.notify(id(prayer), n) } catch (_: SecurityException) { }
    }

    fun cancel(context: Context, prayer: Prayer) {
        context.getSystemService(NotificationManager::class.java).cancel(id(prayer))
    }
}

class CheckInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayer = intent.getStringExtra(AlarmCoordinator.EXTRA_PRAYER)?.let { runCatching { Prayer.valueOf(it) }.getOrNull() } ?: return
        val date = intent.getStringExtra(CheckIns.EXTRA_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return
        val status = intent.getStringExtra(CheckIns.EXTRA_STATUS)?.let { runCatching { PrayerStatus.valueOf(it) }.getOrNull() } ?: return
        CheckIns.cancel(context, prayer)
        val pending = goAsync()
        context.container.appScope.launch {
            try { context.container.prayers.logPrayer(date, prayer, status, LogSource.CHECK_IN) } finally { pending.finish() }
        }
    }
}
