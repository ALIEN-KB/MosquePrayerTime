package com.mosqueprayertime.alarm

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.mosqueprayertime.MainActivity
import com.mosqueprayertime.container
import com.mosqueprayertime.core.DriftIssue
import com.mosqueprayertime.ui.driftMessage

/**
 * Posts "your mosque has probably changed its times" once per distinct warning. The same
 * warning is checked after every alarm, so the last notified one is remembered.
 */
object TimeChangeNotifier {
    private const val ID = 2001

    suspend fun update(context: Context, issues: List<DriftIssue>) {
        val settings = context.container.settings
        val signature = issues.joinToString { "${it.prayer}:${it.firstDate}:${it.time}" }
        val nm = context.getSystemService(NotificationManager::class.java)
        if (issues.isEmpty()) {
            nm.cancel(ID)
            if (settings.driftNotified().isNotEmpty()) settings.setDriftNotified("")
            return
        }
        if (signature == settings.driftNotified()) return
        settings.setDriftNotified(signature)
        if (!nm.areNotificationsEnabled()) return

        val open = PendingIntent.getActivity(
            context, ID, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = driftMessage(issues)
        val n = Notification.Builder(context, AlarmNotifications.TIMES_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Your mosque has probably changed its times")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText("$text Rescan the clock to keep your alarms right."))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(ID, n)
        } catch (_: SecurityException) {
            // Notification permission revoked between the check and the post.
        }
    }
}
