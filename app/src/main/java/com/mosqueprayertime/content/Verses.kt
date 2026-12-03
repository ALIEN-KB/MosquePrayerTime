package com.mosqueprayertime.content

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/** One verse (or a short run of verses) shown as the verse of the day. Text is verbatim from the source. */
data class Verse(
    val surah: Int,
    val first: Int,
    val last: Int,
    val surahArabic: String,
    val surahName: String,
    val arabic: List<String>,
    val english: List<String>,
    val urdu: List<String>,
) {
    val reference: String get() = "$surahName $surah:" + if (first == last) "$first" else "$first–$last"
}

/**
 * Loads assets/verses.json, built by tools/build_verses.py from published sources.
 * Everyone sees the same verse on the same day, offline.
 */
class Verses(private val all: List<Verse>, val attribution: String) {
    fun forDate(date: LocalDate): Verse = all[Math.floorMod(date.toEpochDay(), all.size.toLong()).toInt()]

    companion object {
        @Volatile private var cached: Verses? = null

        fun load(context: Context): Verses = cached ?: synchronized(this) {
            cached ?: parse(context.assets.open("verses.json").bufferedReader().use { it.readText() }).also { cached = it }
        }

        fun parse(json: String): Verses {
            val root = JSONObject(json)
            val arr = root.getJSONArray("verses")
            fun strings(o: JSONObject, key: String) = o.getJSONArray(key).let { a -> List(a.length()) { a.getString(it) } }
            val verses = List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Verse(
                    o.getInt("surah"), o.getInt("first"), o.getInt("last"),
                    o.getString("surahArabic"), o.getString("surahName"),
                    strings(o, "arabic"), strings(o, "english"), strings(o, "urdu"),
                )
            }
            val attribution = "Arabic: ${root.getString("arabic")}. English: ${root.getString("english")}. " +
                "Urdu: ${root.getString("urdu")}. Data: ${root.getString("source")}."
            return Verses(verses, attribution)
        }

        /** Verse-end marker with Arabic-Indic digits, e.g. ﴿١٥٢﴾. */
        fun ayahMarker(n: Int): String = "﴿" + n.toString().map { '٠' + (it - '0') }.joinToString("") + "﴾"
    }
}
