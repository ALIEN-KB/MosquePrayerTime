package com.mosqueprayertime.core

import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.Madhab
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.data.DateComponents
import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

/** Calculation conventions. Karachi is what mosques in Pakistan, India and Bangladesh use. */
enum class CalcMethod(val label: String) {
    KARACHI("Karachi (Pakistan, India, Bangladesh)"),
    MUSLIM_WORLD_LEAGUE("Muslim World League"),
    MOON_SIGHTING_COMMITTEE("Moonsighting Committee (UK)"),
    NORTH_AMERICA("ISNA (North America)"),
    EGYPTIAN("Egyptian"),
    UMM_AL_QURA("Umm al-Qura (Saudi Arabia)"),
    DUBAI("Dubai (UAE)"),
    QATAR("Qatar"),
    KUWAIT("Kuwait"),
}

/** Asr starts when a shadow is twice (Hanafi) or once (Shafi, Maliki, Hanbali) an object's length. */
enum class AsrMadhab(val label: String) {
    HANAFI("Hanafi (later Asr)"),
    SHAFI("Shafi, Maliki, Hanbali (earlier Asr)"),
}

/** Astronomical start times for one day, in the mosque's time zone, rounded to the minute. */
data class DayTimes(
    val date: LocalDate,
    val fajr: LocalTime,
    val sunrise: LocalTime,
    val dhuhr: LocalTime,
    val asr: LocalTime,
    val sunset: LocalTime,
    val isha: LocalTime,
) {
    /** The calculated time a prayer's jamaat is measured from when it follows the calculation. */
    fun start(prayer: Prayer): LocalTime = when (prayer) {
        Prayer.FAJR -> fajr
        Prayer.ZUHR, Prayer.JUMMAH -> dhuhr
        Prayer.ASR -> asr
        Prayer.MAGHRIB -> sunset
        Prayer.ISHA -> isha
    }
}

/** Source of calculated times. An interface so planner tests can use fixed values. */
fun interface Astronomy {
    fun on(date: LocalDate): DayTimes
}

/** Wraps the Adhan library. Results are cached per date; the class is thread-safe. */
class PrayerCalculator(
    val latitude: Double,
    val longitude: Double,
    val zone: ZoneId,
    val method: CalcMethod = CalcMethod.KARACHI,
    val madhab: AsrMadhab = AsrMadhab.HANAFI,
) : Astronomy {
    private val coordinates = Coordinates(latitude, longitude)
    private val params = adhanMethod(method).parameters.also {
        it.madhab = if (madhab == AsrMadhab.HANAFI) Madhab.HANAFI else Madhab.SHAFI
    }
    private val cache = ConcurrentHashMap<LocalDate, DayTimes>()

    override fun on(date: LocalDate): DayTimes = cache.getOrPut(date) {
        val t = PrayerTimes(coordinates, DateComponents(date.year, date.monthValue, date.dayOfMonth), params)
        fun local(d: java.util.Date) = d.toInstant().atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES)
        DayTimes(date, local(t.fajr), local(t.sunrise), local(t.dhuhr), local(t.asr), local(t.maghrib), local(t.isha))
    }

    private fun adhanMethod(m: CalcMethod): CalculationMethod = when (m) {
        CalcMethod.KARACHI -> CalculationMethod.KARACHI
        CalcMethod.MUSLIM_WORLD_LEAGUE -> CalculationMethod.MUSLIM_WORLD_LEAGUE
        CalcMethod.MOON_SIGHTING_COMMITTEE -> CalculationMethod.MOON_SIGHTING_COMMITTEE
        CalcMethod.NORTH_AMERICA -> CalculationMethod.NORTH_AMERICA
        CalcMethod.EGYPTIAN -> CalculationMethod.EGYPTIAN
        CalcMethod.UMM_AL_QURA -> CalculationMethod.UMM_AL_QURA
        CalcMethod.DUBAI -> CalculationMethod.DUBAI
        CalcMethod.QATAR -> CalculationMethod.QATAR
        CalcMethod.KUWAIT -> CalculationMethod.KUWAIT
    }
}
