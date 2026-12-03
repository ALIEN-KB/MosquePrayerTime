package com.mosqueprayertime.core

import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventPlannerTest {
    // 2026-11-25 is a Wednesday; 2026-11-27 is a Friday.
    private val wed10am = LocalDateTime.of(2026, 11, 25, 10, 0)

    private fun rules(jummah: Boolean = true) = listOf(
        PrayerRule(Prayer.FAJR, ClockTime(5, 15)),
        PrayerRule(Prayer.ZUHR, ClockTime(1, 30)),
        PrayerRule(Prayer.ASR, ClockTime(4, 15)),
        PrayerRule(Prayer.MAGHRIB, ClockTime(5, 42)),
        PrayerRule(Prayer.ISHA, ClockTime(7, 15)),
        PrayerRule(Prayer.JUMMAH, ClockTime(2, 0), enabled = jummah),
    )

    private fun rings(events: List<PlannedEvent>) = events.filterIsInstance<PrayerRing>()

    @Test fun plansNext48HoursInOrder() {
        val events = rings(EventPlanner.plan(wed10am, rules()))
        // Wed: Zuhr..Isha (4); Thu: Fajr..Isha (5); Fri until 10:00: Fajr (1).
        assertEquals(10, events.size)
        assertEquals(events.sortedBy { it.at }, events)
        assertEquals(LocalDateTime.of(2026, 11, 25, 13, 30), events.first().at)
        assertTrue(events.all { it.at.isAfter(wed10am) && !it.at.isAfter(wed10am.plusHours(48)) })
    }

    @Test fun keysAreStableAcrossReplans() {
        val a = EventPlanner.plan(wed10am, rules()).map { it.key }
        val b = EventPlanner.plan(wed10am.plusMinutes(5), rules()).map { it.key }
        assertEquals(a, b)
        assertEquals("prayer:ASR:2026-11-25", a[1])
    }

    @Test fun jummahOnlyOnFridayAndReplacesZuhr() {
        val thuEvening = LocalDateTime.of(2026, 11, 26, 20, 0)
        val fri = rings(EventPlanner.plan(thuEvening, rules())).filter { it.jamaat.toLocalDate().dayOfMonth == 27 }
        assertTrue(fri.any { it.prayer == Prayer.JUMMAH && it.at == LocalDateTime.of(2026, 11, 27, 14, 0) })
        assertFalse(fri.any { it.prayer == Prayer.ZUHR })

        val noJummah = rings(EventPlanner.plan(thuEvening, rules(jummah = false))).filter { it.jamaat.toLocalDate().dayOfMonth == 27 }
        assertTrue(noJummah.any { it.prayer == Prayer.ZUHR })
        assertFalse(noJummah.any { it.prayer == Prayer.JUMMAH })
    }

    @Test fun minutesBeforeShiftsRingNotJamaat() {
        val r = listOf(PrayerRule(Prayer.MAGHRIB, ClockTime(5, 42), minutesBefore = 10))
        val ring = rings(EventPlanner.plan(wed10am, r)).first()
        assertEquals(LocalDateTime.of(2026, 11, 25, 17, 32), ring.at)
        assertEquals(LocalDateTime.of(2026, 11, 25, 17, 42), ring.jamaat)
    }

    @Test fun minutesBeforeCanCrossMidnight() {
        // A Fajr at 12:10 AM with 30 min before rings the previous evening.
        val r = listOf(PrayerRule(Prayer.FAJR, ClockTime(12, 10), minutesBefore = 30))
        val ring = rings(EventPlanner.plan(LocalDateTime.of(2026, 11, 25, 22, 0), r)).first()
        assertEquals(LocalDateTime.of(2026, 11, 25, 23, 40), ring.at)
        assertEquals(LocalDateTime.of(2026, 11, 26, 0, 10), ring.jamaat)
    }

    @Test fun disabledNeverRings() {
        val r = listOf(PrayerRule(Prayer.ISHA, ClockTime(8, 45), enabled = false))
        assertTrue(EventPlanner.plan(wed10am, r).isEmpty())
    }

    @Test fun snoozeReplacesTheOriginalRing() {
        val asrJamaat = LocalDateTime.of(2026, 11, 25, 16, 15)
        val now = asrJamaat.plusMinutes(1)
        val snooze = Snooze(Prayer.ASR, until = now.plusMinutes(10), jamaat = asrJamaat)
        val events = rings(EventPlanner.plan(now, rules(), listOf(snooze)))
        val asr = events.filter { it.prayer == Prayer.ASR && it.jamaat == asrJamaat }
        assertEquals(1, asr.size)
        assertTrue(asr.single().snoozed)
        assertEquals(now.plusMinutes(10), asr.single().at)
        assertEquals("snooze:ASR", asr.single().key)
    }

    @Test fun expiredSnoozeIsIgnored() {
        val asrJamaat = LocalDateTime.of(2026, 11, 25, 16, 15)
        val snooze = Snooze(Prayer.ASR, until = asrJamaat.plusMinutes(10), jamaat = asrJamaat)
        val events = rings(EventPlanner.plan(asrJamaat.plusMinutes(20), rules(), listOf(snooze)))
        assertFalse(events.any { it.snoozed })
    }

    @Test fun eventAtExactlyNowIsNotReplanned() {
        // The receiver re-plans right after an alarm fires; the alarm that just fired must not repeat.
        val asr = LocalDateTime.of(2026, 11, 25, 16, 15)
        assertFalse(rings(EventPlanner.plan(asr, rules())).any { it.prayer == Prayer.ASR && it.jamaat == asr })
    }

    @Test fun nextRingsPerPrayer() {
        val next = EventPlanner.nextRings(wed10am, rules())
        assertEquals(LocalDateTime.of(2026, 11, 26, 5, 15), next[Prayer.FAJR]!!.at)
        assertEquals(LocalDateTime.of(2026, 11, 27, 14, 0), next[Prayer.JUMMAH]!!.at)
        // Zuhr is skipped Friday, so after Thursday comes Saturday; next is today.
        assertEquals(LocalDateTime.of(2026, 11, 25, 13, 30), next[Prayer.ZUHR]!!.at)
    }
}

class FireLogAnalyzerTest {
    private val min = 60_000L

    @Test fun classifiesOutcomes() {
        val now = 1_000 * min
        val boot = 100 * min
        fun out(sched: Long, fired: Long?) = FireLogAnalyzer.outcome(FireRecord("k", sched, fired), now, boot)
        assertEquals(FireOutcome.ON_TIME, out(500 * min, 500 * min + 30_000))
        assertEquals(FireOutcome.LATE, out(500 * min, 510 * min))
        assertEquals(FireOutcome.MISSED, out(500 * min, null))
        assertEquals(FireOutcome.PENDING, out(now - min, null))
        assertEquals(FireOutcome.UNKNOWN_PHONE_RESTARTED, out(50 * min, null))
    }

    @Test fun reportIsHealthyOnlyWithoutProblems() {
        val now = 1_000 * min
        val ok = FireLogAnalyzer.report(listOf(FireRecord("a", 10 * min, 10 * min)), now, 0)
        assertTrue(ok.healthy)
        val bad = FireLogAnalyzer.report(listOf(FireRecord("a", 10 * min, null), FireRecord("b", 20 * min, 30 * min)), now, 0)
        assertFalse(bad.healthy)
        assertEquals(1, bad.missed.size); assertEquals(1, bad.late.size)
    }
}
