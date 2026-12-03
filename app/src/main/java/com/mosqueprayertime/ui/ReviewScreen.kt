package com.mosqueprayertime.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosqueprayertime.core.Astronomy
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.core.RuleValidator
import com.mosqueprayertime.data.AlarmSettings
import com.mosqueprayertime.data.CalcSettings
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import com.mosqueprayertime.scanner.PrayerRules
import java.time.LocalDate

/**
 * Lets the user confirm what was read before any alarm is set. Readings with weak frame
 * agreement are flagged so the user checks them against the clock.
 */
@Composable
fun ReviewScreen(
    initial: List<PrayerRule>,
    initialSettings: AlarmSettings,
    /** Per-prayer agreement 0..1 from the scanner, or null when entered manually. */
    agreement: List<Double>?,
    highlighted: Int?,
    /** Calculated times for the mosque's location, or null when no location is set. */
    astronomy: Astronomy?,
    placeName: String?,
    calc: CalcSettings,
    onSave: (List<PrayerRule>, AlarmSettings) -> Unit,
    onRescan: () -> Unit,
    /** Opens the location screen; receives the times as currently edited so they aren't lost. */
    onSetLocation: (List<PrayerRule>) -> Unit,
) {
    val context = LocalContext.current
    val alarms = remember { mutableStateListOf(*initial.toTypedArray()) }
    var minutesBefore by remember { mutableIntStateOf(initial.firstOrNull()?.minutesBefore ?: 0) }
    var alarmSettings by remember { mutableStateOf(initialSettings) }
    val violations = PrayerRules.violations(alarms.map { it.time })
    val today = remember(astronomy) { astronomy?.on(LocalDate.now()) }
    fun current() = alarms.map { it.copy(minutesBefore = minutesBefore) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Check the times", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (agreement != null) "Compare with the clock. Tap a time to correct it."
            else "Enter the jamaat times shown on the mosque clock.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (violations > 0) {
            Text(
                "Some times look unusual (wrong order or hour). Please double-check.",
                color = Color(0xFFE65100), style = MaterialTheme.typography.bodyMedium,
            )
        }

        if (astronomy == null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(
                        "Set your location so Maghrib follows sunset all year, and so you're warned when your mosque changes its times.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { onSetLocation(current()) }) { Text("Set location") }
                }
            }
        } else {
            LocationLine(placeName, calc) { onSetLocation(current()) }
        }

        alarms.forEachIndexed { i, alarm ->
            val weak = agreement != null && agreement[i] < 0.8
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (weak) Color(0xFFFFF3E0) else MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(alarm.prayer.arabic, fontSize = 22.sp)
                        Text(
                            alarm.prayer.english + (if (highlighted == i) " • now" else "") + (if (weak) " • check this" else ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = {
                        val m = alarm.prayer.toMinuteOfDay(alarm.time)
                        TimePickerDialog(context, { _, h24, min ->
                            val h12 = if (h24 % 12 == 0) 12 else h24 % 12
                            alarms[i] = alarm.copy(time = ClockTime(h12, min))
                        }, m / 60, m % 60, false).show()
                    }) {
                        Text(formatWithAmPm(alarm.prayer, alarm.time), fontSize = 24.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = alarm.enabled, onCheckedChange = { alarms[i] = alarm.copy(enabled = it) })
                }
                if (today != null) {
                    val follow = alarm.mode == RuleMode.FOLLOW_CALCULATED
                    val time = alarm.fixedTime
                    val start = today.start(alarm.prayer)
                    val offset = RuleValidator.offsetFor(alarm.prayer, time, today)
                    val window = RuleValidator.window(alarm.prayer, today)
                    val (note, warn) = when {
                        follow && alarm.prayer == Prayer.MAGHRIB && offset !in 0..30 ->
                            "That's ${signed(offset)} min from sunset (${start.formatted()}). Check the Maghrib time." to true
                        follow -> "Moves with ${alarm.prayer.calculatedReference()}: today ${start.formatted()} ${signed(offset)} min" to false
                        !RuleValidator.isValid(alarm.prayer, time, today) ->
                            "Today this is ${outsideWindowReason(alarm.prayer, time, window.start, window.end)}. Check the time" +
                                (if (alarm.prayer == Prayer.ASR || alarm.prayer == Prayer.ZUHR) " or the Asr setting." else ".") to true
                        else -> "Same time every day" to false
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            note, Modifier.weight(1f),
                            color = if (warn) Color(0xFFE65100) else Color.Unspecified,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FilterChip(
                            selected = follow,
                            onClick = { alarms[i] = alarm.copy(mode = if (follow) RuleMode.FIXED else RuleMode.FOLLOW_CALCULATED) },
                            label = { Text("Follow ${alarm.prayer.calculatedReference()}") },
                        )
                    }
                }
            }
        }

        Text("Ring before jamaat", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 5, 10, 15, 30).forEach { m ->
                FilterChip(selected = minutesBefore == m, onClick = { minutesBefore = m }, label = { Text(if (m == 0) "On time" else "$m min") })
            }
        }

        Text("Default snooze", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5, 10, 20).forEach { m ->
                FilterChip(
                    selected = alarmSettings.snoozeMinutes == m,
                    onClick = { alarmSettings = alarmSettings.copy(snoozeMinutes = m) },
                    label = { Text("$m min") },
                )
            }
        }
        SettingSwitch("Gradually increase volume", alarmSettings.gradualVolume) { alarmSettings = alarmSettings.copy(gradualVolume = it) }
        SettingSwitch("Vibrate", alarmSettings.vibrate) { alarmSettings = alarmSettings.copy(vibrate = it) }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { onSave(current(), alarmSettings) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Set alarms") }
        OutlinedButton(onClick = onRescan, modifier = Modifier.fillMaxWidth()) { Text("Scan again") }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun signed(minutes: Int) = if (minutes >= 0) "+$minutes" else "−${-minutes}"

fun formatWithAmPm(prayer: Prayer, time: ClockTime): String {
    val m = prayer.toMinuteOfDay(time)
    return "%d:%02d %s".format(time.hour, time.minute, if (m < 12 * 60) "AM" else "PM")
}
