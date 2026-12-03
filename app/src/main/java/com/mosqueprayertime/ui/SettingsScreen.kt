package com.mosqueprayertime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.ToneRef
import com.mosqueprayertime.core.label
import com.mosqueprayertime.data.AlarmSettings
import com.mosqueprayertime.data.VerseLanguage
import com.mosqueprayertime.scanner.Prayer

@Composable
fun SettingsScreen(
    alarm: AlarmSettings,
    rules: List<PrayerRule>?,
    checkInMinutes: Int,
    verseLanguage: VerseLanguage,
    verseAttribution: String,
    onAlarm: (AlarmSettings) -> Unit,
    onCheckIn: (Int) -> Unit,
    onVerseLanguage: (VerseLanguage) -> Unit,
    /** null = the tone for all prayers. */
    onTone: (Prayer?) -> Unit,
    onLocation: () -> Unit,
    onReliability: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Section("Alarm sound")
        NavRow("All prayers", ToneRef.parse(alarm.defaultTone).label()) { onTone(null) }
        rules?.forEach { r ->
            NavRow("  ${r.prayer.english}", r.tone?.let { ToneRef.parse(it).label() } ?: "Same as all prayers") { onTone(r.prayer) }
        }
        Text("Default snooze", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5, 10, 20).forEach { m ->
                FilterChip(selected = alarm.snoozeMinutes == m, onClick = { onAlarm(alarm.copy(snoozeMinutes = m)) }, label = { Text("$m min") })
            }
        }
        SwitchRow("Gradually increase volume", alarm.gradualVolume) { onAlarm(alarm.copy(gradualVolume = it)) }
        SwitchRow("Vibrate", alarm.vibrate) { onAlarm(alarm.copy(vibrate = it)) }

        Section("Prayer record")
        Text("Ask \"Did you pray?\" after jamaat", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "Off", 15 to "15 min", 30 to "30 min", 60 to "1 hour").forEach { (m, label) ->
                FilterChip(selected = checkInMinutes == m, onClick = { onCheckIn(m) }, label = { Text(label) })
            }
        }
        Text(
            "Only asked if you didn't tap \"I'm going\". Prayers still unmarked when the next jamaat passes are counted as missed; you can correct them on the Stats tab.",
            style = MaterialTheme.typography.bodySmall,
        )

        Section("Verse of the day")
        VerseLanguage.entries.forEach { v ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = verseLanguage == v, onClick = { onVerseLanguage(v) }, role = Role.RadioButton),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = verseLanguage == v, onClick = null)
                Text(v.label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Text(verseAttribution, style = MaterialTheme.typography.bodySmall)

        Section("Mosque")
        NavRow("Location & calculation", "Sunset, Asr method, time-change warnings", onLocation)
        NavRow("Make alarms reliable", "Permissions, battery settings, test alarm", onReliability)
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 6.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun NavRow(title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
