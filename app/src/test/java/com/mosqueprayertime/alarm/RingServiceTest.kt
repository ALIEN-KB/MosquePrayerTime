package com.mosqueprayertime.alarm

import android.app.AlarmManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.mosqueprayertime.MosqueApp
import com.mosqueprayertime.container
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.data.toMillis
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RingServiceTest {
    private lateinit var app: MosqueApp
    private val jamaat = LocalDateTime.now().withSecond(0).withNano(0)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private fun ring() = Robolectric.buildService(
        RingService::class.java,
        RingService.ringIntent(app, RingService.Request("prayer:ASR:${jamaat.toLocalDate()}", Prayer.ASR, jamaat.toMillis())),
    ).create().startCommand(0, 1)

    private suspend fun <T> eventually(block: suspend () -> T?): T? {
        repeat(60) {
            shadowOf(Looper.getMainLooper()).idle()
            block()?.let { return it }
            delay(50)
        }
        return null
    }

    @Test fun ringsInForegroundWithAllActions() {
        val controller = ring()
        assertNotNull(RingService.ringing.value)
        val notification = shadowOf(controller.get()).lastForegroundNotification
        assertNotNull(notification)
        assertNotNull(notification.fullScreenIntent, "must open the full-screen alarm")
        assertEquals(listOf("I'm going", "Snooze 10 min", "Dismiss"), notification.actions.map { it.title.toString() })
    }

    @Test fun imGoingStopsRingingAndRecordsPrayer() = runBlocking<Unit> {
        val controller = ring()
        controller.withIntent(RingService.action(app, RingService.ACTION_IM_GOING)).startCommand(0, 2)
        assertNull(RingService.ringing.value)
        val logged = eventually {
            app.container.prayers.logsFor(jamaat.toLocalDate()).first().firstOrNull { it.prayer == Prayer.ASR }
        }
        assertNotNull(logged)
        assertEquals(PrayerStatus.PRAYED, logged.status)
    }

    @Test fun snoozeSchedulesARingAtTheChosenTime() = runBlocking<Unit> {
        app.container.prayers.saveRules(listOf(PrayerRule(Prayer.ASR, ClockTime(4, 15))))
        val controller = ring()
        val before = System.currentTimeMillis()
        controller.withIntent(RingService.action(app, RingService.ACTION_SNOOZE, 20)).startCommand(0, 2)
        assertNull(RingService.ringing.value)

        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        val snoozeAlarm = eventually {
            alarms.scheduledAlarms.firstOrNull {
                shadowOf(it.operation).savedIntent.getStringExtra(AlarmCoordinator.EXTRA_KEY) == "snooze:ASR"
            }
        }
        assertNotNull(snoozeAlarm, "snooze alarm must be registered")
        val minutes = (snoozeAlarm.triggerAtTime - before) / 60_000.0
        assertTrue(minutes in 19.0..20.5, "snooze in $minutes min")
    }
}
