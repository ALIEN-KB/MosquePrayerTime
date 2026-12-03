package com.mosqueprayertime.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.mosqueprayertime.MosqueApp
import com.mosqueprayertime.container
import com.mosqueprayertime.content.Verses
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.ToneRef
import com.mosqueprayertime.data.toMillis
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
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase 3 through the real engine: check-ins, automatic "missed", tones and verses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackingEngineTest {
    private lateinit var app: MosqueApp
    private val nm get() = shadowOf(app.getSystemService(NotificationManager::class.java))

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private suspend fun <T> eventually(block: suspend () -> T?): T? {
        repeat(60) {
            shadowOf(Looper.getMainLooper()).idle()
            block()?.let { return it }
            delay(50)
        }
        return null
    }

    private fun checkInIntent(prayer: Prayer, jamaat: LocalDateTime) = Intent(app, EventReceiver::class.java)
        .putExtra(AlarmCoordinator.EXTRA_KEY, "checkin:${prayer.name}:${jamaat.toLocalDate()}")
        .putExtra(AlarmCoordinator.EXTRA_PRAYER, prayer.name)
        .putExtra(AlarmCoordinator.EXTRA_JAMAAT, jamaat.toMillis())
        .putExtra(AlarmCoordinator.EXTRA_CHECK_IN, true)

    @Test fun checkInAsksOnlyWhenNothingWasLoggedAndAnswerIsRecorded() = runBlocking<Unit> {
        val jamaat = LocalDateTime.now().minusMinutes(30)
        app.sendBroadcast(checkInIntent(Prayer.ASR, jamaat))
        val posted = eventually { nm.allNotifications.firstOrNull() }
        assertNotNull(posted, "check-in notification")
        assertNull(shadowOf(app).nextStartedService, "a check-in must not ring")
        assertEquals(listOf("Yes", "Prayed late", "No"), posted.actions.map { it.title.toString() })

        // Tapping "Prayed late" records it.
        shadowOf(posted.actions[1].actionIntent).savedIntent.let { app.sendBroadcast(it) }
        val log = eventually { app.container.prayers.logOf(jamaat.toLocalDate(), Prayer.ASR) }
        assertEquals(PrayerStatus.PRAYED_LATE, log?.status)
        assertEquals(LogSource.CHECK_IN, log?.source)

        // Already logged: no second question.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        app.sendBroadcast(checkInIntent(Prayer.ASR, jamaat))
        repeat(10) { shadowOf(Looper.getMainLooper()).idle(); delay(50) }
        assertEquals(0, nm.allNotifications.size)
    }

    @Test fun overduePrayersBecomeMissedButLoggedOnesStay() = runBlocking<Unit> {
        val c = app.container
        // Two days back, so every prayer of that day is past its deadline whatever the time now.
        val day = LocalDate.now().minusDays(2)
        c.settings.setTrackingSince(day.atStartOfDay().toMillis())
        c.prayers.saveRules(listOf(
            PrayerRule(Prayer.FAJR, ClockTime(5, 15)),
            PrayerRule(Prayer.ZUHR, ClockTime(1, 30)),
            PrayerRule(Prayer.ASR, ClockTime(4, 15), enabled = false),
            PrayerRule(Prayer.MAGHRIB, ClockTime(5, 42)),
            PrayerRule(Prayer.ISHA, ClockTime(7, 15)),
        ))
        c.prayers.logPrayer(day, Prayer.FAJR, PrayerStatus.PRAYED, LogSource.MANUAL)
        AlarmCoordinator.rescheduleAll(app)

        assertEquals(PrayerStatus.PRAYED, c.prayers.logOf(day, Prayer.FAJR)?.status, "manual entries win")
        for (p in listOf(Prayer.ZUHR, Prayer.MAGHRIB, Prayer.ISHA)) {
            assertEquals(LogSource.AUTO_MISSED, c.prayers.logOf(day, p)?.source, "$p on $day")
        }
        assertNull(c.prayers.logOf(day, Prayer.ASR), "alarm off: not tracked automatically")
        if (LocalTime.now().isBefore(LocalTime.of(13, 30))) {
            assertNull(c.prayers.logOf(LocalDate.now(), Prayer.FAJR), "today's Fajr is still open until Zuhr")
        }
    }

    @Test fun toneCandidatesStartWithTheChosenSoundAndFallBack() {
        val builtIn = Tones.candidates(app, ToneRef.BuiltIn("chime"))
        assertEquals(ContentResolver.SCHEME_ANDROID_RESOURCE, builtIn.first().scheme)

        val missing = Tones.candidates(app, ToneRef.UserFile("gone.mp3", "Gone"))
        assertTrue(missing.none { it.path?.endsWith("gone.mp3") == true }, "deleted file is skipped")

        File(Tones.dir(app), "adhan.mp3").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals("file", Tones.candidates(app, ToneRef.UserFile("adhan.mp3", "Adhan")).first().scheme)
    }

    @Test fun verseOfTheDayIsCompleteAndStableForADay() {
        val verses = Verses.load(app)
        val today = LocalDate.now()
        assertEquals(verses.forDate(today), verses.forDate(today))
        var date = today
        repeat(120) {
            val v = verses.forDate(date)
            val n = v.last - v.first + 1
            assertTrue(v.arabic.size == n && v.english.size == n && v.urdu.size == n, v.reference)
            assertTrue((v.arabic + v.english + v.urdu).all { it.isNotBlank() }, v.reference)
            date = date.plusDays(1)
        }
        assertEquals("﴿١٥٢﴾", Verses.ayahMarker(152))
    }
}
