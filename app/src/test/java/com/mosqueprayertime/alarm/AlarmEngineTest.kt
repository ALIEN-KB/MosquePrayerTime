package com.mosqueprayertime.alarm

import android.app.AlarmManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.mosqueprayertime.MosqueApp
import com.mosqueprayertime.container
import com.mosqueprayertime.core.EventPlanner
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Runs the real alarm engine (Room, AlarmCoordinator, EventReceiver, RingService start) on
 * Robolectric's Android framework.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmEngineTest {
    private lateinit var app: MosqueApp
    private lateinit var alarms: AlarmManager

    private val rules = listOf(
        PrayerRule(Prayer.FAJR, ClockTime(5, 15)),
        PrayerRule(Prayer.ZUHR, ClockTime(1, 30)),
        PrayerRule(Prayer.ASR, ClockTime(4, 15)),
        PrayerRule(Prayer.MAGHRIB, ClockTime(5, 42)),
        PrayerRule(Prayer.ISHA, ClockTime(7, 15)),
        PrayerRule(Prayer.JUMMAH, ClockTime(2, 0)),
    )

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        alarms = app.getSystemService(AlarmManager::class.java)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private fun scheduled() = shadowOf(alarms).scheduledAlarms

    @Test fun registersExactlyThePlanAndReplansWithoutDuplicates() = runBlocking<Unit> {
        app.container.prayers.saveRules(rules)
        AlarmCoordinator.rescheduleAll(app)
        // Default settings ask "did you pray?" 30 minutes after each jamaat.
        val expected = EventPlanner.plan(LocalDateTime.now(), rules, checkInMinutes = 30).size
        // A minute boundary may pass between planning here and in the coordinator.
        assertTrue(scheduled().size in expected - 2..expected, "scheduled ${scheduled().size}, planned $expected")
        val (checkIns, rings) = scheduled().partition { shadowOf(it.operation).savedIntent.getBooleanExtra(AlarmCoordinator.EXTRA_CHECK_IN, false) }
        assertTrue(rings.all { it.alarmClockInfo != null }, "prayer alarms must use setAlarmClock")
        assertTrue(checkIns.isNotEmpty() && checkIns.all { it.alarmClockInfo == null }, "check-ins are not alarm clocks")

        AlarmCoordinator.rescheduleAll(app)
        AlarmCoordinator.rescheduleAll(app)
        assertTrue(scheduled().size in expected - 2..expected, "re-planning must not duplicate alarms")

        app.container.prayers.saveRules(rules.map { it.copy(enabled = false) })
        AlarmCoordinator.rescheduleAll(app)
        assertEquals(0, scheduled().size, "disabled prayers must be cancelled")
    }

    @Test fun firedAlarmStartsRingingAndIsLogged() = runBlocking<Unit> {
        app.container.prayers.saveRules(rules)
        AlarmCoordinator.rescheduleAll(app)
        val next = scheduled().filter { it.alarmClockInfo != null }.minBy { it.triggerAtTime }
        val intent = shadowOf(next.operation).savedIntent
        val key = intent.getStringExtra(AlarmCoordinator.EXTRA_KEY)!!

        app.sendBroadcast(Intent(intent))
        shadowOf(Looper.getMainLooper()).idle()

        val started = shadowOf(app).nextStartedService
        assertNotNull(started)
        assertEquals(RingService::class.java.name, started.component?.className)
        assertEquals(intent.getStringExtra(AlarmCoordinator.EXTRA_PRAYER), started.getStringExtra(AlarmCoordinator.EXTRA_PRAYER))

        // The receiver records the firing time on a background coroutine.
        var fired: Long? = null
        repeat(50) {
            fired = app.container.db.fireLog().since(0).firstOrNull { it.eventKey == key }?.firedAtMillis
            if (fired != null) return@repeat
            delay(50)
        }
        assertNotNull(fired, "fire log must record when $key rang")
    }

    @Test fun snoozeIsScheduledAndReplacesTheRing() = runBlocking<Unit> {
        app.container.prayers.saveRules(rules)
        val jamaat = LocalDateTime.now().minusMinutes(1)
        app.container.prayers.snooze(Prayer.ASR, LocalDateTime.now().plusMinutes(10), jamaat)
        AlarmCoordinator.rescheduleAll(app)
        val keys = scheduled().map { shadowOf(it.operation).savedIntent.getStringExtra(AlarmCoordinator.EXTRA_KEY) }
        assertTrue("snooze:ASR" in keys, "keys: $keys")
    }

    @Test fun testAlarmSurvivesReplanning() = runBlocking<Unit> {
        AlarmCoordinator.scheduleTestAlarm(app)
        AlarmCoordinator.rescheduleAll(app)
        val keys = scheduled().map { shadowOf(it.operation).savedIntent.getStringExtra(AlarmCoordinator.EXTRA_KEY) }
        assertTrue(keys.any { it!!.startsWith("test:") }, "keys: $keys")
    }
}
