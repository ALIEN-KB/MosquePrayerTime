package com.mosqueprayertime.scanner

/** The six rows found on typical Pakistani/Indian mosque clocks, top to bottom. */
enum class Prayer(val english: String, val arabic: String) {
    FAJR("Fajr", "الفجر"),
    ZUHR("Zuhr", "الظہر"),
    ASR("Asr", "العصر"),
    MAGHRIB("Maghrib", "المغرب"),
    ISHA("Isha", "العشاء"),
    JUMMAH("Jummah", "الجمعہ");

    /** Plausible 12-hour-clock hours shown on the display for this prayer. */
    val plausibleHours: Set<Int>
        get() = when (this) {
            FAJR -> setOf(3, 4, 5, 6, 7)
            ZUHR -> setOf(11, 12, 1, 2)
            ASR -> setOf(2, 3, 4, 5, 6)
            MAGHRIB -> setOf(4, 5, 6, 7, 8, 9)
            ISHA -> setOf(6, 7, 8, 9, 10, 11)
            JUMMAH -> setOf(12, 1, 2, 3)
        }

    /**
     * Mosque clocks show 12-hour time without AM/PM. Each prayer has a known half of the day,
     * so this converts a displayed time to minutes after midnight.
     */
    fun toMinuteOfDay(time: ClockTime): Int {
        val h = time.hour
        val hour24 = when (this) {
            FAJR -> h % 12                        // always AM
            ZUHR -> if (h == 11) 11 else if (h == 12) 12 else h + 12
            else -> if (h == 12) 12 else h + 12   // afternoon / evening
        }
        return hour24 * 60 + time.minute
    }
}

/** A time as printed on the clock face: 12-hour, no AM/PM. */
data class ClockTime(val hour: Int, val minute: Int) {
    init {
        require(hour in 1..12) { "hour $hour" }
        require(minute in 0..59) { "minute $minute" }
    }

    override fun toString(): String = "%d:%02d".format(hour, minute)
}

object PrayerRules {
    /**
     * Number of rule violations for a full set of six times: implausible hours
     * plus out-of-order daily prayers. 0 means the schedule looks sane.
     */
    fun violations(times: List<ClockTime>): Int {
        require(times.size == Prayer.entries.size)
        var v = 0
        Prayer.entries.forEachIndexed { i, p -> if (times[i].hour !in p.plausibleHours) v++ }
        val daily = Prayer.entries.take(5).mapIndexed { i, p -> p.toMinuteOfDay(times[i]) }
        for (i in 1 until daily.size) if (daily[i] <= daily[i - 1]) v++
        return v
    }
}
