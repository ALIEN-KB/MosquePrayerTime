package com.mosqueprayertime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosqueprayertime.core.PrayerRing
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.reliability.ReliabilityState
import com.mosqueprayertime.scanner.Prayer
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    rules: List<PrayerRule>?,
    nextRings: Map<Prayer, PrayerRing>,
    prayedToday: Set<Prayer>,
    scannedAtMillis: Long?,
    reliability: ReliabilityState?,
    onScan: () -> Unit,
    onEdit: () -> Unit,
    onReliability: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Mosque Prayer Alarm", style = MaterialTheme.typography.headlineSmall)

        if (reliability != null) {
            if (reliability.healthy) {
                Text(
                    "✅ Alarm reliability: good" + if (reliability.brand != null) " · check ${reliability.brand.brand} settings" else "",
                    Modifier.clickable(onClick = onReliability).padding(vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)),
                    modifier = Modifier.clickable(onClick = onReliability),
                ) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (!reliability.report.healthy) "Your phone blocked or delayed an alarm. Fix it so prayers ring on time."
                            else "Alarms may not ring reliably on this phone.",
                            Modifier.weight(1f), color = Color(0xFFB71C1C),
                        )
                        OutlinedButton(onClick = onReliability) { Text("Fix") }
                    }
                }
            }
        }

        if (rules == null) {
            Text(
                "Scan your mosque's prayer clock and the app will set an alarm for each jamaat time.",
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
            val soonest = nextRings.values.minByOrNull { it.at }
            rules.forEach { r ->
                val next = nextRings[r.prayer]
                val isNext = next != null && next == soonest
                Card(
                    colors = if (isNext) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    else CardDefaults.cardColors(),
                ) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.prayer.arabic, fontSize = 20.sp)
                            Text(
                                r.prayer.english + (if (r.prayer in prayedToday) " · ✅ prayed" else ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatWithAmPm(r.prayer, r.time), fontSize = 22.sp)
                            Text(
                                when {
                                    !r.enabled -> "Off"
                                    next == null -> ""
                                    next.snoozed -> "Snoozed until ${next.at.format(DateTimeFormatter.ofPattern("h:mm a"))}"
                                    else -> "Rings ${next.at.format(fmt)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            scannedAtMillis?.let {
                val days = ((System.currentTimeMillis() - it) / 86_400_000L).toInt()
                Text(
                    "Last scanned ${if (days == 0) "today" else "$days days ago"}. Mosques change times with the seasons; rescan when the clock changes.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) { Text("Edit times & alarm settings") }
        }

        Button(onClick = onScan, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(if (rules == null) "Scan mosque clock" else "Rescan clock", fontSize = 18.sp)
        }
    }
}
