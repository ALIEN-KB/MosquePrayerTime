package com.mosqueprayertime.scanner

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SevenSegmentTest {
    @Test fun decodesAllDigits() {
        val s = SevenSegment
        assertEquals(0, s.decode(s.A or s.B or s.C or s.D or s.E or s.F).digit)
        assertEquals(5, s.decode(s.A or s.C or s.D or s.F or s.G).digit)
        assertEquals(8, s.decode(0b1111111).digit)
    }

    @Test fun toleratesOneMissingSegment() {
        // An 8 missing its bottom-left segment is nearest to 9.
        val m = SevenSegment.decode(SevenSegment.A or SevenSegment.B or SevenSegment.C or SevenSegment.D or SevenSegment.F or SevenSegment.G)
        assertEquals(9, m.digit); assertEquals(0, m.distance)
        // A 4 missing segment f → b,c,g: closest is 4 at distance 1.
        assertEquals(1, SevenSegment.decode(SevenSegment.B or SevenSegment.C or SevenSegment.G).distance)
    }
}

class PrayerRulesTest {
    private fun times(vararg s: String) = s.map { v -> v.split(":").let { ClockTime(it[0].toInt(), it[1].toInt()) } }

    @Test fun saneScheduleHasNoViolations() {
        assertEquals(0, PrayerRules.violations(times("4:20", "1:30", "5:15", "6:55", "8:45", "2:00")))
    }

    @Test fun misreadIsFlagged() {
        // Asr misread as 7:15 is both implausible and after Maghrib.
        assertEquals(2, PrayerRules.violations(times("4:20", "1:30", "7:15", "6:55", "8:45", "2:00")))
    }

    @Test fun amPmInference() {
        assertEquals(4 * 60 + 20, Prayer.FAJR.toMinuteOfDay(ClockTime(4, 20)))
        assertEquals(12 * 60 + 30, Prayer.ZUHR.toMinuteOfDay(ClockTime(12, 30)))
        assertEquals(13 * 60 + 30, Prayer.ZUHR.toMinuteOfDay(ClockTime(1, 30)))
        assertEquals(20 * 60 + 45, Prayer.ISHA.toMinuteOfDay(ClockTime(8, 45)))
    }
}

class AlarmPlannerTest {
    // 2026-11-25 is a Wednesday; 2026-11-27 is a Friday.
    private val wed = LocalDateTime.of(2026, 11, 25, 10, 0)

    @Test fun laterTodayOrTomorrow() {
        val asr = PrayerAlarm(Prayer.ASR, ClockTime(4, 15))
        assertEquals(LocalDateTime.of(2026, 11, 25, 16, 15), AlarmPlanner.nextTrigger(asr, wed, false))
        val fajr = PrayerAlarm(Prayer.FAJR, ClockTime(5, 15))
        assertEquals(LocalDateTime.of(2026, 11, 26, 5, 15), AlarmPlanner.nextTrigger(fajr, wed, false))
    }

    @Test fun minutesBefore() {
        val maghrib = PrayerAlarm(Prayer.MAGHRIB, ClockTime(5, 42), minutesBefore = 10)
        assertEquals(LocalDateTime.of(2026, 11, 25, 17, 32), AlarmPlanner.nextTrigger(maghrib, wed, false))
    }

    @Test fun jummahOnlyOnFridayAndReplacesZuhr() {
        val jummah = PrayerAlarm(Prayer.JUMMAH, ClockTime(2, 0))
        assertEquals(LocalDateTime.of(2026, 11, 27, 14, 0), AlarmPlanner.nextTrigger(jummah, wed, true))
        val thursdayEvening = LocalDateTime.of(2026, 11, 26, 20, 0)
        val zuhr = PrayerAlarm(Prayer.ZUHR, ClockTime(1, 30))
        assertEquals(LocalDateTime.of(2026, 11, 28, 13, 30), AlarmPlanner.nextTrigger(zuhr, thursdayEvening, true))
        assertEquals(LocalDateTime.of(2026, 11, 27, 13, 30), AlarmPlanner.nextTrigger(zuhr, thursdayEvening, false))
    }

    @Test fun disabledNeverRings() {
        assertNull(AlarmPlanner.nextTrigger(PrayerAlarm(Prayer.ISHA, ClockTime(8, 45), enabled = false), wed, false))
    }
}

class FrameVoterTest {
    private fun result(vararg s: String) = ScanResult(
        times = s.map { v -> v.split(":").let { ClockTime(it[0].toInt(), it[1].toInt()) } },
        highlighted = 2, prayerRows = emptyList(), allRows = emptyList(), scaleToInput = 1.0, ruleViolations = 0,
    )

    @Test fun majorityWinsOverOccasionalMisread() {
        val v = FrameVoter(requiredVotes = 3)
        val good = result("4:20", "1:30", "5:15", "6:55", "8:45", "2:00")
        val bad = result("4:28", "1:30", "5:15", "6:55", "8:45", "2:00")
        v.add(good); v.add(bad)
        assertNull(v.consensus())
        v.add(good); v.add(good)
        val c = assertNotNull(v.consensus())
        assertEquals("4:20", c.times[0].toString())
        assertEquals(2, c.highlighted)
    }
}

class RgbImageTest {
    @Test fun rotation() {
        // 2x1 image [a b] rotated 90° clockwise becomes a 1x2 column [a; b].
        val img = RgbImage(2, 1, intArrayOf(1, 2))
        val r90 = img.rotated(90)
        assertEquals(1, r90.width); assertEquals(2, r90.height)
        assertEquals(listOf(1, 2), r90.pixels.toList())
        val r270 = img.rotated(270)
        assertEquals(listOf(2, 1), r270.pixels.toList())
        assertEquals(listOf(2, 1), img.rotated(180).pixels.toList())
    }
}
