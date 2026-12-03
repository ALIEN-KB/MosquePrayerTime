package com.mosqueprayertime.core

import java.time.ZoneId
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class City(val name: String, val country: String, val latitude: Double, val longitude: Double, val zone: ZoneId) {
    /** The convention local mosques normally follow; the user can change it. */
    val suggestedMethod: CalcMethod
        get() = when (country) {
            "PK", "IN", "BD", "AF" -> CalcMethod.KARACHI
            "GB" -> CalcMethod.MOON_SIGHTING_COMMITTEE
            "SA" -> CalcMethod.UMM_AL_QURA
            "AE" -> CalcMethod.DUBAI
            "QA" -> CalcMethod.QATAR
            "KW" -> CalcMethod.KUWAIT
            else -> CalcMethod.MUSLIM_WORLD_LEAGUE
        }
}

/** Bundled city list (works offline, no Play services), used for the city picker and to name a GPS fix. */
object Cities {
    val all: List<City> by lazy {
        val stream = Cities::class.java.getResourceAsStream("/cities.csv") ?: error("cities.csv missing")
        stream.bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
                val f = line.split(',')
                City(f[0], f[1], f[2].toDouble(), f[3].toDouble(), ZoneId.of(f[4]))
            }.toList()
        }
    }

    fun search(query: String): List<City> {
        val q = query.trim()
        if (q.isEmpty()) return all
        return all.filter { it.name.contains(q, ignoreCase = true) }
            .sortedBy { if (it.name.startsWith(q, ignoreCase = true)) 0 else 1 }
    }

    /** Nearest bundled city within [maxKm], to label a GPS location ("near Lahore"). */
    fun nearest(latitude: Double, longitude: Double, maxKm: Double = 60.0): City? =
        all.map { it to distanceKm(latitude, longitude, it.latitude, it.longitude) }
            .filter { it.second <= maxKm }
            .minByOrNull { it.second }?.first

    fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).let { it * it }
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}
