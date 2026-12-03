package com.mosqueprayertime.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mosqueprayertime.core.AsrMadhab
import com.mosqueprayertime.core.CalcMethod
import com.mosqueprayertime.core.LogEntry
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.PrayerCalculator
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.core.Snooze
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AlarmSettings(
    val snoozeMinutes: Int = 10,
    val gradualVolume: Boolean = true,
    val vibrate: Boolean = true,
    /** Serialized ToneRef used by prayers without their own tone; null = phone's alarm sound. */
    val defaultTone: String? = null,
)

/** Which translation the verse of the day shows under the Arabic. */
enum class VerseLanguage(val label: String) { BOTH("Urdu and English"), URDU("Urdu"), ENGLISH("English"), ARABIC_ONLY("Arabic only") }

/** How prayer start times are calculated. Defaults match mosques in Pakistan and India. */
data class CalcSettings(
    val method: CalcMethod = CalcMethod.KARACHI,
    val madhab: AsrMadhab = AsrMadhab.HANAFI,
)

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore
    private object K {
        val snooze = intPreferencesKey("snooze_minutes")
        val gradual = booleanPreferencesKey("gradual_volume")
        val vibrate = booleanPreferencesKey("vibrate")
        val legacyMigrated = booleanPreferencesKey("legacy_migrated")
        val calcMethod = stringPreferencesKey("calc_method")
        val asrMadhab = stringPreferencesKey("asr_madhab")
        val driftNotified = stringPreferencesKey("drift_notified")
        val defaultTone = stringPreferencesKey("default_tone")
        val checkIn = intPreferencesKey("check_in_minutes")
        val verseLanguage = stringPreferencesKey("verse_language")
        val trackingSince = longPreferencesKey("tracking_since")
    }

    val flow: Flow<AlarmSettings> = store.data.map { p ->
        AlarmSettings(p[K.snooze] ?: 10, p[K.gradual] ?: true, p[K.vibrate] ?: true, p[K.defaultTone])
    }

    suspend fun current(): AlarmSettings = flow.first()

    suspend fun save(s: AlarmSettings) {
        store.edit {
            it[K.snooze] = s.snoozeMinutes; it[K.gradual] = s.gradualVolume; it[K.vibrate] = s.vibrate
            if (s.defaultTone == null) it.remove(K.defaultTone) else it[K.defaultTone] = s.defaultTone
        }
    }

    /** Minutes after jamaat to ask "did you pray?"; 0 = off. */
    val checkInFlow: Flow<Int> = store.data.map { it[K.checkIn] ?: 30 }
    suspend fun setCheckIn(minutes: Int) { store.edit { it[K.checkIn] = minutes } }

    val verseLanguageFlow: Flow<VerseLanguage> = store.data.map { p ->
        p[K.verseLanguage]?.let { v -> VerseLanguage.entries.firstOrNull { it.name == v } } ?: VerseLanguage.BOTH
    }
    suspend fun setVerseLanguage(v: VerseLanguage) { store.edit { it[K.verseLanguage] = v.name } }

    /** Moves the tracking start (used by tests, and if a future "reset record" option needs it). */
    suspend fun setTrackingSince(millis: Long) { store.edit { it[K.trackingSince] = millis } }

    /** When prayer tracking started (first launch of a version with tracking); nothing before is auto-missed. */
    suspend fun trackingSince(): Long {
        store.data.first()[K.trackingSince]?.let { return it }
        val now = System.currentTimeMillis()
        store.edit { if (it[K.trackingSince] == null) it[K.trackingSince] = now }
        return store.data.first()[K.trackingSince] ?: now
    }

    val calcFlow: Flow<CalcSettings> = store.data.map { p ->
        CalcSettings(
            method = p[K.calcMethod]?.let { v -> CalcMethod.entries.firstOrNull { it.name == v } } ?: CalcMethod.KARACHI,
            madhab = p[K.asrMadhab]?.let { v -> AsrMadhab.entries.firstOrNull { it.name == v } } ?: AsrMadhab.HANAFI,
        )
    }

    suspend fun saveCalc(c: CalcSettings) {
        store.edit { it[K.calcMethod] = c.method.name; it[K.asrMadhab] = c.madhab.name }
    }

    /** Which drift warning was last notified, so the same warning isn't repeated after every alarm. */
    suspend fun driftNotified(): String = store.data.first()[K.driftNotified] ?: ""
    suspend fun setDriftNotified(signature: String) { store.edit { it[K.driftNotified] = signature } }

    suspend fun isLegacyMigrated(): Boolean = store.data.first()[K.legacyMigrated] ?: false
    suspend fun setLegacyMigrated() { store.edit { it[K.legacyMigrated] = true } }
}

fun calculatorFor(mosque: MosqueEntity?, calc: CalcSettings): PrayerCalculator? {
    val lat = mosque?.latitude ?: return null
    val lng = mosque.longitude ?: return null
    val zone = runCatching { ZoneId.of(mosque.timeZone) }.getOrDefault(ZoneId.systemDefault())
    return PrayerCalculator(lat, lng, zone, calc.method, calc.madhab)
}

fun LocalDateTime.toMillis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun Long.toLocalDateTime(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault())

/** Mosques, prayer rules, snoozes and the prayer log. */
class PrayerRepository(private val db: AppDatabase) {

    /** Rules of the active mosque, or null when nothing has been scanned/entered yet. */
    val activeRulesFlow: Flow<List<PrayerRule>?> = db.rules().activeFlow().map { rows ->
        rows.takeIf { it.isNotEmpty() }?.map { it.toRule() }?.sortedBy { it.prayer.ordinal }
    }

    val activeMosqueFlow: Flow<MosqueEntity?> = db.mosques().activeFlow()

    /** Calculator for the active mosque, or null until a location is set. */
    fun calculatorFlow(settings: SettingsRepository): Flow<PrayerCalculator?> =
        combine(activeMosqueFlow, settings.calcFlow) { mosque, calc -> calculatorFor(mosque, calc) }

    suspend fun calculator(settings: SettingsRepository): PrayerCalculator? =
        calculatorFor(db.mosques().active(), settings.calcFlow.first())

    /** Sets where the active mosque is (creating it if nothing was scanned yet). */
    suspend fun setLocation(latitude: Double, longitude: Double, zone: ZoneId, placeName: String) {
        val existing = db.mosques().active()
        if (existing == null) {
            db.mosques().insert(
                MosqueEntity(
                    name = "My mosque", latitude = latitude, longitude = longitude, timeZone = zone.id,
                    isActive = true, lastScannedAt = 0, placeName = placeName,
                ),
            )
        } else {
            db.mosques().upsert(existing.copy(latitude = latitude, longitude = longitude, timeZone = zone.id, placeName = placeName))
        }
    }

    suspend fun activeRules(): List<PrayerRule> {
        val mosque = db.mosques().active() ?: return emptyList()
        return db.rules().forMosque(mosque.id).map { it.toRule() }.sortedBy { it.prayer.ordinal }
    }

    /** Saves the confirmed times for the active mosque (creating it on first use). */
    suspend fun saveRules(rules: List<PrayerRule>) {
        val now = System.currentTimeMillis()
        val existing = db.mosques().active()
        val mosqueId = if (existing == null) {
            db.mosques().insert(MosqueEntity(name = "My mosque", timeZone = ZoneId.systemDefault().id, isActive = true, lastScannedAt = now))
        } else {
            db.mosques().upsert(existing.copy(lastScannedAt = now)); existing.id
        }
        db.rules().upsert(rules.map {
            PrayerRuleEntity(
                mosqueId = mosqueId, prayer = it.prayer, mode = it.mode.name, hour = it.time.hour, minute = it.time.minute,
                offsetMinutes = it.offsetMinutes, enabled = it.enabled, minutesBefore = it.minutesBefore, tone = it.tone,
            )
        })
    }

    suspend fun snoozes(): List<Snooze> = db.snoozes().all().map {
        Snooze(it.prayer, it.untilMillis.toLocalDateTime(), it.jamaatMillis.toLocalDateTime())
    }

    suspend fun snooze(prayer: Prayer, until: LocalDateTime, jamaat: LocalDateTime) =
        db.snoozes().put(SnoozeEntity(prayer, until.toMillis(), jamaat.toMillis()))

    suspend fun clearSnooze(prayer: Prayer) = db.snoozes().clear(prayer)

    suspend fun clearExpiredSnoozes() = db.snoozes().clearExpired(System.currentTimeMillis())

    suspend fun logPrayer(date: LocalDate, prayer: Prayer, status: PrayerStatus, source: LogSource) =
        db.prayerLogs().put(PrayerLogEntity(date.toString(), prayer, status, source, System.currentTimeMillis()))

    fun logsFor(date: LocalDate): Flow<List<PrayerLogEntity>> = db.prayerLogs().forDate(date.toString())

    fun logsBetween(from: LocalDate, to: LocalDate): Flow<List<LogEntry>> =
        db.prayerLogs().between(from.toString(), to.toString()).map { rows ->
            rows.map { LogEntry(LocalDate.parse(it.date), it.prayer, it.status) }
        }

    suspend fun loggedBetween(from: LocalDate, to: LocalDate): Set<Pair<LocalDate, Prayer>> =
        db.prayerLogs().betweenNow(from.toString(), to.toString()).map { LocalDate.parse(it.date) to it.prayer }.toSet()

    suspend fun logOf(date: LocalDate, prayer: Prayer): PrayerLogEntity? = db.prayerLogs().get(date.toString(), prayer)

    suspend fun clearLog(date: LocalDate, prayer: Prayer) = db.prayerLogs().delete(date.toString(), prayer)

    /** Date of the first logged prayer, for "all time" stats. */
    val firstLogDateFlow: Flow<LocalDate?> = db.prayerLogs().firstDateFlow().map { it?.let(LocalDate::parse) }

    val qazaFlow: Flow<Map<Prayer, Int>> = db.qaza().all().map { rows -> rows.associate { it.prayer to it.count } }

    suspend fun adjustQaza(prayer: Prayer, delta: Int) {
        val current = db.qaza().get(prayer)?.count ?: 0
        db.qaza().put(QazaEntity(prayer, (current + delta).coerceAtLeast(0)))
    }

    suspend fun setTone(prayer: Prayer, tone: String?) = db.rules().setTone(prayer, tone)

    private fun PrayerRuleEntity.toRule() = PrayerRule(
        prayer, ClockTime(hour, minute), enabled, minutesBefore,
        mode = RuleMode.entries.firstOrNull { it.name == mode } ?: RuleMode.FIXED,
        offsetMinutes = offsetMinutes ?: 0,
        tone = tone,
    )

    /**
     * One-time import of the MVP's SharedPreferences ("prayer_alarms") into Room, and
     * cancellation of the alarms the MVP registered with its old receiver.
     */
    suspend fun migrateLegacy(context: Context, settings: SettingsRepository) {
        if (settings.isLegacyMigrated()) return
        val prefs = context.getSharedPreferences("prayer_alarms", Context.MODE_PRIVATE)
        if (prefs.contains("saved") && db.mosques().active() == null) {
            val before = prefs.getInt("before", 0)
            saveRules(Prayer.entries.map { p ->
                PrayerRule(
                    prayer = p,
                    time = ClockTime(prefs.getInt("h_${p.name}", 12), prefs.getInt("m_${p.name}", 0)),
                    enabled = prefs.getBoolean("en_${p.name}", true),
                    minutesBefore = before,
                )
            })
        }
        prefs.edit().clear().apply()
        // Intents compare by component, so this matches the MVP's PendingIntents regardless of extras.
        val am = context.getSystemService(AlarmManager::class.java)
        val old = ComponentName(context.packageName, "com.mosqueprayertime.alarm.AlarmReceiver")
        Prayer.entries.forEach { p ->
            PendingIntent.getBroadcast(
                context, p.ordinal, Intent().setComponent(old),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let { am.cancel(it); it.cancel() }
        }
        settings.setLegacyMigrated()
    }
}
