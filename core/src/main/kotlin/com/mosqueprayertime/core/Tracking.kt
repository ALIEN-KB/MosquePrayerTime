package com.mosqueprayertime.core

import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDate
import java.time.LocalDateTime

/** Whether the user prayed a given prayer on a given day. */
enum class PrayerStatus { PRAYED, PRAYED_LATE, MISSED }

/** How a [PrayerStatus] was recorded. Manual edits always win over automatic ones. */
enum class LogSource { ALARM_IM_GOING, CHECK_IN, MANUAL, AUTO_MISSED }

data class LogEntry(val date: LocalDate, val prayer: Prayer, val status: PrayerStatus)

/** The five daily slots. On Fridays the Zuhr slot is Jummah when Jummah is enabled. */
fun dailySlots(date: LocalDate, jummahEnabled: Boolean): List<Prayer> =
    Prayer.entries.filter { EventPlanner.ringsOn(it, date, jummahEnabled) }
        .sortedBy { if (it == Prayer.JUMMAH) Prayer.ZUHR.ordinal else it.ordinal }

/**
 * Marks prayers as missed once the next prayer's jamaat has passed with nothing logged.
 * Runs inside every re-plan, so it needs no background job of its own.
 */
object MissedFinalizer {
    /**
     * Enabled prayers since [trackingSince] (looking back at most [lookbackDays]) whose next
     * prayer's jamaat is before [now] and that have no entry in [logged].
     */
    fun overdue(
        now: LocalDateTime,
        rules: List<PrayerRule>,
        logged: Set<Pair<LocalDate, Prayer>>,
        trackingSince: LocalDateTime,
        astronomy: Astronomy? = null,
        lookbackDays: Long = 7,
    ): List<Pair<LocalDate, Prayer>> {
        val byPrayer = rules.associateBy { it.prayer }
        val jummahEnabled = byPrayer[Prayer.JUMMAH]?.enabled == true
        val first = maxOf(trackingSince.toLocalDate(), now.toLocalDate().minusDays(lookbackDays))
        val result = ArrayList<Pair<LocalDate, Prayer>>()

        fun jamaat(prayer: Prayer, date: LocalDate) = byPrayer[prayer]?.let { EventPlanner.jamaatAt(it, date, astronomy) }

        var date = first
        while (!date.isAfter(now.toLocalDate())) {
            val slots = dailySlots(date, jummahEnabled).filter { byPrayer.containsKey(it) }
            slots.forEachIndexed { i, prayer ->
                val rule = byPrayer.getValue(prayer)
                val start = jamaat(prayer, date)!!
                if (!rule.enabled || start.isBefore(trackingSince) || (date to prayer) in logged) return@forEachIndexed
                val deadline = slots.getOrNull(i + 1)?.let { jamaat(it, date) }
                    ?: jamaat(Prayer.FAJR, date.plusDays(1))
                    ?: date.plusDays(1).atStartOfDay()
                if (!now.isBefore(deadline)) result += date to prayer
            }
            date = date.plusDays(1)
        }
        return result
    }
}

data class PrayerStats(val prayer: Prayer, val prayed: Int, val late: Int, val missed: Int) {
    val logged get() = prayed + late + missed
    /** Share prayed (on time or late) of the logged prayers, 0..1, or null with no logs. */
    val rate: Double? get() = if (logged == 0) null else (prayed + late).toDouble() / logged
}

data class Stats(
    val prayed: Int,
    val late: Int,
    val missed: Int,
    /** Fajr, Zuhr (including Jummah), Asr, Maghrib, Isha. */
    val perPrayer: List<PrayerStats>,
    /** Consecutive days, ending today or yesterday, with all five prayers prayed. */
    val currentStreak: Int,
    val bestStreak: Int,
    /** Prayers prayed (on time or late) per day, 0..5, for every day in the range. */
    val perDay: Map<LocalDate, Int>,
    val insights: List<String>,
) {
    val logged get() = prayed + late + missed
}

/** Pure statistics over the prayer log. Jummah counts as that day's Zuhr. */
object StatsCalculator {
    private val daily = listOf(Prayer.FAJR, Prayer.ZUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)

    fun compute(logs: List<LogEntry>, from: LocalDate, to: LocalDate): Stats {
        val inRange = logs.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
            .map { if (it.prayer == Prayer.JUMMAH) it.copy(prayer = Prayer.ZUHR) else it }
            .associateBy { it.date to it.prayer } // one entry per slot
            .values
        fun count(s: PrayerStatus, p: Prayer? = null) = inRange.count { it.status == s && (p == null || it.prayer == p) }

        val perPrayer = daily.map { PrayerStats(it, count(PrayerStatus.PRAYED, it), count(PrayerStatus.PRAYED_LATE, it), count(PrayerStatus.MISSED, it)) }
        val prayedByDay = inRange.filter { it.status != PrayerStatus.MISSED }.groupingBy { it.date }.eachCount()
        val perDay = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }
            .associateWith { prayedByDay[it] ?: 0 }

        fun complete(d: LocalDate) = (perDay[d] ?: 0) >= daily.size
        var best = 0
        var run = 0
        for (d in perDay.keys) { run = if (complete(d)) run + 1 else 0; best = maxOf(best, run) }
        // Today still in progress doesn't break the streak.
        var day = if (complete(to)) to else to.minusDays(1)
        var current = 0
        while (!day.isBefore(from) && complete(day)) { current++; day = day.minusDays(1) }

        val stats = Stats(
            count(PrayerStatus.PRAYED), count(PrayerStatus.PRAYED_LATE), count(PrayerStatus.MISSED),
            perPrayer, current, best, perDay, emptyList(),
        )
        return stats.copy(insights = insights(stats))
    }

    private fun insights(s: Stats): List<String> {
        val out = ArrayList<String>()
        val rated = s.perPrayer.filter { it.logged >= 3 && it.rate != null }
        if (rated.size >= 2) {
            val average = rated.sumOf { it.rate!! } / rated.size
            val weakest = rated.minBy { it.rate!! }
            if (weakest.rate!! <= average - 0.2) {
                out += if (weakest.prayer == Prayer.FAJR) {
                    "Fajr is the prayer you miss most. Try ringing 10 minutes before jamaat, or a louder tone."
                } else {
                    "${weakest.prayer.english} is the prayer you miss most. Try ringing a few minutes before jamaat."
                }
            }
        }
        if (s.currentStreak >= 3) out += "All five prayers for ${s.currentStreak} days in a row. Keep going!"
        if (s.logged > 0 && s.late > s.prayed && s.late >= 5) out += "Many prayers were late. Ringing 10 minutes before jamaat can help."
        return out
    }
}
