package com.mosqueprayertime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosqueprayertime.core.LogEntry
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.Stats
import com.mosqueprayertime.core.StatsCalculator
import com.mosqueprayertime.core.dailySlots
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val HEATMAP_DAYS = 35L

/**
 * Prayer record: totals, per-prayer rates, streaks, a 5-week heatmap, editing any of the last
 * few days, and the qaza (make-up prayer) counter.
 */
@Composable
fun StatsScreen(
    rules: List<PrayerRule>?,
    logsBetween: (LocalDate, LocalDate) -> Flow<List<LogEntry>>,
    firstLogDate: LocalDate?,
    qaza: Map<Prayer, Int>,
    onMark: (LocalDate, Prayer, PrayerStatus?) -> Unit,
    onQaza: (Prayer, Int) -> Unit,
) {
    val today = LocalDate.now()
    var period by remember { mutableIntStateOf(30) } // days; 0 = all time
    val from = when (period) {
        0 -> minOf(firstLogDate ?: today, today.minusDays(HEATMAP_DAYS - 1))
        else -> today.minusDays(maxOf(period.toLong(), HEATMAP_DAYS) - 1)
    }
    val logs by remember(from) { logsBetween(from, today) }.collectAsState(initial = emptyList())
    val periodStart = if (period == 0) firstLogDate ?: today else today.minusDays(period - 1L)
    val stats = remember(logs, periodStart) { StatsCalculator.compute(logs, periodStart, today) }
    val heat = remember(logs) { StatsCalculator.compute(logs, today.minusDays(HEATMAP_DAYS - 1), today) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Your prayers", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(7 to "7 days", 30 to "30 days", 0 to "All time").forEach { (d, label) ->
                FilterChip(selected = period == d, onClick = { period = d }, label = { Text(label) })
            }
        }

        if (stats.logged == 0) {
            Text(
                "Nothing recorded yet. Tap \"I'm going\" when an alarm rings, answer the \"Did you pray?\" " +
                    "notification, or mark prayers on Home. Prayers left unmarked after the next jamaat count as missed.",
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            SummaryCard(stats)
            PerPrayerCard(stats)
        }
        if (stats.insights.isNotEmpty()) {
            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    stats.insights.forEach { Text("💡 $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        HeatmapCard(heat, today)
        EditDaysCard(rules, logs, today, onMark)
        QazaCard(qaza, onQaza)
    }
}

@Composable
private fun SummaryCard(s: Stats) {
    Card {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val total = s.logged.toFloat()
            val rate = ((s.prayed + s.late) * 100 / s.logged)
            Box(Modifier.size(110.dp).semantics { contentDescription = "$rate percent prayed" }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 14.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    var start = -90f
                    for ((count, color) in listOf(s.prayed to PrayedColor, s.late to LateColor, s.missed to MissedColor)) {
                        val sweep = 360f * count / total
                        if (sweep > 0) drawArc(color, start, sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                        start += sweep
                    }
                }
                Text("$rate%", fontSize = 24.sp)
            }
            Column(Modifier.padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Legend(PrayedColor, "Prayed", s.prayed)
                Legend(LateColor, "Late", s.late)
                Legend(MissedColor, "Missed", s.missed)
                Text("🔥 Streak: ${s.currentStreak} days (best ${s.bestStreak})", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(50)))
        Text("  $label: $count", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PerPrayerCard(s: Stats) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("By prayer", style = MaterialTheme.typography.titleSmall)
            s.perPrayer.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (p.prayer == Prayer.ZUHR) "Zuhr/Jummah" else p.prayer.english, Modifier.width(100.dp), style = MaterialTheme.typography.bodyMedium)
                    Box(Modifier.weight(1f).height(12.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))) {
                        val rate = p.rate ?: 0.0
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(rate.toFloat())
                                .background(if (rate >= 0.8) PrayedColor else if (rate >= 0.5) LateColor else MissedColor, RoundedCornerShape(6.dp)),
                        )
                    }
                    Text(
                        if (p.logged == 0) "  —" else "  ${p.prayed + p.late}/${p.logged}",
                        Modifier.width(56.dp), style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeatmapCard(s: Stats, today: LocalDate) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Last 5 weeks", style = MaterialTheme.typography.titleSmall)
            val days = s.perDay.entries.toList()
            days.chunked(7).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    week.forEach { (date, count) ->
                        val color = when {
                            date == today && count < 5 -> MaterialTheme.colorScheme.surfaceVariant
                            count == 0 -> MaterialTheme.colorScheme.surfaceVariant
                            else -> PrayedColor.copy(alpha = 0.2f + 0.8f * count / 5f)
                        }
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).background(color, RoundedCornerShape(4.dp))
                                .semantics { contentDescription = "$date: $count of 5 prayed" },
                            contentAlignment = Alignment.Center,
                        ) { Text("${date.dayOfMonth}", fontSize = 10.sp) }
                    }
                }
            }
            Text("Darker = more of the five prayers prayed that day.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun EditDaysCard(rules: List<PrayerRule>?, logs: List<LogEntry>, today: LocalDate, onMark: (LocalDate, Prayer, PrayerStatus?) -> Unit) {
    var back by remember { mutableIntStateOf(0) }
    val date = today.minusDays(back.toLong())
    val jummah = rules?.any { it.prayer == Prayer.JUMMAH && it.enabled } == true
    val byKey = logs.filter { it.date == date }.associate { it.prayer to it.status }
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Correct a day", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (0..2).forEach { d ->
                    val label = when (d) { 0 -> "Today"; 1 -> "Yesterday"; else -> today.minusDays(d.toLong()).format(DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)) }
                    FilterChip(selected = back == d, onClick = { back = d }, label = { Text(label) })
                }
            }
            dailySlots(date, jummah).forEach { p ->
                val status = byKey[p]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.english, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    listOf(PrayerStatus.PRAYED to "✅", PrayerStatus.PRAYED_LATE to "🕒", PrayerStatus.MISSED to "❌").forEach { (s, icon) ->
                        FilterChip(
                            selected = status == s,
                            onClick = { onMark(date, p, if (status == s) null else s) },
                            label = { Text(icon) },
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QazaCard(qaza: Map<Prayer, Int>, onQaza: (Prayer, Int) -> Unit) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Qaza (make-up prayers)", style = MaterialTheme.typography.titleSmall)
            Text("Count the prayers you still owe; tap − each time you make one up.", style = MaterialTheme.typography.bodySmall)
            listOf(Prayer.FAJR, Prayer.ZUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA).forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.english, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    OutlinedButton(onClick = { onQaza(p, -1) }, enabled = (qaza[p] ?: 0) > 0) { Text("−") }
                    Text("${qaza[p] ?: 0}", Modifier.width(48.dp).padding(horizontal = 8.dp), fontSize = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    OutlinedButton(onClick = { onQaza(p, +1) }) { Text("+") }
                }
            }
        }
    }
}
