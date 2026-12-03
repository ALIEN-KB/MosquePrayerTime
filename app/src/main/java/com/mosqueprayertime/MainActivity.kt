package com.mosqueprayertime

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.mosqueprayertime.alarm.AlarmCoordinator
import com.mosqueprayertime.core.EventPlanner
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.data.AlarmSettings
import com.mosqueprayertime.reliability.ReliabilityChecker
import com.mosqueprayertime.scan.decodeForScan
import com.mosqueprayertime.scanner.ClockScanner
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import com.mosqueprayertime.ui.HomeScreen
import com.mosqueprayertime.ui.ReliabilityScreen
import com.mosqueprayertime.ui.ReviewScreen
import com.mosqueprayertime.ui.ScanScreen
import com.mosqueprayertime.ui.rememberReliability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

private sealed interface Screen {
    data object Home : Screen
    data object Scan : Screen
    data object Busy : Screen
    data object Reliability : Screen
    data class Review(val rules: List<PrayerRule>, val agreement: List<Double>?, val highlighted: Int?) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF81C784))
            else lightColorScheme(primary = Color(0xFF2E7D32))
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

@Composable
private fun App() {
    val context = LocalContext.current
    val c = remember { context.container }
    val scope = rememberCoroutineScope()

    // One-time import of MVP data, then make sure the registered alarms match the plan.
    LaunchedEffect(Unit) {
        c.prayers.migrateLegacy(context, c.settings)
        AlarmCoordinator.rescheduleAll(context)
    }

    val rules by c.prayers.activeRulesFlow.collectAsState(initial = null)
    val mosque by c.prayers.activeMosqueFlow.collectAsState(initial = null)
    val settings by c.settings.flow.collectAsState(initial = AlarmSettings())
    val prayedToday by remember { c.prayers.logsFor(LocalDate.now()).map { logs -> logs.map { it.prayer }.toSet() } }
        .collectAsState(initial = emptySet())
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    val reliability = rememberReliability()

    fun defaults(): List<PrayerRule> = rules ?: listOf("5:00", "1:30", "4:30", "5:45", "7:30", "1:30").mapIndexed { i, t ->
        PrayerRule(Prayer.entries[i], t.split(":").let { ClockTime(it[0].toInt(), it[1].toInt()) })
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        screen = Screen.Busy
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                context.contentResolver.decodeForScan(uri)?.let { ClockScanner().scan(it) }
            }
            val times = result?.times
            screen = if (times != null) {
                Screen.Review(
                    defaults().mapIndexed { i, r -> r.copy(time = times[i]) },
                    agreement = List(times.size) { 0.7 }, // single photo: ask the user to check every row
                    highlighted = result.highlighted,
                )
            } else {
                Toast.makeText(context, "Couldn't read all six times from that photo. Try the live scanner or enter them.", Toast.LENGTH_LONG).show()
                Screen.Scan
            }
        }
    }

    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(
                rules = rules,
                nextRings = rules?.let { EventPlanner.nextRings(LocalDateTime.now(), it) } ?: emptyMap(),
                prayedToday = prayedToday,
                scannedAtMillis = mosque?.lastScannedAt,
                reliability = reliability,
                onScan = { screen = Screen.Scan },
                onEdit = { screen = Screen.Review(defaults(), null, null) },
                onReliability = { screen = Screen.Reliability },
            )
            Screen.Scan -> ScanScreen(
                onScanned = { cons ->
                    screen = Screen.Review(
                        defaults().mapIndexed { i, r -> r.copy(time = cons.times[i]) },
                        agreement = cons.agreement,
                        highlighted = cons.highlighted,
                    )
                },
                onPickPhoto = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onManual = { screen = Screen.Review(defaults(), null, null) },
                onBack = { screen = Screen.Home },
            )
            Screen.Busy -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            Screen.Reliability -> ReliabilityScreen(onBack = { screen = Screen.Home })
            is Screen.Review -> ReviewScreen(
                initial = s.rules,
                initialSettings = settings,
                agreement = s.agreement,
                highlighted = s.highlighted,
                onSave = { newRules, newSettings ->
                    scope.launch {
                        c.prayers.saveRules(newRules)
                        c.settings.save(newSettings)
                        AlarmCoordinator.rescheduleAll(context)
                        Toast.makeText(context, "Alarms set", Toast.LENGTH_SHORT).show()
                        // First time on a phone that may block alarms: show the fixes right away.
                        val ok = ReliabilityChecker.checks(context).all { it.ok }
                        screen = if (ok) Screen.Home else Screen.Reliability
                    }
                },
                onRescan = { screen = Screen.Scan },
            )
        }
    }
}
