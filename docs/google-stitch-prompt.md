# Jamaat Alarm: Google Stitch UI Prompts and Feature List

How to use: in Google Stitch, create a **Mobile** project. Paste **Prompt 1** first to set the
style, then paste each screen prompt **one at a time**. Stitch gives better results one screen
at a time than with everything in one prompt.

---

## Prompt 1: App overview and visual style (paste first)

```
Design an Android app called "Jamaat Alarm" for Muslims in Pakistan and India. The user points their phone camera at the LED prayer-time clock in their mosque, the app reads the 6 jamaat times (Fajr, Zuhr, Asr, Maghrib, Isha, Jummah) and sets an alarm for each. It tracks prayers prayed vs missed, shows a daily Quranic verse with Urdu/English translation, keeps times correct as the seasons change, can silence the phone in the mosque, and works fully offline with no account.

Visual style:
- Calm, spiritual, premium. Dark mode first, with a light mode.
- Colors: deep night green background (#0B1F17), surface #12291F, primary emerald (#2E9E6A), accent soft gold (#D4AF6A) for highlights, LED red (#FF3B30) and LED green (#7CFC00) only as small nods to the mosque clock.
- Prayer times are shown in a large, clean seven-segment / digital-clock style font, echoing the mosque clock.
- Arabic prayer names in an elegant Naskh font (like Amiri), Urdu in Nastaliq (like Noto Nastaliq Urdu), English in a modern sans (like Manrope).
- Subtle geometric Islamic pattern (girih / arabesque) used very lightly as a background texture in headers only.
- Rounded cards (20px radius), generous spacing, large tap targets (many users are elderly), high-contrast text, adjustable text size.
- Full right-to-left layout support for Urdu.
- Tone is encouraging and never guilt-inducing.
- Bottom navigation with 4 tabs: Home, Stats, Scan, Settings.
```

---

## Prompt 2: Onboarding and permissions

```
Design a 5-step onboarding flow with a progress indicator:
1. Welcome: illustration of a phone scanning a mosque LED clock, title "Never miss jamaat", subtitle "No account. Your data stays on your phone.", button "Get started".
2. Language: large cards "English" and "اردو"; then "Verse of the day translation": Urdu / English / Both.
3. Location (optional): "Allow location so times stay correct as sunset changes every day", with buttons "Allow" and "Choose city manually".
4. Permissions: one card per permission with an icon and a plain-language reason. Camera ("to read the mosque clock"), Notifications ("so alarms can ring"), Alarms & reminders ("to ring exactly on time"), Display over lock screen ("full-screen alarm"), Do Not Disturb access ("to silence your phone in the mosque, optional"). Each has an "Allow" button that turns into a green check.
5. "Scan your mosque clock" with buttons "Scan now" and "Enter times manually".
```

---

## Prompt 3: Make alarms reliable (battery guide)

```
Design a "Make alarms reliable" screen, shown in onboarding and from Settings.
Header warning card: "Some phones (Xiaomi, Oppo, Vivo, Realme, Infinix, Tecno) stop alarms to save battery."
A status checklist with green check / red cross per item: "Battery optimization off", "Autostart allowed", "Alarms & reminders allowed", "Notifications allowed", "Full-screen alarm allowed". Each failed item has a "Fix" button.
Below: a "Your phone: Xiaomi Redmi Note 13" card with 3 numbered illustrated steps (simple phone screenshots with highlighted toggles) specific to that brand.
A "Test alarm" button: "Rings in 1 minute; lock your phone to check."
```

---

## Prompt 4: Home screen

```
Design the Home screen.
Top: greeting with today's Gregorian and Hijri date (e.g. "Wednesday, 3 December · 12 Jumada al-Akhirah 1448"), the mosque name with a small dropdown to switch mosques ("Masjid Al-Noor ▾"), and a small label "Last scanned 3 days ago".
Hero card: "Next prayer: Asr" in Arabic and English, jamaat time "4:15 PM" in large digital-clock digits, live countdown "in 1h 24m", alarm tone name with a bell icon, and a small "🔕 Auto-silent 4:15–4:35" chip.
A vertical list of all 6 prayers (Fajr, Zuhr, Asr, Maghrib, Isha, Jummah), each row with Arabic name, English name, time, and an alarm on/off toggle. Prayers already passed today show a status chip: green "Prayed", amber "Prayed late", or muted red "Missed". The next prayer row has a gold border. The Maghrib row has a small sun icon and the caption "follows sunset · updates daily".
On Fridays, a card: "Jummah Mubarak · Read Surah Al-Kahf" with a checkbox.
"Verse of the day" card: Arabic Quran verse in large Amiri font, translation underneath (Urdu, English or both per settings), surah and verse reference (e.g. "Al-Baqarah 2:153"), share and bookmark icons.
Bottom banner: "Times changed at your mosque? Rescan" with a camera icon.
```

---

## Prompt 5: Scan screen

```
Design the live camera Scan screen.
Full-screen camera preview showing a mosque LED prayer clock. A rounded guide frame in the center with corner brackets; the frame turns green when the clock is detected.
Top overlay (semi-transparent dark): instruction "Fit the whole clock inside the frame", a thin progress bar, and a row of 6 small chips (Fajr…Jummah) that fill in live with detected times; chips are amber while uncertain and green once confirmed.
A vertical brightness slider on the right edge with a sun icon and the hint "Lower if digits look blurry".
Bottom bar: "From photo" (gallery icon), a large circular status button in the center, "Enter manually" (keyboard icon).
Also design the success state: a checkmark animation with "All 6 times read" before moving to review.
```

---

## Prompt 6: Review/confirm screen

```
Design the "Check the times" screen shown after scanning.
Title "Check the times", subtitle "Compare with the mosque clock. Tap any time to fix it."
A thumbnail of the captured clock photo at the top, tappable to enlarge.
Mosque name field ("Masjid Al-Noor") with an edit icon.
6 editable cards (Fajr, Zuhr, Asr, Maghrib, Isha, Jummah): Arabic + English name, time with AM/PM in digital font, alarm toggle. One card in a warning state (amber background, "Please check this") for a low-confidence reading. The Maghrib card has a toggle "Follow sunset daily (recommended)" with the caption "Sunset + 5 min".
"Ring before jamaat" with selectable pills: On time, 5 min, 10 min, 15 min, 30 min.
Primary full-width button "Set alarms", secondary text button "Scan again".
Also show the time-picker bottom sheet that opens when a time is tapped.
```

---

## Prompt 7: Full-screen alarm (ringing)

```
Design the full-screen alarm that appears over the lock screen when a prayer alarm rings.
Dark immersive background with a soft glowing gradient and a faint mosque silhouette / geometric pattern.
Center: prayer name in very large Arabic calligraphy ("العصر"), English "Asr Jamaat" beneath, time "4:15 PM" in digital digits, and the line "Jamaat starts in 10 minutes at Masjid Al-Noor".
A gentle pulsing ring animation around the prayer name.
Three large actions at the bottom:
1. Primary big emerald button "I'm going" (walking-person icon): records the prayer as prayed, stops the alarm, and turns on auto-silent for the jamaat.
2. Secondary button "Remind me in 10 min" (snooze), with selectable pills above it: 5 · 10 · 20 min (10 selected by default).
3. Text button "Dismiss".
Very large tap targets, readable at arm's length.
Also design the Fajr variant: darker, a "Stage 2 of 2 · louder" label, and a volume-rising indicator.
```

---

## Prompt 8: "Did you pray?" check-in

```
Design the after-prayer check-in, used when the user did not tap "I'm going":
1. A heads-up notification: "Did you pray Asr?" with three action buttons: "Yes", "Prayed late", "No".
2. The same check-in as a bottom sheet inside the app on the Home screen, with the prayer name in Arabic and English and the same three large buttons, plus the note "Answering helps your stats; skipped check-ins count as missed only after the next prayer."
Warm, gentle tone; no red warning colors.
```

---

## Prompt 9: Stats screen

```
Design the "Stats" screen for prayer tracking. Encouraging, never guilt-inducing.
Top: a segmented control Week / Month / Year.
Hero: a circular progress ring "28 of 35 prayers this week" (80%) and a streak badge "🔥 6-day streak".
A per-prayer horizontal bar breakdown (Fajr, Zuhr, Asr, Maghrib, Isha) showing prayed / prayed late / missed, with Fajr typically lowest.
A month calendar heatmap: each day shaded by how many of the 5 prayers were prayed (0–5).
An insight card: "Fajr is your hardest prayer. Try the two-stage Fajr alarm.", with a button "Turn on".
A "Qaza (makeup) prayers" card: outstanding count per prayer with + / – buttons and a total.
A "Mark today" list where the user can tap each prayer to set Prayed / Prayed late / Missed.
A small lock icon line: "Private: stored only on this phone."
```

---

## Prompt 10: Settings screen

```
Design the Settings screen, grouped in cards:
1. Alarm: Alarm tone (opens tone picker), Volume, Vibrate, Gradually increase volume, Default snooze (pills 5 / 10 / 20 min), Ring before jamaat (On time / 5 / 10 / 15 / 30 min).
2. Fajr: Two-stage Fajr alarm toggle (gentle tone, then louder after 5 min), separate Fajr tone.
3. In the mosque: Auto-silent during jamaat toggle, duration pills (15 / 20 / 30 min).
4. Friday: Surah Al-Kahf reminder toggle, Jummah alarm before khutbah (pills 15 / 30 / 45 min).
5. Ramadan mode: toggle, with Sehri-end alarm and Iftar alarm rows, Taraweeh reminder.
6. Verse of the day: translation language (Urdu / English / Both), show on home screen toggle.
7. Mosques: list of saved mosques (Home mosque, Office mosque) with "Switch automatically by location" toggle and "Add mosque".
8. Language & display: App language (English / اردو), Text size, Theme (System / Dark / Light).
9. Reliability: "Make alarms reliable" row with a red dot when something is wrong.
10. Data: Backup & restore (file / Google Drive), Privacy ("All data stays on your phone"), About.
```

---

## Prompt 11: Alarm tone picker

```
Design the Alarm tone picker screen.
Tabs at the top: "Built-in" and "My files".
"Apply to" segmented control at the top: All prayers / Fajr only / Each prayer separately.
Built-in tab: tones grouped as "Adhan" (Makkah Adhan, Madinah Adhan, Mishary Alafasy Adhan), "Gentle" (Soft chime, Takbeer, Nasheed hum), and "Phone sounds" (device alarm and ringtone sounds). Each row has a play/pause preview button, tone name, duration, and a radio button.
My files tab: an empty state with a music-note illustration and a button "Choose audio file (MP3, M4A, OGG)", plus a list of added files with delete icons.
Sticky bottom button "Use this tone".
```

---

## Prompt 12: Mosques (multiple mosques and sharing)

```
Design a "My mosques" screen.
A list of mosque cards: name, area, small map thumbnail, today's next jamaat time, "Last scanned 3 days ago", and a "Default" badge on one.
Each card has a menu: Rescan, Edit times, Share, Delete.
A "Share mosque times" bottom sheet: a large QR code, "Anyone can scan this to get Masjid Al-Noor's times", buttons "Share link" and "Save image".
A floating "+" button with options: "Scan mosque clock", "Scan a shared QR code", "Enter manually".
```

---

## Prompt 13: Ramadan mode

```
Design the Ramadan mode Home variant.
A crescent-moon header "Ramadan 14 · 1448" with a gold accent.
A large dual card: "Sehri ends 4:52 AM" and "Iftar 5:41 PM" with a live countdown to the next one.
A 30-day progress strip of fasts kept (tappable days).
The normal 6-prayer list below, plus a "Taraweeh 8:30 PM" row with a toggle.
The verse of the day card at the bottom.
```

---

## Prompt 14: Home-screen widgets and watch

```
Design 3 Android home-screen widgets (Material You style, rounded corners, dark green/gold theme) on a phone wallpaper mockup:
1. Small (2x1): "Next: Asr 4:15 PM", countdown "in 1h 24m".
2. Medium (4x2): all 6 prayer times in a compact grid, next prayer highlighted in gold, mosque name and Hijri date.
3. Large (4x3): next-prayer hero, all prayer times, and a one-line verse of the day.
Also show a light-mode version of the medium widget, and a round Wear OS smartwatch screen showing "Asr 4:15 PM · in 10 min" with "I'm going" and "Snooze" buttons.
```

---

## Prompt 15: Backup and restore

```
Design a "Backup & restore" screen.
Card 1, "Backup": last backup date, toggle "Auto-backup weekly to Google Drive", buttons "Back up now" and "Export to file".
Card 2, "Restore": "Restore from Google Drive", "Import from file", with a note "Restores your mosques, alarm settings, prayer history and Qaza counts."
A privacy note: "Backups are stored in your own Google Drive; we never see your data."
```

---

# Feature implementation list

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
