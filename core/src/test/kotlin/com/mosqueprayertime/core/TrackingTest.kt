package com.mosqueprayertime.core

import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackingTest {
    private val wed = LocalDate.of(2026, 11, 25)
    private val fri = LocalDate.of(2026, 11, 27)
    private val rules = listOf(
        PrayerRule(Prayer.FAJR, ClockTime(5, 15)),
        PrayerRule(Prayer.ZUHR, ClockTime(1, 30)),
        PrayerRule(Prayer.ASR, ClockTime(4, 15)),
        PrayerRule(Prayer.MAGHRIB, ClockTime(5, 42)),
        PrayerRule(Prayer.ISHA, ClockTime(7, 15)),
        PrayerRule(Prayer.JUMMAH, ClockTime(2, 0)),
    )

    // ------------------------------------------------------------ check-in events

    @Test fun checkInFollowsEachJamaat() {
        val events = EventPlanner.plan(wed.atTime(10, 0), rules, checkInMinutes = 30)
        val checkIns = events.filterIsInstance<CheckIn>()
        assertEquals(events.filterIsInstance<PrayerRing>().size, checkIns.size)
        val zuhr = checkIns.first { it.prayer == Prayer.ZUHR }
        assertEquals(wed.atTime(14, 0), zuhr.at)
        assertEquals("checkin:ZUHR:2026-11-25", zuhr.key)
        assertTrue(EventPlanner.plan(wed.atTime(10, 0), rules).none { it is CheckIn }, "off by default")
    }

    // ------------------------------------------------------------ missed

    @Test fun prayerBecomesMissedWhenNextJamaatPasses() {
        val since = wed.atStartOfDay()
        // 16:20 on Wednesday: Fajr (deadline Zuhr 13:30) and Zuhr (deadline Asr 16:15) are overdue.
        val overdue = MissedFinalizer.overdue(wed.atTime(16, 20), rules, emptySet(), since)
        assertEquals(listOf(wed to Prayer.FAJR, wed to Prayer.ZUHR), overdue)
        // Logged prayers are left alone.
        val logged = setOf(wed to Prayer.FAJR)
        assertEquals(listOf(wed to Prayer.ZUHR), MissedFinalizer.overdue(wed.atTime(16, 20), rules, logged, since))
    }

    @Test fun ishaDeadlineIsNextFajr() {
        val since = wed.atStartOfDay()
        val beforeFajr = MissedFinalizer.overdue(wed.plusDays(1).atTime(5, 0), rules, emptySet(), since)
        assertTrue((wed to Prayer.ISHA) !in beforeFajr)
        val afterFajr = MissedFinalizer.overdue(wed.plusDays(1).atTime(5, 16), rules, emptySet(), since)
        assertTrue((wed to Prayer.ISHA) in afterFajr)
    }

    @Test fun fridayUsesJummahAndSkipsDisabledAndPreTrackingPrayers() {
        val since = fri.atTime(9, 0) // tracking started after Fajr
        val r = rules.map { if (it.prayer == Prayer.ASR) it.copy(enabled = false) else it }
        val overdue = MissedFinalizer.overdue(fri.atTime(23, 0), r, emptySet(), since)
        assertEquals(listOf(fri to Prayer.JUMMAH, fri to Prayer.MAGHRIB), overdue)
    }

    // ------------------------------------------------------------ stats

    private fun day(d: LocalDate, vararg s: PrayerStatus) =
        listOf(Prayer.FAJR, Prayer.ZUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA).zip(s).map { LogEntry(d, it.first, it.second) }

    @Test fun totalsRatesAndStreaks() {
        val p = PrayerStatus.PRAYED
        val m = PrayerStatus.MISSED
        val l = PrayerStatus.PRAYED_LATE
        val start = LocalDate.of(2026, 11, 20)
        val logs = day(start, p, p, p, p, p) +
            day(start.plusDays(1), m, p, p, p, p) +
            day(start.plusDays(2), p, l, p, p, p) +
            day(start.plusDays(3), p, p, p, p, p) +
            listOf(LogEntry(start.plusDays(4), Prayer.FAJR, p)) // today, in progress
        val s = StatsCalculator.compute(logs, start, start.plusDays(4))
        assertEquals(19, s.prayed)
        assertEquals(1, s.late)
        assertEquals(1, s.missed)
        assertEquals(2, s.currentStreak, "today in progress doesn't break the streak")
        assertEquals(2, s.bestStreak)
        assertEquals(mapOf(start to 5, start.plusDays(1) to 4, start.plusDays(2) to 5, start.plusDays(3) to 5, start.plusDays(4) to 1), s.perDay)
        assertEquals(0.8, s.perPrayer.first { it.prayer == Prayer.FAJR }.rate!!, 1e-9)
    }

    @Test fun jummahCountsAsZuhrAndMissingDataHasNoRate() {
        val s = StatsCalculator.compute(listOf(LogEntry(fri, Prayer.JUMMAH, PrayerStatus.PRAYED)), fri, fri)
        assertEquals(1, s.perPrayer.first { it.prayer == Prayer.ZUHR }.prayed)
        assertNull(s.perPrayer.first { it.prayer == Prayer.ASR }.rate)
        assertTrue(s.insights.isEmpty())
    }

    @Test fun suggestsHelpForTheWeakestPrayer() {
        val start = LocalDate.of(2026, 11, 1)
        val logs = (0L until 10).flatMap { i ->
            val d = start.plusDays(i)
            day(d, if (i < 6) PrayerStatus.MISSED else PrayerStatus.PRAYED, PrayerStatus.PRAYED, PrayerStatus.PRAYED, PrayerStatus.PRAYED, PrayerStatus.PRAYED)
        }
        val s = StatsCalculator.compute(logs, start, start.plusDays(9))
        assertTrue(s.insights.any { it.startsWith("Fajr is the prayer you miss most") }, "${s.insights}")
        assertTrue(s.insights.any { it.startsWith("All five prayers for 4 days") }, "${s.insights}")
    }

    // ------------------------------------------------------------ tones

    @Test fun toneRefRoundTripsAndRejectsBadValues() {
        val tones = listOf(
            ToneRef.BuiltIn("chime"),
            ToneRef.System("content://media/internal/audio/media/12", "Morning Glory"),
            ToneRef.UserFile("adhan-1700000000.mp3", "Adhan Makkah"),
        )
        for (t in tones) assertEquals(t, ToneRef.parse(t.serialize()))
        assertEquals(ToneRef.Default, ToneRef.parse(null))
        assertEquals(ToneRef.Default, ToneRef.parse("file:../../etc/passwd\nx"), "no path traversal")
        assertEquals(ToneRef.Default, ToneRef.parse("nonsense"))
        assertEquals("Soft chime", ToneRef.BuiltIn("chime").label())
    }
}
