# Jamaat Alarm: Feature Implementation List

The UI prompts for these features are in [google-stitch-prompt.md](google-stitch-prompt.md).
How each feature is built technically is in [technical-design.md](technical-design.md).

Features grouped by priority. **P0** = needed for alarms to be correct and reliable,
**P1** = high value, low effort, **P2** = larger features for later.

## P0: Correctness and reliability

| # | Feature | How it works | Screens |
|---|---|---|---|
| 1 | **Times follow the seasons** | Calculate today's astronomical prayer times on the phone (offline, using the Adhan library and GPS or a chosen city). When the clock is scanned, store each prayer as *offset from the calculated time* (e.g. Maghrib = sunset + 5 min). Alarms are computed daily from calculated time + offset, so they stay right between scans. Maghrib follows sunset by default. If the mosque's times look stale (e.g. a fixed time drifting more than 15 min from the calculated window), suggest a rescan. | Onboarding 3, Home, Review |
| 2 | **Reliable alarms on Chinese-brand phones** | Request battery-optimization exemption; detect the phone brand and show brand-specific autostart / battery steps; check exact-alarm, notification and full-screen permissions; "Test alarm" rings in 1 minute. | Reliability guide, Settings 9 |
| 3 | **Full-screen alarm with actions** | Full-screen alarm over the lock screen. **I'm going** marks the prayer as prayed and turns on auto-silent. **Snooze** offers 5 / 10 / 20 min (default 10, configurable). **Dismiss** stops the alarm. | Alarm screen |
| 4 | **Prayed / missed tracking** | "I'm going" = prayed. If nothing is tapped, send a "Did you pray?" check-in after the prayer (Yes / Prayed late / No). Count as missed only on "No", or if unanswered when the next prayer starts. Store in a local database (Room). | Check-in, Stats |
| 5 | **Authentic Quran verses** | Bundle a verified dataset offline: Tanzil Uthmani Arabic text plus published translations (e.g. Fateh Muhammad Jalandhry for Urdu, Sahih International for English; verify each licence). Pick the verse of the day deterministically by date. Never generate verses or translations with AI. Translation language (Urdu / English / both) is chosen in Settings. | Home, Settings 6 |
| 6 | **Alarm tones** | Built-in tones (bundled Adhan and gentle sounds with clear licences) plus the phone's own alarm sounds (RingtoneManager), plus user files through the system file picker with persisted URI permission. Tones can be set per prayer or Fajr-only, with preview and gradual volume. | Tone picker, Settings 1 |

## P1: High value, low effort

| # | Feature | How it works | Screens |
|---|---|---|---|
| 7 | **Two-stage Fajr alarm** | A gentle tone first, then a louder tone after 5 min if not acknowledged, with volume rising gradually. | Alarm (Fajr variant), Settings 2 |
| 8 | **Auto-silent in the mosque** | With Do Not Disturb access, switch to DND from jamaat time for 15 / 20 / 30 min (or when "I'm going" is tapped), then restore the previous mode. | Settings 3, Home chip |
| 9 | **Friday features** | Surah Al-Kahf reminder on Friday morning; Jummah alarm 15 / 30 / 45 min before jamaat so the user arrives for the khutbah. Zuhr is skipped on Fridays when Jummah is on (already implemented). | Home Friday card, Settings 4 |
| 10 | **Home-screen widgets** | Glance widgets: small (next prayer + countdown), medium (all times), large (all times + verse). Updated by the alarm scheduler and at midnight. | Widgets |
| 11 | **Stats and Qaza tracker** | Week / month / year charts, streaks, per-prayer breakdown, calendar heatmap, insights (e.g. suggest the two-stage Fajr alarm), and an outstanding Qaza count. | Stats |
| 12 | **Backup & restore** | Export the database and settings as a file; optional weekly auto-backup to the user's own Google Drive (app-data folder). | Backup |
| 13 | **Urdu language and accessibility** | Full Urdu UI with right-to-left layout, adjustable text size, large tap targets, TalkBack labels. | All |

## P2: Larger features for later

| # | Feature | How it works | Screens |
|---|---|---|---|
| 14 | **Ramadan mode** | Sehri-end alarm (Fajr start minus a margin), Iftar alarm (Maghrib), Taraweeh reminder, fasts-kept tracker. Turns on automatically from the Hijri calendar. | Ramadan Home, Settings 5 |
| 15 | **Multiple mosques** | Save several mosques, each with its own times and offsets; switch manually or automatically by location (geofence). | Mosques, Home dropdown |
| 16 | **Share mosque times** | Encode a mosque's times and offsets in a QR code or link so others can import them without scanning. Later, an optional backend could crowd-source mosque timetables. | Mosques |
| 17 | **Wear OS** | Alarm on the watch with "I'm going" and "Snooze". | Watch |

## Principles

- **Private by default:** no account; prayer history stays on the phone unless the user backs up to their own Drive.
- **Encouraging, never shaming:** stats show streaks and progress rather than failures.
- **Offline first:** scanning, prayer-time calculation, verses and alarms all work without internet.
- **The user confirms:** scanned times are always reviewed before alarms are set.
