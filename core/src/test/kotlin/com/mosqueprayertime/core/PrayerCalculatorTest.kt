package com.mosqueprayertime.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks the Adhan wrapper against an independent implementation of the standard formulas
 * (low-precision sun position from the Astronomical Almanac; Karachi = 18°/18°, Hanafi Asr =
 * shadow factor 2). The two must agree to within 2 minutes in every season.
 */
class PrayerCalculatorTest {
    private data class Place(val name: String, val lat: Double, val lng: Double, val zone: String, val utcOffset: Double)

    private val places = listOf(
        Place("Lahore", 31.5204, 74.3587, "Asia/Karachi", 5.0),
        Place("Karachi", 24.8607, 67.0011, "Asia/Karachi", 5.0),
        Place("Delhi", 28.6139, 77.2090, "Asia/Kolkata", 5.5),
    )
    private val dates = listOf(
        LocalDate.of(2026, 12, 21), LocalDate.of(2027, 3, 20), LocalDate.of(2027, 6, 21), LocalDate.of(2027, 9, 23),
    )

    @Test fun agreesWithIndependentCalculationInEverySeason() {
        for (p in places) {
            val calc = PrayerCalculator(p.lat, p.lng, ZoneId.of(p.zone), CalcMethod.KARACHI, AsrMadhab.HANAFI)
            for (date in dates) {
                val ref = reference(p, date)
                val got = calc.on(date)
                val pairs = listOf(
                    "fajr" to got.fajr, "sunrise" to got.sunrise, "dhuhr" to got.dhuhr,
                    "asr" to got.asr, "sunset" to got.sunset, "isha" to got.isha,
                )
                for ((name, time) in pairs) {
                    val diff = abs(time.toSecondOfDay() / 60.0 - ref.getValue(name))
                    assertTrue(diff <= 2.0, "${p.name} $date $name: adhan $time, reference ${fmt(ref.getValue(name))}")
                }
            }
        }
    }

    @Test fun seasonsMoveSunsetByOverAnHourInLahore() {
        val calc = PrayerCalculator(31.5204, 74.3587, ZoneId.of("Asia/Karachi"))
        val winter = calc.on(LocalDate.of(2026, 12, 21)).sunset
        val summer = calc.on(LocalDate.of(2027, 6, 21)).sunset
        // Lahore sunset is a little after 5 PM in December and a little after 7 PM in June.
        assertTrue(winter.isAfter(LocalTime.of(16, 55)) && winter.isBefore(LocalTime.of(17, 20)), "winter $winter")
        assertTrue(summer.isAfter(LocalTime.of(19, 0)) && summer.isBefore(LocalTime.of(19, 25)), "summer $summer")
    }

    @Test fun hanafiAsrIsLaterThanShafi() {
        val date = LocalDate.of(2027, 1, 15)
        val hanafi = PrayerCalculator(31.5204, 74.3587, ZoneId.of("Asia/Karachi"), madhab = AsrMadhab.HANAFI).on(date)
        val shafi = PrayerCalculator(31.5204, 74.3587, ZoneId.of("Asia/Karachi"), madhab = AsrMadhab.SHAFI).on(date)
        assertTrue(hanafi.asr.isAfter(shafi.asr.plusMinutes(30)), "hanafi ${hanafi.asr}, shafi ${shafi.asr}")
        assertEquals(hanafi.sunset, shafi.sunset)
    }

    // ---------------------------------------------------------------- independent reference

    /** Minutes after local midnight for each time, from the textbook formulas. */
    private fun reference(p: Place, date: LocalDate): Map<String, Double> {
        val jd = date.toEpochDay() + 2440587.5 + 0.5 - p.lng / 360.0 // Julian day at local solar noon
        val d = jd - 2451545.0
        val g = Math.toRadians(norm(357.529 + 0.98560028 * d))
        val q = norm(280.459 + 0.98564736 * d)
        val l = Math.toRadians(norm(q + 1.915 * sin(g) + 0.020 * sin(2 * g)))
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val ra = Math.toDegrees(atan2(cos(e) * sin(l), cos(l))) / 15.0
        val decl = asin(sin(e) * sin(l))
        var eqt = q / 15.0 - norm(ra * 15.0) / 15.0
        if (eqt > 12) eqt -= 24
        if (eqt < -12) eqt += 24
        val lat = Math.toRadians(p.lat)
        val noon = 12 + p.utcOffset - p.lng / 15.0 - eqt

        fun hourAngle(altitudeDeg: Double) =
            Math.toDegrees(acos((sin(Math.toRadians(altitudeDeg)) - sin(lat) * sin(decl)) / (cos(lat) * cos(decl)))) / 15.0

        val asrAltitude = Math.toDegrees(atan(1.0 / (2.0 + tan(abs(lat - decl)))))
        return mapOf(
            "fajr" to noon - hourAngle(-18.0),
            "sunrise" to noon - hourAngle(-0.833),
            "dhuhr" to noon,
            "asr" to noon + hourAngle(asrAltitude),
            "sunset" to noon + hourAngle(-0.833),
            "isha" to noon + hourAngle(-18.0),
        ).mapValues { it.value * 60.0 }
    }

    private fun norm(deg: Double) = ((deg % 360) + 360) % 360
    private fun fmt(min: Double) = "%d:%02d".format((min / 60).toInt(), (min % 60).toInt())
}
