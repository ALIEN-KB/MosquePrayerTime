# Mosque Prayer Alarm

Android app that reads the jamaat times from a mosque's LED prayer clock with the camera
and sets an alarm for each prayer.

## How it reads the clock (no OCR)

General OCR (Tesseract, ML Kit, Arabic/Urdu OCR) is the wrong tool for these clocks:
the digits are 7-segment LEDs that flicker and bloom on camera, and the Arabic prayer names
never change. Instead, `core` does this:

1. **Find LED rows by colour.** Red/orange or green glow pixels → connected components →
   horizontal rows. Rows glued together by glare are split; rows broken into halves at low
   resolution are merged.
2. **Identify prayers by position, not text.** The six prayer rows are the six consecutive
   `H MM` rows that are most evenly spaced and aligned (this skips the current-time row, the
   "remaining time" row, the Hijri date/temperature ticker, etc.).
3. **Decode digits by their segments.** Each row is binarised with several adaptive
   thresholds over two measures, *luminance* (well-exposed LEDs) and *whiteness*
   (over-exposed LEDs whose cores clip to white). The italic slant is removed, the row is
   split into digit cells, and the 7 segment areas of each cell are sampled and matched
   against the digit patterns.
4. **Check against prayer rules.** Each prayer has plausible hours (Fajr 3–7, Asr 2–6, …)
   and the daily prayers must be in order. When a digit is ambiguous, the plausible
   reading wins (e.g. Asr "7:15" → "5:15").
5. **Vote across camera frames.** The live scanner analyses frames continuously and only
   accepts a time once at least 4 frames agree (≥60%), which removes flicker and noise errors.
6. **Lower exposure.** The camera starts at about −1.5 EV so LED segments stay sharp
   instead of blooming into blobs. A brightness slider lets the user adjust it.
7. **The user confirms.** The review screen shows every time (AM/PM worked out from the
   prayer) and flags rows where frames disagreed. Any time can be corrected with a picker.

The green row, which many clocks use for the current prayer, is also detected.

## Project layout

```
core/                 Pure Kotlin/JVM, unit-tested on a desktop JVM
  scanner/            LED clock scanner, 7-segment decoding, prayer rules, frame voting
  core/               EventPlanner (decides every alarm), FireLogAnalyzer (alarm reliability),
                      PrayerCalculator (Adhan), RuleValidator (drift guard), Cities (bundled list)
app/                  Android app (Kotlin, Jetpack Compose, CameraX, Room, DataStore)
  data/               Room database (mosques, prayer rules, prayer log, snoozes, alarm fire log),
                      settings, repositories, migration from the MVP's saved times
  alarm/              AlarmCoordinator (registers the plan), EventReceiver, RingService
                      (foreground ringing), AlarmActivity (full-screen alarm)
  reliability/        Permission checks, phone-brand battery guides, fire-log analysis
  location/           One-off location fix through LocationManager (no Play services)
  content/            Verse of the day (assets/verses.json)
  scan/, ui/          Camera scanner and Compose screens (Home / Stats / Settings tabs)
docs/                 Stitch UI prompts, feature list, technical design
tools/                build_verses.py (verse data from published sources), make_tones.py (built-in tones)
```

## Build & test

Requirements: Android Studio (or JDK 17+ and the Android SDK, platform 35).

```bash
./gradlew :core:test               # scanner, planner, calculator, drift guard tests (JVM)
./gradlew :app:testDebugUnitTest   # alarm engine, ring service, DB migration tests (Robolectric)
./gradlew assembleDebug            # APK → app/build/outputs/apk/debug/app-debug.apk
```

Scanner debug images (binarised, de-skewed rows) can be written during the tests:

```bash
SCANNER_DEBUG_DIR=/tmp/scan-debug ./gradlew :core:test --rerun-tasks
```

Robolectric downloads its Android framework jars on first run. On machines without access to
Maven Central, put `android-all-instrumented-*.jar` files in `.robolectric-deps/` and the
tests run offline.

## Current accuracy (sample photos)

| Photo | Result |
|---|---|
| `clock_a.jpg`: clean phone photo | 6/6 correct, highlight detected |
| `clock_b.jpg`: reflections on glass, glare | 6/6 correct, highlight detected |
| `springfield_lowres.jpg`: different brand, 252×400 px | 6/6 correct, highlight detected |
| `spt30_lowres.jpg`: 196×196 px web thumbnail | 5/6 rows read (too small) |
| `clock_a_zoomed.jpg`: digital zoom, heavily over-exposed | 2/6 rows (the case the low-exposure live scan prevents) |

To improve accuracy further, add more photos or short videos to
`core/src/test/resources/samples/` with their expected times in `SampleImagesTest`.

## Alarm behaviour

- `EventPlanner` (pure, in `core`) decides every alarm for the next 48 hours. `AlarmCoordinator`
  cancels everything it registered before and registers the fresh plan. It runs on app start,
  after every change, after every alarm, and on reboot / time / time-zone change.
- Prayer alarms use `AlarmManager.setAlarmClock` (exact, works in Doze, shows the alarm icon).
- When an alarm fires, `RingService` (a foreground service) loops the phone's alarm sound on
  the alarm stream, gradually raises the volume, vibrates, and opens the full-screen alarm over
  the lock screen. If nobody answers, it stops after 5 minutes.
- Alarm actions:
  - **I'm going** records the prayer as prayed.
  - **Remind me in 5 / 10 / 20 min** snoozes (the default is set in settings).
  - **Dismiss** stops the alarm.
- Jummah rings on Fridays only. When Jummah is on, Zuhr is skipped on Fridays.
- Optional "ring N minutes before jamaat".
- **Reliability:**
  - Checks notifications, exact alarms, battery optimization and full-screen permission.
  - Shows step-by-step guides for Xiaomi, Oppo/Realme/OnePlus, Vivo, Huawei/Honor,
    Infinix/Tecno and Samsung.
  - Logs when each alarm was due and when it actually rang, and warns if the phone delayed
    or blocked one.
  - A test alarm rings 1 minute later to confirm alarms work.

## Times that stay right all year

- **Location** (optional, asked once): "Use my current location" (framework `LocationManager`,
  works without Google Play services) or a bundled city list for Pakistan, India, Bangladesh,
  Afghanistan, the UK and the Gulf. It is used only on the phone.
- **Calculation:** Adhan library, Karachi method and Hanafi Asr by default; other methods and
  Shafi Asr can be chosen. Checked in tests against an independent implementation of the
  formulas for Lahore, Karachi and Delhi in all four seasons (within 2 minutes).
- **Follow automatically:** any prayer can follow its calculated time plus an offset taken from
  the scanned time. Maghrib does this by default once a location is set (e.g. sunset + 6 min).
  Other prayers keep the clock's fixed time, because mosques change those in steps.
- **Drift guard:** every fixed time is checked against its prayer window (Fajr before sunrise,
  Zuhr before Asr, Asr before sunset, Isha after Isha starts) for the next 7 days. If one
  leaves its window, Home shows "Your mosque has probably changed its times" with a Rescan
  button and one notification is sent. A time that is already impossible is moved to the
  nearest valid time so the alarm never points to a jamaat that can't happen.

## Prayer record, tones and verse of the day

- **Record:** "I'm going" on an alarm records the prayer as prayed. If nothing is recorded,
  a "Did you pray?" notification (Yes / Prayed late / No) comes 30 minutes after jamaat
  (15 / 30 / 60 min or off in Settings). A prayer still unmarked when the next jamaat passes
  counts as missed. Only prayers with their alarm on are tracked automatically, and only from
  when tracking started. Any of the last three days can be corrected on the Stats tab.
- **Stats tab:** prayed / late / missed ring, per-prayer rates, streaks, a 5-week heatmap,
  tips for the most-missed prayer, and a qaza (make-up prayer) counter.
- **Tones:** one tone for all prayers and optionally one per prayer: four built-in tones
  (original, synthesized by `tools/make_tones.py`), the phone's alarm and ringtone sounds, or any
  audio file (e.g. an Adhan recording), which is copied into the app. If a tone can't play,
  the phone's alarm sound plays instead.
- **Verse of the day:** 104 hand-picked verses that read well on their own, in Arabic with Urdu,
  English or both. The text is copied verbatim from published sources by
  `tools/build_verses.py` (see `CREDITS.md`); nothing is typed or generated.
