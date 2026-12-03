package com.mosqueprayertime.core

import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** How a prayer's jamaat time is derived. */
enum class RuleMode {
    /** The time read from the clock, every day (mosques change these in steps). */
    FIXED,
    /** Calculated start time + [PrayerRule.offsetMinutes], e.g. Maghrib = sunset + 5 min. */
    FOLLOW_CALCULATED,
}

/** The user's alarm configuration for one prayer at the active mosque. */
data class PrayerRule(
    val prayer: Prayer,
    /**
     * Jamaat time as shown on the mosque clock (12-hour, AM/PM implied by the prayer). For
     * FOLLOW_CALCULATED rules this is the time when the rule was saved, used when no location is set.
     */
    val time: ClockTime,
    val enabled: Boolean = true,
    /** Ring this many minutes before the jamaat time. */
    val minutesBefore: Int = 0,
    val mode: RuleMode = RuleMode.FIXED,
    /** FOLLOW_CALCULATED only: minutes after the calculated start. */
    val offsetMinutes: Int = 0,
    /** Serialized [ToneRef] for this prayer; null = the default tone from settings. */
    val tone: String? = null,
) {
    val fixedTime: LocalTime get() = LocalTime.of(0, 0).plusMinutes(prayer.toMinuteOfDay(time).toLong())
}

/** Something the app must do at an exact moment. Every alarm the app sets is one of these. */
sealed interface PlannedEvent {
    /** Stable identity; the same occurrence always has the same key across re-plans. */
    val key: String
    val at: LocalDateTime
}

/** Ring the alarm for a prayer. [jamaat] is the congregation time shown to the user. */
data class PrayerRing(
    val prayer: Prayer,
    val jamaat: LocalDateTime,
    override val at: LocalDateTime,
    val snoozed: Boolean = false,
) : PlannedEvent {
    override val key: String =
        if (snoozed) "snooze:${prayer.name}" else "prayer:${prayer.name}:${jamaat.toLocalDate()}"
}

/**
 * Ask "did you pray?" a while after the jamaat. The app only shows it if the prayer has no
 * log yet (e.g. the user didn't tap "I'm going").
 */
data class CheckIn(val prayer: Prayer, val jamaat: LocalDateTime, override val at: LocalDateTime) : PlannedEvent {
    override val key: String = "checkin:${prayer.name}:${jamaat.toLocalDate()}"
}

/** An active snooze for a prayer that rang and was postponed. */
data class Snooze(val prayer: Prayer, val until: LocalDateTime, val jamaat: LocalDateTime)

/**
 * Decides every timed event for the coming [horizonHours]. Pure function: the Android side only
 * registers what this returns, cancelling everything it registered before. Re-planning from scratch
 * on every change avoids the "lost alarm" bugs of incremental scheduling.
 *
 * Rules:
 *  - Jummah rings on Fridays only; when Jummah is enabled, Zuhr is skipped on Fridays.
 *  - minutesBefore shifts the ring time, never the jamaat time.
 *  - A snoozed prayer rings at the snooze time; it does not ring twice for the same jamaat.
 *  - With [checkInMinutes], a [CheckIn] follows each enabled prayer's jamaat by that many minutes.
 *  - With [Astronomy], FOLLOW rules move with the calculation and fixed times that left their
 *    prayer window are moved to the nearest valid time (see [RuleValidator]).
 */
object EventPlanner {

    fun plan(
        now: LocalDateTime,
        rules: List<PrayerRule>,
        snoozes: List<Snooze> = emptyList(),
        horizonHours: Long = 48,
        astronomy: Astronomy? = null,
        checkInMinutes: Int = 0,
    ): List<PlannedEvent> {
        val end = now.plusHours(horizonHours)
        val jummahEnabled = rules.any { it.prayer == Prayer.JUMMAH && it.enabled }
        val events = ArrayList<PlannedEvent>()

        val activeSnoozes = snoozes.filter { it.until.isAfter(now) }
        for (s in activeSnoozes) events += PrayerRing(s.prayer, s.jamaat, s.until, snoozed = true)

        var date = now.toLocalDate().minusDays(1) // minutesBefore can pull a ring into the previous day
        while (!date.isAfter(end.toLocalDate())) {
            for (rule in rules) {
                if (!rule.enabled || !ringsOn(rule.prayer, date, jummahEnabled)) continue
                val jamaat = jamaatAt(rule, date, astronomy)
                if (checkInMinutes > 0) {
                    val checkAt = jamaat.plusMinutes(checkInMinutes.toLong())
                    if (checkAt.isAfter(now) && !checkAt.isAfter(end)) events += CheckIn(rule.prayer, jamaat, checkAt)
                }
                val ringAt = jamaat.minusMinutes(rule.minutesBefore.toLong())
                if (!ringAt.isAfter(now) || ringAt.isAfter(end)) continue
                // Already handled by a snooze for this same jamaat.
                if (activeSnoozes.any { it.prayer == rule.prayer && it.jamaat == jamaat }) continue
                events += PrayerRing(rule.prayer, jamaat, ringAt)
            }
            date = date.plusDays(1)
        }
        return events.sortedBy { it.at }
    }

    /** Next ring per prayer, for display ("Rings Thu 4:15 PM"). */
    fun nextRings(
        now: LocalDateTime,
        rules: List<PrayerRule>,
        snoozes: List<Snooze> = emptyList(),
        astronomy: Astronomy? = null,
    ): Map<Prayer, PrayerRing> =
        plan(now, rules, snoozes, horizonHours = 24 * 8, astronomy = astronomy)
            .filterIsInstance<PrayerRing>()
            .groupBy { it.prayer }
            .mapValues { (_, rings) -> rings.minBy { it.at } }

    fun ringsOn(prayer: Prayer, date: LocalDate, jummahEnabled: Boolean): Boolean {
        val friday = date.dayOfWeek == DayOfWeek.FRIDAY
        return when (prayer) {
            Prayer.JUMMAH -> friday
            Prayer.ZUHR -> !(friday && jummahEnabled)
            else -> true
        }
    }

    fun jamaatAt(rule: PrayerRule, date: LocalDate, astronomy: Astronomy? = null): LocalDateTime =
        date.atTime(RuleValidator.resolve(rule, date, astronomy).time)
}
