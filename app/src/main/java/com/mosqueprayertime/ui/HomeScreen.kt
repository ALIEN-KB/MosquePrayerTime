package com.mosqueprayertime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosqueprayertime.content.Verse
import com.mosqueprayertime.content.Verses
import com.mosqueprayertime.core.Astronomy
import com.mosqueprayertime.core.DriftIssue
import com.mosqueprayertime.core.PrayerRing
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.core.RuleValidator
import com.mosqueprayertime.core.dailySlots
import com.mosqueprayertime.data.CalcSettings
import com.mosqueprayertime.data.VerseLanguage
import com.mosqueprayertime.reliability.ReliabilityState
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.chrono.HijrahDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val PrayedColor = Color(0xFF2E7D32)
val LateColor = Color(0xFFF9A825)
val MissedColor = Color(0xFFC62828)

@Composable
fun HomeScreen(
    rules: List<PrayerRule>?,
    nextRings: Map<Prayer, PrayerRing>,
    todayLog: Map<Prayer, PrayerStatus>,
    scannedAtMillis: Long?,
    reliability: ReliabilityState?,
    astronomy: Astronomy?,
    placeName: String?,
    calc: CalcSettings,
    drift: List<DriftIssue>,
    verse: Verse?,
    verseLanguage: VerseLanguage,
    onScan: () -> Unit,
    onEdit: () -> Unit,
    onReliability: () -> Unit,
    onLocation: () -> Unit,
    onMark: (Prayer, PrayerStatus?) -> Unit,
) {
    // Ticks every 30 s so the countdown and "next prayer" stay current.
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalDateTime.now() } }
    val today = now.toLocalDate()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text("Assalamu alaikum", style = MaterialTheme.typography.headlineSmall)
            Text(dateLine(today), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Banners(reliability, drift, astronomy, placeName, calc, onReliability, onScan, onLocation)

        if (rules == null) {
            Text(
                "Scan your mosque's prayer clock and the app will set an alarm for each jamaat time.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = onScan, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Scan mosque clock", fontSize = 18.sp) }
            verse?.let { VerseCard(it, verseLanguage) }
            return@Column
        }

        NextPrayerCard(nextRings, now)
        verse?.let { VerseCard(it, verseLanguage) }

        Text("Today", style = MaterialTheme.typography.titleMedium)
        Card {
            val byPrayer = rules.associateBy { it.prayer }
            val jummah = byPrayer[Prayer.JUMMAH]?.enabled == true
            val slots = dailySlots(today, jummah).mapNotNull { byPrayer[it] }
            slots.forEachIndexed { i, r ->
                TodayRow(r, RuleValidator.resolve(r, today, astronomy), todayLog[r.prayer], astronomy != null) { onMark(r.prayer, it) }
                if (i < slots.lastIndex) HorizontalDivider()
            }
        }
        Text("Tap a prayer to mark it prayed, late or missed.", style = MaterialTheme.typography.bodySmall)

        scannedAtMillis?.takeIf { it > 0 }?.let {
            val days = ((System.currentTimeMillis() - it) / 86_400_000L).toInt()
            Text(
                "Times last scanned ${if (days == 0) "today" else "$days days ago"}.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("Edit times") }
            Button(onClick = onScan, modifier = Modifier.weight(1f)) { Text("Rescan clock") }
        }
    }
}

private fun dateLine(today: LocalDate): String {
    val greg = today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))
    val hijri = runCatching { HijrahDate.from(today).format(DateTimeFormatter.ofPattern("d MMMM y", Locale.ENGLISH)) + " AH" }.getOrNull()
    return listOfNotNull(greg, hijri).joinToString(" · ")
}

@Composable
private fun Banners(
    reliability: ReliabilityState?,
    drift: List<DriftIssue>,
    astronomy: Astronomy?,
    placeName: String?,
    calc: CalcSettings,
    onReliability: () -> Unit,
    onScan: () -> Unit,
    onLocation: () -> Unit,
) {
    if (reliability != null && !reliability.healthy) {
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
}

@Composable
private fun NextPrayerCard(nextRings: Map<Prayer, PrayerRing>, now: LocalDateTime) {
    val next = nextRings.values.filter { it.at.isAfter(now) }.minByOrNull { it.at }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (next == null) {
                Text("No alarms are on", style = MaterialTheme.typography.titleMedium)
                return@Column
            }
            Text("Next jamaat", style = MaterialTheme.typography.labelLarge)
            Text(next.prayer.arabic, fontSize = 34.sp)
            Text(next.prayer.english, style = MaterialTheme.typography.titleMedium)
            Text(next.jamaat.toLocalTime().formatted(), fontSize = 40.sp, style = MaterialTheme.typography.displaySmall)
            Text("in " + countdown(Duration.between(now, next.jamaat)), style = MaterialTheme.typography.titleMedium)
            val note = when {
                next.snoozed -> "Snoozed until ${next.at.toLocalTime().formatted()}"
                next.at != next.jamaat -> "Alarm at ${next.at.toLocalTime().formatted()}"
                next.jamaat.toLocalDate() != now.toLocalDate() -> next.jamaat.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
                else -> null
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private fun countdown(d: Duration): String {
    val minutes = d.toMinutes().coerceAtLeast(0)
    return when {
        minutes < 1 -> "less than a minute"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}

@Composable
fun VerseCard(verse: Verse, language: VerseLanguage) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Verse of the day", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            val arabic = verse.arabic.mapIndexed { i, a -> a + " " + Verses.ayahMarker(verse.first + i) }.joinToString(" ")
            RtlText(arabic, fontSize = 24, lineHeight = 42)
            if (language == VerseLanguage.URDU || language == VerseLanguage.BOTH) {
                RtlText(verse.urdu.joinToString(" "), fontSize = 17, lineHeight = 30)
            }
            if (language == VerseLanguage.ENGLISH || language == VerseLanguage.BOTH) {
                Text(verse.english.joinToString(" "), style = MaterialTheme.typography.bodyLarge)
            }
            Text("${verse.reference} · ${verse.surahArabic}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RtlText(text: String, fontSize: Int, lineHeight: Int) {
    Box(Modifier.fillMaxWidth()) {
        Text(
            text,
            Modifier.fillMaxWidth(),
            fontSize = fontSize.sp,
            lineHeight = lineHeight.sp,
            textAlign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.End else TextAlign.Start,
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Rtl),
        )
    }
}

@Composable
private fun TodayRow(
    rule: PrayerRule,
    resolved: com.mosqueprayertime.core.ResolvedJamaat,
    status: PrayerStatus?,
    hasLocation: Boolean,
    onMark: (PrayerStatus?) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clickable { menu = true }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(rule.prayer.arabic, fontSize = 20.sp)
                val notes = listOfNotNull(
                    rule.prayer.english,
                    "follows ${rule.prayer.calculatedReference()}".takeIf { rule.mode == RuleMode.FOLLOW_CALCULATED && hasLocation },
                    "moved into prayer time".takeIf { resolved.adjusted },
                    "alarm off".takeIf { !rule.enabled },
                )
                Text(notes.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            Text(resolved.time.formatted(), fontSize = 20.sp)
            Spacer(Modifier.width(10.dp))
            StatusChip(status)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("✅ Prayed") }, onClick = { menu = false; onMark(PrayerStatus.PRAYED) })
            DropdownMenuItem(text = { Text("🕒 Prayed late") }, onClick = { menu = false; onMark(PrayerStatus.PRAYED_LATE) })
            DropdownMenuItem(text = { Text("❌ Missed") }, onClick = { menu = false; onMark(PrayerStatus.MISSED) })
            if (status != null) DropdownMenuItem(text = { Text("Clear") }, onClick = { menu = false; onMark(null) })
        }
    }
}

@Composable
fun StatusChip(status: PrayerStatus?) {
    val (label, color) = when (status) {
        PrayerStatus.PRAYED -> "Prayed" to PrayedColor
        PrayerStatus.PRAYED_LATE -> "Late" to LateColor
        PrayerStatus.MISSED -> "Missed" to MissedColor
        null -> "—" to Color.Gray
    }
    Text(
        label,
        Modifier.background(color.copy(alpha = 0.15f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        color = color, style = MaterialTheme.typography.labelMedium,
    )
}
