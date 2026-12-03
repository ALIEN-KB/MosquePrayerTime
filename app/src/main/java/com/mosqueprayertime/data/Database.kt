package com.mosqueprayertime.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.flow.Flow

// ------------------------------------------------------------------ entities

@Entity(tableName = "mosque")
data class MosqueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val timeZone: String,
    val isActive: Boolean,
    val lastScannedAt: Long,
    /** Shown to the user: a city name or "Near Lahore". Added in schema version 2. */
    val placeName: String? = null,
)

/** How one prayer's jamaat time is derived at a mosque (see core RuleMode). */
@Entity(tableName = "prayer_rule", primaryKeys = ["mosqueId", "prayer"])
data class PrayerRuleEntity(
    val mosqueId: Long,
    val prayer: Prayer,
    /** RuleMode name: "FIXED" (time from the clock) or "FOLLOW_CALCULATED" (start + offsetMinutes). */
    val mode: String = "FIXED",
    val hour: Int,
    val minute: Int,
    val offsetMinutes: Int? = null,
    val enabled: Boolean,
    val minutesBefore: Int,
    /** Serialized tone reference; null = default alarm sound. Used from phase 3. */
    val tone: String? = null,
)

@Entity(tableName = "prayer_log", primaryKeys = ["date", "prayer"])
data class PrayerLogEntity(
    /** ISO date, e.g. "2026-12-03". */
    val date: String,
    val prayer: Prayer,
    val status: PrayerStatus,
    val source: LogSource,
    val updatedAt: Long,
)

/** Make-up (qaza) prayers the user still owes, adjusted by hand. Added in schema version 3. */
@Entity(tableName = "qaza")
data class QazaEntity(
    @PrimaryKey val prayer: Prayer,
    val count: Int,
)

@Entity(tableName = "snooze")
data class SnoozeEntity(
    @PrimaryKey val prayer: Prayer,
    val untilMillis: Long,
    val jamaatMillis: Long,
)

/**
 * Every alarm the app registers gets a row when scheduled; [firedAtMillis] is filled when it
 * rings. Pending future rows double as the registry of alarms to cancel on the next re-plan.
 */
@Entity(tableName = "alarm_fire_log")
data class AlarmFireLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventKey: String,
    val scheduledAtMillis: Long,
    val firedAtMillis: Long? = null,
)

// ------------------------------------------------------------------ DAOs

@Dao
interface MosqueDao {
    @Query("SELECT * FROM mosque WHERE isActive = 1 LIMIT 1")
    suspend fun active(): MosqueEntity?

    @Query("SELECT * FROM mosque WHERE isActive = 1 LIMIT 1")
    fun activeFlow(): Flow<MosqueEntity?>

    @Insert
    suspend fun insert(mosque: MosqueEntity): Long

    @Upsert
    suspend fun upsert(mosque: MosqueEntity)
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM prayer_rule WHERE mosqueId = :mosqueId")
    suspend fun forMosque(mosqueId: Long): List<PrayerRuleEntity>

    @Query("SELECT r.* FROM prayer_rule r JOIN mosque m ON r.mosqueId = m.id WHERE m.isActive = 1")
    fun activeFlow(): Flow<List<PrayerRuleEntity>>

    @Upsert
    suspend fun upsert(rules: List<PrayerRuleEntity>)

    @Query("UPDATE prayer_rule SET tone = :tone WHERE prayer = :prayer AND mosqueId IN (SELECT id FROM mosque WHERE isActive = 1)")
    suspend fun setTone(prayer: Prayer, tone: String?)
}

@Dao
interface SnoozeDao {
    @Query("SELECT * FROM snooze")
    suspend fun all(): List<SnoozeEntity>

    @Upsert
    suspend fun put(snooze: SnoozeEntity)

    @Query("DELETE FROM snooze WHERE prayer = :prayer")
    suspend fun clear(prayer: Prayer)

    @Query("DELETE FROM snooze WHERE untilMillis < :nowMillis")
    suspend fun clearExpired(nowMillis: Long)
}

@Dao
interface PrayerLogDao {
    @Upsert
    suspend fun put(log: PrayerLogEntity)

    @Query("SELECT * FROM prayer_log WHERE date = :date")
    fun forDate(date: String): Flow<List<PrayerLogEntity>>

    /** ISO dates compare correctly as strings. */
    @Query("SELECT * FROM prayer_log WHERE date >= :from AND date <= :to")
    fun between(from: String, to: String): Flow<List<PrayerLogEntity>>

    @Query("SELECT * FROM prayer_log WHERE date >= :from AND date <= :to")
    suspend fun betweenNow(from: String, to: String): List<PrayerLogEntity>

    @Query("SELECT * FROM prayer_log WHERE date = :date AND prayer = :prayer")
    suspend fun get(date: String, prayer: Prayer): PrayerLogEntity?

    @Query("DELETE FROM prayer_log WHERE date = :date AND prayer = :prayer")
    suspend fun delete(date: String, prayer: Prayer)

    @Query("SELECT MIN(date) FROM prayer_log")
    fun firstDateFlow(): Flow<String?>
}

@Dao
interface QazaDao {
    @Query("SELECT * FROM qaza")
    fun all(): Flow<List<QazaEntity>>

    @Query("SELECT * FROM qaza WHERE prayer = :prayer")
    suspend fun get(prayer: Prayer): QazaEntity?

    @Upsert
    suspend fun put(q: QazaEntity)
}

@Dao
interface FireLogDao {
    @Query("SELECT * FROM alarm_fire_log WHERE firedAtMillis IS NULL AND scheduledAtMillis > :nowMillis AND eventKey NOT LIKE 'test:%'")
    suspend fun pendingFuture(nowMillis: Long): List<AlarmFireLogEntity>

    @Query("DELETE FROM alarm_fire_log WHERE firedAtMillis IS NULL AND scheduledAtMillis > :nowMillis AND eventKey NOT LIKE 'test:%'")
    suspend fun deletePendingFuture(nowMillis: Long)

    @Insert
    suspend fun insertAll(rows: List<AlarmFireLogEntity>)

    @Query("UPDATE alarm_fire_log SET firedAtMillis = :firedAt WHERE eventKey = :key AND firedAtMillis IS NULL")
    suspend fun markFired(key: String, firedAt: Long): Int

    @Query("SELECT * FROM alarm_fire_log WHERE scheduledAtMillis >= :sinceMillis ORDER BY scheduledAtMillis")
    suspend fun since(sinceMillis: Long): List<AlarmFireLogEntity>

    @Query("DELETE FROM alarm_fire_log WHERE scheduledAtMillis < :beforeMillis")
    suspend fun prune(beforeMillis: Long)
}

// ------------------------------------------------------------------ database

@Database(
    entities = [
        MosqueEntity::class, PrayerRuleEntity::class, PrayerLogEntity::class, SnoozeEntity::class,
        AlarmFireLogEntity::class, QazaEntity::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mosques(): MosqueDao
    abstract fun rules(): RuleDao
    abstract fun snoozes(): SnoozeDao
    abstract fun prayerLogs(): PrayerLogDao
    abstract fun fireLog(): FireLogDao
    abstract fun qaza(): QazaDao
}
