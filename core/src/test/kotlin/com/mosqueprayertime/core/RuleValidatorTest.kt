package com.mosqueprayertime.core

import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RuleValidatorTest {
    private fun t(h: Int, m: Int) = LocalTime.of(h, m)

    /** Winter-like day; every following day the sun sets one minute later. */
    private val astro = Astronomy { date ->
        val shift = (date.toEpochDay() - LocalDate.of(2026, 12, 1).toEpochDay())
        DayTimes(
            date, fajr = t(5, 30), sunrise = t(6, 55).plusMinutes(-shift), dhuhr = t(12, 10), asr = t(15, 20),
            sunset = t(17, 5).plusMinutes(shift), isha = t(18, 30),
        )
    }
    private val dec1 = LocalDate.of(2026, 12, 1) // a Tuesday

    @Test fun validFixedTimeIsUnchanged() {
        val r = RuleValidator.resolve(PrayerRule(Prayer.FAJR, ClockTime(6, 15)), dec1, astro)
        assertEquals(ResolvedJamaat(t(6, 15), adjusted = false), r)
    }

    @Test fun startHasToleranceButEndDoesNot() {
        val day = astro.on(dec1)
        assertTrue(RuleValidator.isValid(Prayer.ASR, t(15, 16), day), "4 min before calculated Asr is within tolerance")
        assertFalse(RuleValidator.isValid(Prayer.ASR, t(15, 14), day))
        assertTrue(RuleValidator.isValid(Prayer.FAJR, t(6, 54), day))
        assertFalse(RuleValidator.isValid(Prayer.FAJR, t(6, 55), day), "nothing at or after sunrise")
        assertTrue(RuleValidator.isValid(Prayer.ISHA, t(23, 30), day))
    }

    @Test fun fixedTimeOutsideWindowMovesToNearestValidTime() {
        // Fajr 7:00 after sunrise 6:55 → one minute before sunrise.
        assertEquals(ResolvedJamaat(t(6, 54), true), RuleValidator.resolve(PrayerRule(Prayer.FAJR, ClockTime(7, 0)), dec1, astro))
        // Asr 3:00 before 3:20 (more than the tolerance) → Asr start.
        assertEquals(ResolvedJamaat(t(15, 20), true), RuleValidator.resolve(PrayerRule(Prayer.ASR, ClockTime(3, 0)), dec1, astro))
    }

    @Test fun followRuleIsStartPlusOffset() {
        val maghrib = PrayerRule(Prayer.MAGHRIB, ClockTime(5, 10), mode = RuleMode.FOLLOW_CALCULATED, offsetMinutes = 5)
        assertEquals(t(17, 10), RuleValidator.resolve(maghrib, dec1, astro).time)
        assertEquals(t(17, 20), RuleValidator.resolve(maghrib, dec1.plusDays(10), astro).time)
    }

    @Test fun withoutAstronomyFixedTimeIsUsed() {
        val maghrib = PrayerRule(Prayer.MAGHRIB, ClockTime(5, 10), mode = RuleMode.FOLLOW_CALCULATED, offsetMinutes = 5)
        assertEquals(ResolvedJamaat(t(17, 10), false), RuleValidator.resolve(maghrib, dec1, null))
    }

    @Test fun offsetRoundTrips() {
        val day = astro.on(dec1)
        val offset = RuleValidator.offsetFor(Prayer.MAGHRIB, t(17, 12), day)
        assertEquals(7, offset)
        val rule = PrayerRule(Prayer.MAGHRIB, ClockTime(5, 12), mode = RuleMode.FOLLOW_CALCULATED, offsetMinutes = offset)
        assertEquals(t(17, 12), RuleValidator.resolve(rule, dec1, astro).time)
    }

    @Test fun driftFindsTheFirstInvalidDay() {
        // Fajr 6:50: sunrise moves 1 min earlier per day → invalid once sunrise <= 6:50, i.e. Dec 6.
        val rules = listOf(PrayerRule(Prayer.FAJR, ClockTime(6, 50)), PrayerRule(Prayer.ISHA, ClockTime(7, 30)))
        val issues = RuleValidator.drift(rules, dec1, astro)
        assertEquals(1, issues.size)
        assertEquals(Prayer.FAJR, issues[0].prayer)
        assertEquals(LocalDate.of(2026, 12, 6), issues[0].firstDate)
        assertEquals(t(6, 50), issues[0].window.end)

        // Far enough ahead that the next 7 days are fine.
        assertTrue(RuleValidator.drift(listOf(PrayerRule(Prayer.FAJR, ClockTime(6, 0))), dec1, astro).isEmpty())
    }

    @Test fun driftIgnoresFollowAndDisabledRules() {
        val rules = listOf(
            PrayerRule(Prayer.FAJR, ClockTime(7, 30), enabled = false),
            PrayerRule(Prayer.MAGHRIB, ClockTime(5, 0), mode = RuleMode.FOLLOW_CALCULATED, offsetMinutes = 3),
        )
        assertTrue(RuleValidator.drift(rules, dec1, astro).isEmpty())
    }

    @Test fun driftSkipsZuhrOnFridayWhenJummahReplacesIt() {
        // Zuhr 3:30 PM is after Asr 3:20 every day; Jummah 1:30 is fine.
        val fri = LocalDate.of(2026, 12, 4)
        val rules = listOf(PrayerRule(Prayer.ZUHR, ClockTime(3, 30)), PrayerRule(Prayer.JUMMAH, ClockTime(1, 30)))
        val issues = RuleValidator.drift(rules, fri, astro, days = 1)
        assertTrue(issues.isEmpty(), "Zuhr doesn't ring on Friday: $issues")
        assertEquals(1, RuleValidator.drift(rules, fri.plusDays(1), astro, days = 1).size)
    }

    @Test fun plannerUsesEachDaysSunsetAndAdjustsInvalidTimes() {
        val rules = listOf(
            PrayerRule(Prayer.MAGHRIB, ClockTime(5, 10), mode = RuleMode.FOLLOW_CALCULATED, offsetMinutes = 5),
            PrayerRule(Prayer.ASR, ClockTime(3, 0)),
        )
        val rings = EventPlanner.plan(LocalDateTime.of(2026, 12, 1, 12, 0), rules, astronomy = astro)
            .filterIsInstance<PrayerRing>()
        val maghribs = rings.filter { it.prayer == Prayer.MAGHRIB }.map { it.jamaat }
        assertEquals(listOf(LocalDateTime.of(2026, 12, 1, 17, 10), LocalDateTime.of(2026, 12, 2, 17, 11)), maghribs)
        assertTrue(rings.filter { it.prayer == Prayer.ASR }.all { it.jamaat.toLocalTime() == t(15, 20) })
    }

    @Test fun realCalculationDetectsSpringIshaDrift() {
        // Isha jamaat 7:15 PM in Lahore is fine in winter but before Isha starts by spring.
        val calc = PrayerCalculator(31.5204, 74.3587, ZoneId.of("Asia/Karachi"))
        val rule = listOf(PrayerRule(Prayer.ISHA, ClockTime(7, 15)))
        var firstBad = LocalDate.of(2027, 1, 1)
        while (RuleValidator.isValid(Prayer.ISHA, t(19, 15), calc.on(firstBad))) firstBad = firstBad.plusDays(1)
        assertTrue(firstBad.monthValue in 3..5, "first invalid $firstBad")

        assertTrue(RuleValidator.drift(rule, firstBad.minusDays(10), calc).isEmpty())
        val issue = RuleValidator.drift(rule, firstBad.minusDays(3), calc).singleOrNull()
        assertNotNull(issue)
        assertEquals(firstBad, issue.firstDate)
    }

    @Test fun anchorSetsOffsetFromConfirmedTimeAndFallsBackWithoutLocation() {
        val follow = PrayerRule(Prayer.MAGHRIB, ClockTime(5, 13), mode = RuleMode.FOLLOW_CALCULATED)
        assertEquals(8, RuleValidator.anchor(follow, dec1, astro).offsetMinutes)
        assertEquals(RuleMode.FIXED, RuleValidator.anchor(follow, dec1, null).mode)
        val shown = RuleValidator.onDate(RuleValidator.anchor(follow, dec1, astro), dec1.plusDays(5), astro)
        assertEquals(ClockTime(5, 18), shown.time)
    }
}
