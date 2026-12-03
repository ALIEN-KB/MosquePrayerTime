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
import com.mosqueprayertime.core.Astronomy
import com.mosqueprayertime.core.DriftIssue
import com.mosqueprayertime.core.PrayerRing
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.core.RuleValidator
import com.mosqueprayertime.data.CalcSettings
import com.mosqueprayertime.reliability.ReliabilityState
import com.mosqueprayertime.scanner.Prayer
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    rules: List<PrayerRule>?,
    nextRings: Map<Prayer, PrayerRing>,
    prayedToday: Set<Prayer>,
    scannedAtMillis: Long?,
    reliability: ReliabilityState?,
    astronomy: Astronomy?,
    placeName: String?,
    calc: CalcSettings,
    drift: List<DriftIssue>,
    onScan: () -> Unit,
    onEdit: () -> Unit,
    onReliability: () -> Unit,
    onLocation: () -> Unit,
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

        if (drift.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("Your mosque has probably changed its times", style = MaterialTheme.typography.titleSmall, color = Color(0xFFE65100))
                    Text(driftMessage(drift) + " Rescan the clock to keep your alarms right.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onScan, modifier = Modifier.padding(top = 6.dp)) { Text("Rescan now") }
                }
            }
        }

        if (astronomy == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.clickable(onClick = onLocation),
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Set your location so Maghrib follows sunset and you're warned when your mosque's times change.",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = onLocation) { Text("Set") }
                }
            }
        } else {
            LocationLine(placeName, calc, onLocation)
        }

        if (rules == null) {
            Text(
                "Scan your mosque's prayer clock and the app will set an alarm for each jamaat time.",
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
            val soonest = nextRings.values.minByOrNull { it.at }
            val today = LocalDate.now()
            rules.forEach { r ->
                val resolved = RuleValidator.resolve(r, today, astronomy)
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
                                r.prayer.english +
                                    (if (r.mode == RuleMode.FOLLOW_CALCULATED && astronomy != null) " · follows ${r.prayer.calculatedReference()}" else "") +
                                    (if (resolved.adjusted) " · moved into prayer time" else "") +
                                    (if (r.prayer in prayedToday) " · ✅ prayed" else ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(resolved.time.formatted(), fontSize = 22.sp)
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
