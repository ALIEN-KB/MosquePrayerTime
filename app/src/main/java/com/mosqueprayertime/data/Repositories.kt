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
import androidx.datastore.preferences.preferencesDataStore
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.Snooze
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.flow.Flow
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
)

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore
    private object K {
        val snooze = intPreferencesKey("snooze_minutes")
        val gradual = booleanPreferencesKey("gradual_volume")
        val vibrate = booleanPreferencesKey("vibrate")
        val legacyMigrated = booleanPreferencesKey("legacy_migrated")
    }

    val flow: Flow<AlarmSettings> = store.data.map { p ->
        AlarmSettings(p[K.snooze] ?: 10, p[K.gradual] ?: true, p[K.vibrate] ?: true)
    }

    suspend fun current(): AlarmSettings = flow.first()

    suspend fun save(s: AlarmSettings) {
        store.edit { it[K.snooze] = s.snoozeMinutes; it[K.gradual] = s.gradualVolume; it[K.vibrate] = s.vibrate }
    }

    suspend fun isLegacyMigrated(): Boolean = store.data.first()[K.legacyMigrated] ?: false
    suspend fun setLegacyMigrated() { store.edit { it[K.legacyMigrated] = true } }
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
                mosqueId = mosqueId, prayer = it.prayer, hour = it.time.hour, minute = it.time.minute,
                enabled = it.enabled, minutesBefore = it.minutesBefore,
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

    private fun PrayerRuleEntity.toRule() = PrayerRule(prayer, ClockTime(hour, minute), enabled, minutesBefore)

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
