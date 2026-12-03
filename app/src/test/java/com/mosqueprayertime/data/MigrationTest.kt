package com.mosqueprayertime.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Phase 1 users must keep their mosque and times when the app updates to the current schema. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test fun version1DataSurvivesUpgrade() = runBlocking<Unit> {
        helper.createDatabase(dbName, 1).apply {
            execSQL("INSERT INTO mosque (id, name, latitude, longitude, timeZone, isActive, lastScannedAt) VALUES (1, 'My mosque', NULL, NULL, 'Asia/Karachi', 1, 1000)")
            execSQL("INSERT INTO prayer_rule (mosqueId, prayer, mode, hour, minute, offsetMinutes, enabled, minutesBefore, tone) VALUES (1, 'MAGHRIB', 'FIXED', 5, 42, NULL, 1, 10, NULL)")
            close()
        }
        helper.runMigrationsAndValidate(dbName, 3, true).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, dbName).build()
        val mosque = db.mosques().active()!!
        assertNull(mosque.placeName)
        val rules = PrayerRepository(db).activeRules()
        assertEquals(1, rules.size)
        assertEquals(ClockTime(5, 42), rules[0].time)
        assertEquals(Prayer.MAGHRIB, rules[0].prayer)
        assertEquals(RuleMode.FIXED, rules[0].mode)
        assertEquals(10, rules[0].minutesBefore)
        PrayerRepository(db).adjustQaza(Prayer.FAJR, 2) // table added in version 3
        assertEquals(2, db.qaza().get(Prayer.FAJR)?.count)
        db.close()
    }
}
