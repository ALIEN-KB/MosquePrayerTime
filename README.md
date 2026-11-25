# Mosque Prayer Alarm

Android app that reads the jamaat times from a mosque's LED prayer clock with the camera
and sets an alarm for each prayer.

## How it reads the clock (no OCR)

General OCR (Tesseract, ML Kit, Arabic/Urdu OCR) is the wrong tool for these clocks:
the digits are 7-segment LEDs that flicker and bloom on camera, and the Arabic prayer names
never change. Instead, `scanner-core` does this:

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
scanner-core/   Pure Kotlin/JVM: image processing, 7-segment decoding, prayer rules,
                frame voting, alarm planning. Unit-tested against real clock photos.
app/            Android app (Kotlin, Jetpack Compose, CameraX)
  scan/         CameraX analyzer → scanner → frame voter
  ui/           Home, Scan, Review screens
  alarm/        AlarmManager.setAlarmClock scheduling, ringing notification,
                full-screen alarm, reschedule after reboot/time change
```

## Build & run

Requirements: Android Studio (or JDK 17+ and the Android SDK, platform 35).

```bash
./gradlew :scanner-core:test     # scanner tests on sample photos
./gradlew assembleDebug          # APK → app/build/outputs/apk/debug/app-debug.apk
```

Scanner debug images (binarised, de-skewed rows) can be written during the tests:

```bash
SCANNER_DEBUG_DIR=/tmp/scan-debug ./gradlew :scanner-core:test --rerun-tasks
```

## Current accuracy (sample photos)

| Photo | Result |
|---|---|
| `clock_a.jpg`: clean phone photo | 6/6 correct, highlight detected |
| `clock_b.jpg`: reflections on glass, glare | 6/6 correct, highlight detected |
| `springfield_lowres.jpg`: different brand, 252×400 px | 6/6 correct, highlight detected |
| `spt30_lowres.jpg`: 196×196 px web thumbnail | 5/6 rows read (too small) |
| `clock_a_zoomed.jpg`: digital zoom, heavily over-exposed | 2/6 rows (the case the low-exposure live scan prevents) |

To improve accuracy further, add more photos or short videos to
`scanner-core/src/test/resources/samples/` with their expected times in `SampleImagesTest`.

## Alarm behaviour

- One exact alarm per prayer via `AlarmManager.setAlarmClock` (works in Doze, shows the
  alarm icon). Each alarm reschedules the next one when it rings.
- Jummah rings on Fridays only. When Jummah is on, Zuhr is skipped on Fridays.
- Optional "ring N minutes before jamaat".
- Alarms are re-registered after reboot, app update, and time or time-zone changes.
