package com.mosqueprayertime.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.mosqueprayertime.MosqueApp
import com.mosqueprayertime.container
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.data.toLocalDateTime
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Phase 2 through the real engine: Maghrib follows sunset, and drift is notified once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalculatedTimesTest {
    private lateinit var app: MosqueApp
    private val originalZone = TimeZone.getDefault()
    private val lahore = ZoneId.of("Asia/Karachi")

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone(lahore)) // the phone is where the mosque is
        app = ApplicationProvider.getApplicationContext()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After fun tearDown() = TimeZone.setDefault(originalZone)

    private fun scheduled(prayer: Prayer) = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .map { shadowOf(it.operation).savedIntent }
        .filter { it.getStringExtra(AlarmCoordinator.EXTRA_PRAYER) == prayer.name }
        .map { it.getLongExtra(AlarmCoordinator.EXTRA_JAMAAT, 0).toLocalDateTime() }
        .sorted()

    @Test fun maghribFollowsEachDaysSunset() = runBlocking<Unit> {
        val c = app.container
        c.prayers.setLocation(31.5204, 74.3587, lahore, "Lahore")
        c.prayers.saveRules(listOf(PrayerRule(Prayer.MAGHRIB, ClockTime(5, 30), mode = RuleMode.FOLLOW_CALCULATED, offsetMinutes = 5)))
        AlarmCoordinator.rescheduleAll(app)

        val calc = c.prayers.calculator(c.settings)!!
        val jamaats = scheduled(Prayer.MAGHRIB)
        assertTrue(jamaats.size >= 1, "maghrib alarms: $jamaats")
        for (j in jamaats) assertEquals(calc.on(j.toLocalDate()).sunset.plusMinutes(5), j.toLocalTime())
    }

    @Test fun driftIsNotifiedOnceAndClearedWhenFixed() = runBlocking<Unit> {
        val c = app.container
        c.prayers.setLocation(31.5204, 74.3587, lahore, "Lahore")
        // 7:55 AM is after sunrise in Lahore all year, so this Fajr time is never valid.
        c.prayers.saveRules(listOf(PrayerRule(Prayer.FAJR, ClockTime(7, 55))))
        val sunrise = c.prayers.calculator(c.settings)!!.on(LocalDate.now()).sunrise
        assertTrue(sunrise.isBefore(java.time.LocalTime.of(7, 55)), "sunrise $sunrise")

        val manager = app.getSystemService(NotificationManager::class.java)
        val nm = shadowOf(manager)
        AlarmCoordinator.rescheduleAll(app)
        assertEquals(1, nm.allNotifications.size)
        manager.cancelAll()
        AlarmCoordinator.rescheduleAll(app)
        assertEquals(0, nm.allNotifications.size, "the same warning must not repeat after every alarm")

        // The alarm itself is moved to just before sunrise.
        assertTrue(scheduled(Prayer.FAJR).all { it.toLocalTime() == c.prayers.calculator(c.settings)!!.on(it.toLocalDate()).sunrise.minusMinutes(1) })

        c.prayers.saveRules(listOf(PrayerRule(Prayer.FAJR, ClockTime(5, 30))))
        AlarmCoordinator.rescheduleAll(app)
        assertEquals("", c.settings.driftNotified())
    }
}
