package com.mosqueprayertime.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mosqueprayertime.R
import com.mosqueprayertime.container
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.ToneRef
import com.mosqueprayertime.data.AlarmSettings
import com.mosqueprayertime.data.toLocalDateTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime

/**
 * Foreground service that rings an alarm: looping alarm-stream sound with a volume ramp,
 * vibration, a full-screen notification, and the I'm going / Snooze / Dismiss actions.
 * Stops itself after [RING_TIMEOUT_MILLIS] if nobody responds.
 */
class RingService : Service() {

    data class Request(
        val key: String,
        val prayer: Prayer?,
        val jamaatMillis: Long,
        val test: Boolean = false,
    )

    companion object {
        private const val ACTION_RING = "com.mosqueprayertime.RING"
        const val ACTION_IM_GOING = "com.mosqueprayertime.IM_GOING"
        const val ACTION_SNOOZE = "com.mosqueprayertime.SNOOZE"
        const val ACTION_DISMISS = "com.mosqueprayertime.DISMISS"
        const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
        private const val NOTIFICATION_ID = 42
        const val RING_TIMEOUT_MILLIS = 5 * 60_000L

        private val _ringing = MutableStateFlow<Request?>(null)
        /** The alarm currently ringing, observed by [AlarmActivity]. */
        val ringing: StateFlow<Request?> = _ringing

        fun start(context: Context, r: Request) {
            ContextCompat.startForegroundService(context, ringIntent(context, r))
        }

        fun ringIntent(context: Context, r: Request): Intent =
            Intent(context, RingService::class.java).setAction(ACTION_RING)
                .putExtra(AlarmCoordinator.EXTRA_KEY, r.key)
                .putExtra(AlarmCoordinator.EXTRA_PRAYER, r.prayer?.name)
                .putExtra(AlarmCoordinator.EXTRA_JAMAAT, r.jamaatMillis)
                .putExtra(AlarmCoordinator.EXTRA_TEST, r.test)

        fun action(context: Context, action: String, snoozeMinutes: Int? = null): Intent =
            Intent(context, RingService::class.java).setAction(action).apply {
                snoozeMinutes?.let { putExtra(EXTRA_SNOOZE_MINUTES, it) }
            }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var current: Request? = null
    private var settings = AlarmSettings()
    private var tone: ToneRef = ToneRef.Default

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RING -> ring(intent)
            ACTION_IM_GOING -> finish { r ->
                val p = r.prayer ?: return@finish
                container.prayers.logPrayer(r.jamaatMillis.toLocalDateTime().toLocalDate(), p, PrayerStatus.PRAYED, LogSource.ALARM_IM_GOING)
            }
            ACTION_SNOOZE -> {
                val minutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, settings.snoozeMinutes)
                finish { r ->
                    val p = r.prayer ?: return@finish
                    container.prayers.snooze(p, LocalDateTime.now().plusMinutes(minutes.toLong()), r.jamaatMillis.toLocalDateTime())
                    AlarmCoordinator.rescheduleAll(this)
                }
            }
            ACTION_DISMISS -> finish { }
            else -> if (current == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun ring(intent: Intent) {
        val r = Request(
            key = intent.getStringExtra(AlarmCoordinator.EXTRA_KEY) ?: "unknown",
            prayer = intent.getStringExtra(AlarmCoordinator.EXTRA_PRAYER)?.let { runCatching { Prayer.valueOf(it) }.getOrNull() },
            jamaatMillis = intent.getLongExtra(AlarmCoordinator.EXTRA_JAMAAT, System.currentTimeMillis()),
            test = intent.getBooleanExtra(AlarmCoordinator.EXTRA_TEST, false),
        )
        // Settings are tiny and local; reading them synchronously keeps startForeground prompt.
        settings = runCatching { runBlocking { container.settings.current() } }.getOrDefault(AlarmSettings())
        // The prayer's own tone, else the default tone from settings.
        tone = runCatching {
            val own = r.prayer?.let { p -> runBlocking { container.prayers.activeRules() }.firstOrNull { it.prayer == p }?.tone }
            ToneRef.parse(own ?: settings.defaultTone)
        }.getOrDefault(ToneRef.Default)

        stopSound() // a new alarm replaces one that is still ringing
        // Publish the state before the notification: its full-screen intent opens AlarmActivity,
        // which closes itself if nothing is ringing.
        current = r
        _ringing.value = r
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(r),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
        startSound()
        if (settings.vibrate) startVibration()
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ finish { } }, RING_TIMEOUT_MILLIS)
        if (settings.gradualVolume) rampVolume(step = 0)
    }

    /** Stops the sound immediately, runs [work] (DB writes), then stops the service. */
    private fun finish(work: suspend (Request) -> Unit) {
        val r = current
        stopSound()
        handler.removeCallbacksAndMessages(null)
        current = null
        _ringing.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (r == null) { stopSelf(); return }
        container.appScope.launch {
            try { work(r) } finally { handler.post { if (current == null) stopSelf() } }
        }
    }

    // ------------------------------------------------------------------ sound & vibration

    private fun startSound() {
        // The chosen tone first, then the phone's sounds, so an alarm is never silent.
        for (uri in Tones.candidates(this, tone)) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(Tones.alarmAttributes)
                mp.setDataSource(this, uri)
                mp.isLooping = true
                mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
                mp.prepare()
                val v = if (settings.gradualVolume) 0.15f else 1f
                mp.setVolume(v, v)
                mp.start()
                player = mp
                return
            } catch (e: Exception) {
                mp.release()
            }
        }
    }

    private fun rampVolume(step: Int) {
        val steps = 15 // 0.15 → 1.0 over ~30 s
        val mp = player ?: return
        val v = (0.15f + 0.85f * step / steps).coerceAtMost(1f)
        runCatching { mp.setVolume(v, v) }
        if (step < steps) handler.postDelayed({ rampVolume(step + 1) }, 2_000)
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        }
        vibrator = v
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 700), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            v.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun stopSound() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        vibrator?.cancel()
        vibrator = null
    }

    override fun onDestroy() {
        stopSound()
        handler.removeCallbacksAndMessages(null)
        if (current != null) _ringing.value = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notification

    private fun buildNotification(r: Request): Notification {
        val fullScreen = PendingIntent.getActivity(
            this, 1, Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun actionIntent(code: Int, action: String) = PendingIntent.getService(
            this, code, action(this, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (r.test) "Test alarm" else "${r.prayer?.english} jamaat"
        val text = if (r.test) "Your alarms can ring on this phone." else "${r.prayer?.arabic} · time for prayer"
        val b = NotificationCompat.Builder(this, AlarmNotifications.RINGING_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
        if (!r.test && r.prayer != null) {
            b.addAction(0, "I'm going", actionIntent(10, ACTION_IM_GOING))
            b.addAction(0, "Snooze ${settings.snoozeMinutes} min", actionIntent(11, ACTION_SNOOZE))
        }
        b.addAction(0, if (r.test) "Stop" else "Dismiss", actionIntent(12, ACTION_DISMISS))
        return b.build()
    }
}

object AlarmNotifications {
    /** Silent channel: [RingService] plays the sound itself so it can loop and ramp volume. */
    const val RINGING_CHANNEL = "alarm_ringing"
    const val WARNING_CHANNEL = "reliability"
    const val TIMES_CHANNEL = "time_changes"
    const val CHECK_IN_CHANNEL = "check_in"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("prayer_alarm") // MVP channel that played its own sound
        if (nm.getNotificationChannel(RINGING_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(RINGING_CHANNEL, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Shown while a prayer alarm is ringing"
                    setSound(null, null)
                    enableVibration(false)
                    setBypassDnd(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }
        if (nm.getNotificationChannel(WARNING_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(WARNING_CHANNEL, "Alarm problems", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Warns when your phone delayed or blocked an alarm"
                },
            )
        }
        if (nm.getNotificationChannel(CHECK_IN_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHECK_IN_CHANNEL, "Did you pray?", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Asks after jamaat whether you prayed, to keep your prayer record"
                },
            )
        }
        if (nm.getNotificationChannel(TIMES_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(TIMES_CHANNEL, "Mosque time changes", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Tells you when your mosque has probably changed its jamaat times"
                },
            )
        }
    }
}
