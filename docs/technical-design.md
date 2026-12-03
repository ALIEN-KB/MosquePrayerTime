# Jamaat Alarm: Technical Design

> **Status:** Phase 1 (foundation) is implemented: Room + DataStore + MVP migration,
> `EventPlanner` + `AlarmCoordinator`, `RingService` + full-screen alarm with
> I'm going / snooze / dismiss, and the reliability checker with brand guides, fire log and test alarm.
> The tone picker is Phase 3; Phase 1 rings the phone's default alarm sound.
>
> Phase 2 (correct times) is implemented: `PrayerCalculator` (Adhan 1.2.1), bundled city list +
> framework `LocationManager` fix, FIXED / FOLLOW_CALCULATED rules (Maghrib follows sunset by
> default once a location is set), `RuleValidator` drift guard with home banner and one-time
> notification, Review-screen follow toggles and validity warnings, and Room schema v2
> (`mosque.placeName`, auto-migration tested). The calculation uses the mosque's time zone and
> assumes the phone is in the same zone.
>
> Phase 3 (tracking and content) is implemented: check-in reminders (exact, not alarm-clock),
> `MissedFinalizer` inside every re-plan (only from when tracking started, only enabled prayers),
> `StatsCalculator` + Stats tab (ring, per-prayer bars, 5-week heatmap, streaks, insights,
> correcting the last 3 days, qaza counter; schema v3), tones (`ToneRef`: 4 original synthesized
> built-in tones from `tools/make_tones.py`, phone sounds, user files copied into app storage,
> preview, fallback to the phone's alarm), verse of the day, and the Home redesign with
> Home / Stats / Settings tabs. Differences from §4.5: instead of a full `quran.db`, only the
> curated verses are bundled (`assets/verses.json`, ~100 KB, built verbatim by
> `tools/build_verses.py` from `tools/curated_verses.txt`), and fonts are the phone's own
> Arabic/Urdu fonts for now.

This document explains **how** each feature in [feature-implementation.md](feature-implementation.md)
will be built: the architecture, data model, Android APIs, algorithms, and build order.
It builds on the existing MVP code (`core` + `app`).

---

## 1. Architecture

### 1.1 Modules

| Module | Type | Contents |
|---|---|---|
| `core` → renamed **`core`** | Pure Kotlin/JVM (no Android) | LED clock scanner (exists), prayer-time calculation, time rules, **event planner** (decides every alarm/notification), stats math, verse-of-the-day selection, backup format. All unit-tested on the JVM. |
| `app` | Android application | Room database, DataStore settings, repositories, AlarmManager scheduling, ringing service, receivers, Compose UI + ViewModels, Glance widgets. |
| `wear` (P2) | Wear OS app | Watch alarm UI, synced from the phone. |

The rule: **anything that decides *what* should happen lives in `core`; `app` only carries it out.**
Alarm timing bugs are the worst bugs this app can have, and keeping that logic pure makes it fully testable.

### 1.2 Layers inside `app`

```mermaid
flowchart TD
    UI["Compose screens<br/>(Home, Scan, Review, Stats, Settings, Alarm)"] --> VM["ViewModels<br/>(StateFlow)"]
    VM --> REPO["Repositories<br/>MosqueRepo · LogRepo · SettingsRepo · VerseRepo"]
    REPO --> ROOM[(Room DB)]
    REPO --> DS[(DataStore settings)]
    VM --> COORD["AlarmCoordinator.rescheduleAll()"]
    COORD --> PLAN["core: EventPlanner (pure)"]
    COORD --> AM["AlarmManager"]
    AM --> RCV["EventReceiver"]
    RCV --> RING["RingService (foreground)"]
    RING --> ALARMUI["AlarmActivity (full screen)"]
    RCV --> REPO
    RCV --> WIDGET["Glance widgets"]
```

- **UI:** Jetpack Compose + Material 3, one `ViewModel` per screen exposing `StateFlow<UiState>`.
- **Dependency injection:** a small hand-written `AppContainer` held by the `Application` class.
  The app is small enough that Hilt adds more complexity than it saves; it can be added later.
- **Threading:** Kotlin coroutines; Room and DataStore are `suspend`/`Flow` based.
  Receivers that touch the database use `goAsync()` with a coroutine.

### 1.3 Libraries

| Need | Library | Why |
|---|---|---|
| Prayer-time calculation | `com.batoulapps.adhan:adhan` (Java, Maven Central) | Well-known, offline, supports the Karachi method and the Hanafi Asr. Pure JVM, so it goes in `core`. |
| Database | Room | Typed SQL, Flows, migrations, and it can ship a pre-filled Quran DB (`createFromAsset`). |
| Settings | DataStore (Preferences) | Async, Flow-based replacement for SharedPreferences. |
| Widgets | Jetpack Glance (`glance-appwidget`) | Write widgets in Compose style. |
| JSON (backup, QR) | kotlinx.serialization | Versioned, multiplatform. |
| QR codes | ZXing `core` | Generate and decode without Google Play services. |
| Hijri date | `java.time.chrono.HijrahDate` (built into Android 8+) | No extra library; a ±1/±2-day user adjustment handles local moon sighting. |
| Per-app language | AndroidX AppCompat `setApplicationLocales` | Urdu/English switch without restarting the phone. |

**No Google Play services dependency** in the core app. Many phones in the target market are
budget or Huawei devices, and location, QR and backup all work without it.

---

## 2. Data model

### 2.1 Room tables

```kotlin
@Entity data class Mosque(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double?, val longitude: Double?,   // for calculation and auto-switch
    val timeZone: String,                            // e.g. "Asia/Karachi"
    val isActive: Boolean,
    val lastScannedAt: Long,
)

// How one prayer's jamaat time is derived, per mosque.
@Entity(primaryKeys = ["mosqueId", "prayer"]) data class PrayerRule(
    val mosqueId: Long,
    val prayer: Prayer,                 // FAJR..JUMMAH (enum from core)
    val mode: RuleMode,                 // FIXED or FOLLOW_CALCULATED
    val fixedMinuteOfDay: Int?,         // FIXED: as read from the clock
    val offsetMinutes: Int?,            // FOLLOW_CALCULATED: jamaat = calculated + offset
    val enabled: Boolean,
    val minutesBefore: Int,             // ring N minutes before jamaat
    val tone: String,                   // serialized ToneRef (see §6)
)

@Entity(primaryKeys = ["date", "prayer"]) data class PrayerLog(
    val date: LocalDate, val prayer: Prayer,
    val status: PrayerStatus,           // PRAYED, PRAYED_LATE, MISSED
    val source: LogSource,              // ALARM_IM_GOING, CHECK_IN, MANUAL, AUTO_MISSED
    val updatedAt: Long,
)

@Entity data class QazaCount(@PrimaryKey val prayer: Prayer, val count: Int)

// Reliability monitoring: was each alarm on time?
@Entity data class AlarmFireLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventKey: String, val scheduledAt: Long, val firedAt: Long,
)
```

A second, read-only Room database `quran.db` is shipped in `assets/` (see §8).

### 2.2 Settings (DataStore)

`appLanguage`, `verseTranslation` (URDU / ENGLISH / BOTH), `defaultSnoozeMinutes` (5/10/20, default 10),
`fajrTwoStage`, `fajrStage2DelayMinutes`, `gradualVolume`, `autoSilent`, `autoSilentMinutes`,
`kahfReminder`, `jummahEarlyMinutes`, `ramadanMode` (AUTO / ON / OFF), `hijriAdjustDays`,
`calcMethod` (default KARACHI), `asrMadhab` (default HANAFI), `textScale`, `theme`.

### 2.3 Migration from the MVP

The MVP stores six times in SharedPreferences (`AlarmStore`). On first launch of the new version,
a one-time migration creates a `Mosque("My mosque")` with six `FIXED` rules from those values,
then deletes the old prefs. Users keep their alarms.

---

## 3. Alarm engine (foundation for every feature)

### 3.1 One planner, one scheduler

Every timed thing the app does is an **event**:

```kotlin
sealed interface PlannedEvent { val at: LocalDateTime; val key: String }
data class PrayerAlarm(..., val prayer: Prayer, val stage: Int)       // stage 2 = louder Fajr
data class Snooze(..., val prayer: Prayer)
data class CheckIn(..., val prayer: Prayer)
data class SilentStart(...); data class SilentEnd(...)
data class KahfReminder(...); data class SehriAlarm(...); data class IftarAlarm(...)
data class MidnightRefresh(...)                                       // widgets, missed finalisation
```

- `core.EventPlanner.plan(now, mosque, rules, settings, calculatedTimes): List<PlannedEvent>`
  is a **pure function** returning everything for the next 48 hours. All the rules live here:
  Jummah only on Friday, Zuhr skipped on Friday, minutes-before, Fajr stage 2,
  Ramadan alarms, auto-silent windows.
- `AlarmCoordinator.rescheduleAll()` on Android: cancel all of the app's PendingIntents, then
  register the planned events. It is **idempotent** (safe to call any number of times) and is
  called on app start, after any settings or rules change, on boot / time change / timezone change /
  app update, and from every fired event. Re-planning from scratch each time avoids the
  "lost alarm" bugs that incremental scheduling causes.

### 3.2 Which AlarmManager API for which event

| Event | API | Reason |
|---|---|---|
| Prayer alarm, snooze, Fajr stage 2, Sehri, Iftar | `setAlarmClock()` | Exact even in Doze; shows the alarm icon; allowed to start a foreground service from the background. |
| Auto-silent start/end | `setExactAndAllowWhileIdle()` | Must be on time but shouldn't show an alarm icon. |
| Check-in, Kahf reminder, midnight refresh | `setAndAllowWhileIdle()` | A few minutes late is fine; saves battery. |

PendingIntent request codes are derived from a stable `event.key` hash, so cancelling and
rescheduling always targets the same intent.

Permissions (most already in the manifest): `USE_EXACT_ALARM` (Android 13+, granted to alarm
apps), `SCHEDULE_EXACT_ALARM` (Android 12), `RECEIVE_BOOT_COMPLETED`, `POST_NOTIFICATIONS`,
`USE_FULL_SCREEN_INTENT`, plus `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` for ringing.

---

## 4. P0 features

### 4.1 Times follow the seasons

**Problem:** the scanned times are a snapshot. Maghrib moves with sunset every day, and mosques
change the other times every few weeks.

**Calculation (core):** `PrayerCalculator(lat, lng, zone, method, madhab).forDate(date)` wraps Adhan
and returns the astronomical start times: Fajr, sunrise, Zuhr, Asr, Maghrib (sunset) and Isha.
Location comes from `LocationManager.getCurrentLocation()` (coarse, asked once, no Play services)
or from a bundled city list (`cities.csv`: name, lat, lng, zone for Pakistan and India).

**Rules per prayer, set at scan time:**

| Prayer | Default mode | Stored value |
|---|---|---|
| Maghrib | `FOLLOW_CALCULATED` | `offset = scannedTime − sunset(scanDate)` (typically +3 to +10 min) |
| Fajr, Zuhr, Asr, Isha, Jummah | `FIXED` | the scanned time. These mosques change times in steps, not daily. |

The user can switch any prayer to "Follow automatically" (offset mode) on the Review screen.

**Drift guard:** `core.RuleValidator` checks every FIXED time against the calculated valid window
for each upcoming day:

- Fajr must fall between Fajr start and sunrise.
- Zuhr between Zuhr start and Asr start.
- Asr between Asr start and sunset.
- Isha at or after Isha start.

If a fixed time will leave its window within the next 7 days, the app shows a "Your mosque has probably
changed its times, please rescan" banner and notification. If the time is already invalid today, the
alarm uses the nearest valid time and the warning is shown. The user is never sent to a jamaat that
can't exist.

**Tests:** calculated times for Lahore, Karachi and Delhi against published timetables (±2 min);
offset round-trips; validator windows around the solstices.

### 4.2 Reliable alarms on Xiaomi, Oppo, Vivo and similar phones

**Checks** (`ReliabilityChecker`, shown as a checklist):

| Check | API |
|---|---|
| Battery optimization off | `PowerManager.isIgnoringBatteryOptimizations()`; fix with `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (allowed for alarm apps; declared in the Play Console). |
| Exact alarms | `AlarmManager.canScheduleExactAlarms()` |
| Notifications | `NotificationManagerCompat.areNotificationsEnabled()` |
| Full-screen alarm | `NotificationManager.canUseFullScreenIntent()` (Android 14+) |
| Autostart (brand-specific) | Can't be read. The app detects `Build.MANUFACTURER` and opens the brand's settings screen. |

**Brand intents:** a table of known component names, for example Xiaomi
`com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity`, plus Oppo/Realme
ColorOS, Vivo, Huawei, Transsion (Infinix/Tecno) and Samsung equivalents. Each is tried in order
inside `try/catch`, falling back to the app's system settings page. Each brand gets an illustrated
3-step guide.

**Self-monitoring:** every fired alarm writes an `AlarmFireLog` row (scheduled vs. actual time).
If any alarm fired more than 2 minutes late, or a scheduled alarm never fired (detected at the next
app start), the Reliability row in Settings turns red and the guide is shown again. This catches
phones that kill alarms even after setup.

**Test alarm:** schedules a real `setAlarmClock` alarm 60 seconds ahead through the normal path.

### 4.3 Full-screen alarm with "I'm going" / snooze / dismiss

**Ringing flow:**

```mermaid
sequenceDiagram
    participant AM as AlarmManager
    participant R as EventReceiver
    participant S as RingService (foreground)
    participant A as AlarmActivity
    participant DB as Room
    AM->>R: PrayerAlarm(Asr)
    R->>DB: AlarmFireLog
    R->>S: startForegroundService()
    S->>S: notification + full-screen intent, MediaPlayer (USAGE_ALARM, looping), vibration, volume ramp
    S->>A: launch over lock screen
    alt I'm going
        A->>DB: PrayerLog(Asr, PRAYED, ALARM_IM_GOING)
        A->>S: stop; start auto-silent if enabled
    else Snooze 5/10/20
        A->>S: stop; schedule Snooze(now + n)
    else Dismiss or 5-minute timeout
        A->>S: stop; CheckIn stays scheduled
    end
    S->>R: rescheduleAll()
```

**Implementation details:**
- `RingService` is a foreground service of type `mediaPlayback`. Android allows starting a
  foreground service from the background when it is triggered by an exact alarm, so it starts
  reliably. It holds a partial `WakeLock` while ringing and stops itself after 5 minutes.
- Sound: `MediaPlayer` with `AudioAttributes.USAGE_ALARM` (plays even in silent mode, respects
  the alarm volume). Volume ramps from 20% to 100% over 30–60 s with a coroutine. Vibration uses
  `VibrationEffect.createWaveform`.
- The notification carries the same three actions as buttons, so they also work from a heads-up
  notification when the screen is already on, or from a watch.
- `AlarmActivity` (already exists) gains the three buttons and the snooze pills (5/10/20, default
  from settings) and is shown with `setShowWhenLocked` / `setTurnScreenOn`.
- Snooze is just another `PlannedEvent`. A snoozed alarm re-enters the same flow.
- This replaces the MVP's `FLAG_INSISTENT` notification sound, which can't loop custom tones,
  ramp volume or time out.

### 4.4 Prayed / missed tracking and the check-in

**State machine per (date, prayer):**

```
            I'm going ─────────────► PRAYED
UNKNOWN ──  Check-in "Yes" ────────► PRAYED
            Check-in "Prayed late" ► PRAYED_LATE
            Check-in "No" ─────────► MISSED
            next prayer starts, still UNKNOWN ─► MISSED (source = AUTO_MISSED)
```

- A `CheckIn` event is planned at jamaat + 30 min (configurable). When it fires, `EventReceiver`
  checks the log and posts a notification only if the status is still UNKNOWN. The notification
  has Yes / Prayed late / No actions handled by `CheckInActionReceiver`, which writes `PrayerLog`.
- **Missed finalisation** runs inside `rescheduleAll()` (which runs at every event and at midnight):
  any past prayer whose next prayer has started and that has no log becomes `MISSED / AUTO_MISSED`.
  No separate background job is needed.
- The user can correct any day from the Stats screen ("Mark today" list). Manual edits always win.
- Jummah replaces Zuhr in the log on Fridays.

### 4.5 Verse of the day (authentic text)

- **Data:** `assets/quran.db`, built once by a script in `tools/` from:
  - Arabic: Tanzil Uthmani text (licence: verbatim use with attribution, no changes).
  - Urdu and English: published translations whose licence allows redistribution (candidates:
    Jalandhry for Urdu, Sahih International for English; **licences must be confirmed before release**).
  - Tables: `verse(surah, ayah, arabic)`, `translation(lang, surah, ayah, text)`, `surah(number, nameArabic, nameEnglish)`.
- **Selection:** a hand-curated list of about 365 verse references that read well on their own
  (`curated_verses.json`). Random verses can be confusing out of context. Verse of the day =
  `curated[epochDay % size]`, so everyone sees the same verse on the same day and it works offline.
- **Fonts:** Amiri or KFGQPC Uthmanic Hafs for Arabic, Noto Nastaliq Urdu for Urdu. Both are
  open-licensed and bundled in `res/font`.
- **No AI-generated text** anywhere in the verse pipeline.

### 4.6 Alarm tones

`ToneRef` is a sealed type serialized into `PrayerRule.tone`:

```kotlin
sealed interface ToneRef {
    data class BuiltIn(val rawRes: String) : ToneRef         // res/raw/adhan_makkah.ogg
    data class System(val uri: String) : ToneRef             // RingtoneManager TYPE_ALARM / TYPE_RINGTONE
    data class UserFile(val fileName: String) : ToneRef      // copied into filesDir/tones/
}
```

- **Built-in:** compressed OGG files in `res/raw`, sourced only from recordings with clear
  redistribution rights.
- **Phone sounds:** listed with `RingtoneManager(context).apply { setType(TYPE_ALARM or TYPE_RINGTONE) }.cursor`.
- **User files:** picked with `ActivityResultContracts.OpenDocument(arrayOf("audio/*"))`, then
  **copied** into app storage. Copying rather than keeping the original URI means the tone still
  works if the user deletes or moves the original file.
- **Preview:** the same `MediaPlayer` wrapper used by `RingService`.
- **Fallback:** if a tone fails to load, `RingService` plays the default system alarm, so an alarm is never silent.

---

## 5. P1 features

### 5.1 Two-stage Fajr alarm
The planner emits two events for Fajr: stage 1 at T (gentle tone, low start volume) and stage 2
at T + 5 min (louder tone, full volume, no gradual ramp). Tapping "I'm going" or "Dismiss" on stage 1
cancels stage 2. Stage 2 is a real `setAlarmClock` alarm, not a timer inside the service, so it
still fires if the phone killed the service.

### 5.2 Auto-silent in the mosque
- Needs Do Not Disturb access: `NotificationManager.isNotificationPolicyAccessGranted`; request with
  `Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`.
- `SilentStart` (at jamaat, or immediately on "I'm going"): save the current
  `currentInterruptionFilter`, then set `INTERRUPTION_FILTER_ALARMS` (alarms can still ring).
- `SilentEnd` (after 15/20/30 min): restore the saved mode **only if** the phone is still in the
  mode the app set. If the user changed it manually, leave it alone.

### 5.3 Friday features
- `KahfReminder` event on Friday at 09:00 local time.
- Jummah alarm = Jummah time − `jummahEarlyMinutes` (khutbah). Zuhr is skipped on Fridays when Jummah
  is on (already implemented in `AlarmPlanner`, moving into `EventPlanner`).

### 5.4 Home-screen widgets (Glance)
- Three `GlanceAppWidget`s (small / medium / large) reading a snapshot from the repositories.
- Widgets can't tick every minute cheaply, so they show **absolute** times ("Next: Asr 4:15 PM").
  They are refreshed by `GlanceAppWidget.updateAll()` from `rescheduleAll()`. Every prayer
  boundary already triggers an event, so the "next prayer" stays correct, and `MidnightRefresh`
  updates the date and verse.

### 5.5 Stats and Qaza
- Repository queries `PrayerLog` by date range; `core.StatsCalculator` computes totals, per-prayer
  rates, streaks (consecutive days with all 5 prayed) and the heatmap. It is pure and unit-tested.
- Charts are drawn with Compose `Canvas` (ring, bars, heatmap). No chart library is needed for these shapes.
- Insights are simple rules in core, e.g. if Fajr's rate is more than 20 points below the average
  and two-stage is off, suggest turning it on.
- Qaza: `QazaCount` table with +/– buttons.

### 5.6 Backup and restore
- **Automatic:** Android Auto Backup (`android:fullBackupContent` / `dataExtractionRules`) backs up
  the Room DB and DataStore to the user's own Google Drive and restores them on a new phone, with no code
  and no server. Tone files are excluded to keep the backup small.
- **Manual:** "Export to file" writes a versioned JSON (`{ "version": 1, mosques, rules, logs, qaza, settings }`)
  via `ActivityResultContracts.CreateDocument`; import validates the version and replaces data in
  one transaction, then calls `rescheduleAll()`.

### 5.7 Urdu and accessibility
- `values-ur/strings.xml`; language switch with `AppCompatDelegate.setApplicationLocales()`
  (uses `autoStoreLocales` on Android 12 and lower).
- Compose mirrors layouts automatically for RTL. Times keep Western digits to match the mosque clock.
- Text size setting multiplies `LocalDensity.fontScale`. All touch targets are at least 48dp.
  Icons get `contentDescription` for TalkBack.

---

## 6. P2 features

### 6.1 Ramadan mode
- Active when `HijrahDate.now()` (plus `hijriAdjustDays`) is in month 9, or when forced on.
- `SehriAlarm` = calculated Fajr start − 10 min (configurable); `IftarAlarm` = calculated sunset;
  Taraweeh reminder = Isha jamaat + offset. Fasts are logged in a `FastLog` table.

### 6.2 Multiple mosques
- `Mosque` rows with `isActive`; all rules are per mosque.
- **Automatic switching without background location:** when the app is opened (foreground, coarse
  location), if the user is within ~300 m of a saved mosque that isn't active, show
  "Switch to Office Masjid?". True background geofencing needs `ACCESS_BACKGROUND_LOCATION` and Play
  services, which is a heavy permission for small benefit, so it's deferred.

### 6.3 Share mosque times by QR
- Payload: `{v:1, name, lat, lng, zone, rules[]}` → kotlinx.serialization JSON → Deflate → Base64URL →
  `jamaatalarm://mosque?d=...` deep link (also works as a QR code).
- Generate with ZXing `QRCodeWriter`; scan with the existing CameraX pipeline + ZXing
  `MultiFormatReader`. Importing always opens the Review screen first.
- Later: an optional backend that stores shared mosques so people can search by area.

### 6.4 Wear OS
A `wear` module receives the schedule from the phone through the Wearable Data Layer API and sets
its own alarms with "I'm going" / "Snooze"; actions sync back to the phone's `PrayerLog`.
This is the only feature that needs Google Play services (on the watch side).

---

## 7. Testing

| Level | What | How |
|---|---|---|
| Unit (JVM, `core`) | Scanner, calculator, rules and validator, **EventPlanner** (Friday, Ramadan, two-stage, DST and timezone change, midnight edges), stats, verse selection, backup round-trip | JUnit, fixed clocks. The planner gets the most tests. |
| Scanner accuracy | Real clock photos and videos | `core/src/test/resources/samples` (add your videos here). |
| Android integration | Room migrations, repositories, receivers | Robolectric + Room in-memory DB. |
| UI | Key flows (scan → review → save, alarm actions) | Compose UI tests. |
| Device matrix (manual) | Alarms with the screen locked overnight on Xiaomi, Oppo/Realme, Vivo, Infinix/Tecno, Samsung, Pixel | `AlarmFireLog` shows lateness. Run for 3 nights per device before each release. |

---

## 8. Build order

| Phase | Delivers | Main work |
|---|---|---|
| 1. Foundation | Reliable ringing | Room + DataStore + MVP migration, `EventPlanner` + `AlarmCoordinator`, `RingService` + full-screen alarm with I'm going / snooze / dismiss, reliability checker + brand guides + fire log |
| 2. Correct times | Alarms stay right all year | Adhan calculator, location / city picker, FIXED vs FOLLOW rules, drift guard + rescan prompts, Review screen changes |
| 3. Tracking and content | Daily-use features | PrayerLog + check-in, Stats + Qaza, tones (built-in, phone, file), verse of the day, Home redesign from the Stitch designs |
| 4. Polish | Retention | Widgets, two-stage Fajr, auto-silent, Friday features, Settings screen, Urdu, backup |
| 5. Expansion | Growth | Ramadan mode, multiple mosques, QR sharing, Wear OS |

Each phase ships as a working app: tests passing, a debug APK, and the device matrix checked for
anything touching alarms.

---

## 9. Risks

| Risk | Mitigation |
|---|---|
| Phone brands kill alarms | `setAlarmClock`, battery exemption, brand guides, fire-log monitoring, test alarm |
| Play Store policy on exact alarms / full-screen intent / battery exemption | The app is an alarm clock (core function); declare each in the Play Console with that justification |
| Translation or Adhan audio licensing | Use only sources with explicit redistribution rights; record each source and licence in `CREDITS.md` |
| Mosque changes times without the user rescanning | Drift guard + rescan reminder + "last scanned" shown on Home |
| Wrong Hijri date (moon sighting differs) | User-adjustable ±2 days |
