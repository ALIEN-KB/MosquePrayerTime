package com.mosqueprayertime.core

import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/** When a prayer can be prayed on one day. [end] is exclusive; null means "until midnight". */
data class Window(val start: LocalTime, val end: LocalTime?)

/** The jamaat time used for one day, and whether a fixed time had to be moved into its window. */
data class ResolvedJamaat(val time: LocalTime, val adjusted: Boolean)

/** A fixed jamaat time that is (or will soon be) outside its prayer's window. */
data class DriftIssue(val prayer: Prayer, val firstDate: LocalDate, val time: LocalTime, val window: Window)

/**
 * Turns rules into a jamaat time per day and guards fixed times against drifting out of their
 * prayer window as the seasons change (the mosque has then almost certainly changed its clock).
 *
 * Calculation conventions differ by a few minutes for the starts of Fajr and Isha, so starts get
 * [START_TOLERANCE_MIN] of slack. Sunrise and sunset are exact, so ends get none.
 */
object RuleValidator {
    const val START_TOLERANCE_MIN = 5L
    const val LOOKAHEAD_DAYS = 7

    fun window(prayer: Prayer, day: DayTimes): Window = when (prayer) {
        Prayer.FAJR -> Window(day.fajr, day.sunrise)
        Prayer.ZUHR, Prayer.JUMMAH -> Window(day.dhuhr, day.asr)
        Prayer.ASR -> Window(day.asr, day.sunset)
        Prayer.MAGHRIB -> Window(day.sunset, day.isha)
        Prayer.ISHA -> Window(day.isha, null)
    }

    fun isValid(prayer: Prayer, time: LocalTime, day: DayTimes): Boolean {
        val w = window(prayer, day)
        val earliest = w.start.minusMinutes(START_TOLERANCE_MIN)
        return !time.isBefore(earliest) && (w.end == null || time.isBefore(w.end))
    }

    /** The jamaat time for [date]. Without [astronomy], every rule behaves as FIXED, unchecked. */
    fun resolve(rule: PrayerRule, date: LocalDate, astronomy: Astronomy?): ResolvedJamaat {
        val fixed = rule.fixedTime
        if (astronomy == null) return ResolvedJamaat(fixed, adjusted = false)
        val day = astronomy.on(date)
        if (rule.mode == RuleMode.FOLLOW_CALCULATED) {
            return ResolvedJamaat(day.start(rule.prayer).plusMinutes(rule.offsetMinutes.toLong()), adjusted = false)
        }
        if (isValid(rule.prayer, fixed, day)) return ResolvedJamaat(fixed, adjusted = false)
        // The jamaat can't happen at this time any more: use the nearest valid time.
        val w = window(rule.prayer, day)
        val nearest = if (fixed.isBefore(w.start)) w.start else w.end!!.minusMinutes(1)
        return ResolvedJamaat(nearest, adjusted = true)
    }

    /**
     * Enabled FIXED rules that are invalid on some day from [today] through the next
     * [LOOKAHEAD_DAYS] days, with the first such day.
     */
    fun drift(rules: List<PrayerRule>, today: LocalDate, astronomy: Astronomy, days: Int = LOOKAHEAD_DAYS): List<DriftIssue> {
        val jummahEnabled = rules.any { it.prayer == Prayer.JUMMAH && it.enabled }
        return rules.filter { it.enabled && it.mode == RuleMode.FIXED }.mapNotNull { rule ->
            (0 until days).asSequence()
                .map { today.plusDays(it.toLong()) }
                .filter { EventPlanner.ringsOn(rule.prayer, it, jummahEnabled) }
                .firstOrNull { !isValid(rule.prayer, rule.fixedTime, astronomy.on(it)) }
                ?.let { DriftIssue(rule.prayer, it, rule.fixedTime, window(rule.prayer, astronomy.on(it))) }
        }
    }

    /** Offset that reproduces [jamaat] on [date] when the prayer follows the calculation. */
    fun offsetFor(prayer: Prayer, jamaat: LocalTime, day: DayTimes): Int =
        Duration.between(day.start(prayer), jamaat).toMinutes().toInt()

    /**
     * Prepares a rule for saving: a FOLLOW rule's offset is set so that it reproduces the
     * confirmed [PrayerRule.time] on [date]. Without a location, FOLLOW falls back to FIXED.
     */
    fun anchor(rule: PrayerRule, date: LocalDate, astronomy: Astronomy?): PrayerRule = when {
        rule.mode != RuleMode.FOLLOW_CALCULATED -> rule
        astronomy == null -> rule.copy(mode = RuleMode.FIXED, offsetMinutes = 0)
        else -> rule.copy(offsetMinutes = offsetFor(rule.prayer, rule.fixedTime, astronomy.on(date)))
    }

    /** The rule with [PrayerRule.time] set to its jamaat on [date], for display and editing. */
    fun onDate(rule: PrayerRule, date: LocalDate, astronomy: Astronomy?): PrayerRule =
        rule.copy(time = resolve(rule, date, astronomy).time.toClockTime())
}

fun LocalTime.toClockTime(): ClockTime = ClockTime(if (hour % 12 == 0) 12 else hour % 12, minute)
