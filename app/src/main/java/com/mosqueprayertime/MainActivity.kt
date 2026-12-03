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
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.core.RuleValidator
import com.mosqueprayertime.data.AlarmSettings
import com.mosqueprayertime.data.CalcSettings
import com.mosqueprayertime.reliability.ReliabilityChecker
import com.mosqueprayertime.scan.decodeForScan
import com.mosqueprayertime.scanner.ClockScanner
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import com.mosqueprayertime.ui.HomeScreen
import com.mosqueprayertime.ui.LocationScreen
import com.mosqueprayertime.ui.Place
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
import java.time.ZoneId

private sealed interface Screen {
    data object Home : Screen
    data object Scan : Screen
    data object Busy : Screen
    data object Reliability : Screen
    /** [returnTo] is the Review being edited, so its times survive the detour. */
    data class Location(val returnTo: Review?) : Screen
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
    val calc by c.settings.calcFlow.collectAsState(initial = CalcSettings())
    val calculator by remember { c.prayers.calculatorFlow(c.settings) }.collectAsState(initial = null)
    val prayedToday by remember { c.prayers.logsFor(LocalDate.now()).map { logs -> logs.map { it.prayer }.toSet() } }
        .collectAsState(initial = emptySet())
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    val reliability = rememberReliability()

    // Rules as they apply today (FOLLOW rules show today's time), for editing and scanning over.
    // A first setup with a location makes Maghrib follow sunset.
    fun defaults(): List<PrayerRule> =
        rules?.map { RuleValidator.onDate(it, LocalDate.now(), calculator) }
            ?: listOf("5:00", "1:30", "4:30", "5:45", "7:30", "1:30").mapIndexed { i, t ->
                val p = Prayer.entries[i]
                PrayerRule(
                    p, t.split(":").let { ClockTime(it[0].toInt(), it[1].toInt()) },
                    mode = if (p == Prayer.MAGHRIB && calculator != null) RuleMode.FOLLOW_CALCULATED else RuleMode.FIXED,
                )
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

    BackHandler(enabled = screen != Screen.Home) { screen = (screen as? Screen.Location)?.returnTo ?: Screen.Home }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(
                rules = rules,
                nextRings = rules?.let { EventPlanner.nextRings(LocalDateTime.now(), it, astronomy = calculator) } ?: emptyMap(),
                prayedToday = prayedToday,
                scannedAtMillis = mosque?.lastScannedAt,
                reliability = reliability,
                astronomy = calculator,
                placeName = mosque?.placeName,
                calc = calc,
                drift = calculator?.let { a -> rules?.let { RuleValidator.drift(it, LocalDate.now(), a) } }.orEmpty(),
                onScan = { screen = Screen.Scan },
                onEdit = { screen = Screen.Review(defaults(), null, null) },
                onReliability = { screen = Screen.Reliability },
                onLocation = { screen = Screen.Location(returnTo = null) },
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
            is Screen.Location -> LocationScreen(
                initialPlace = mosque?.let { m ->
                    if (m.latitude == null || m.longitude == null) null
                    else Place(m.placeName ?: "My mosque", m.latitude, m.longitude, runCatching { ZoneId.of(m.timeZone) }.getOrDefault(ZoneId.systemDefault()))
                },
                initialCalc = calc,
                onSave = { place, newCalc ->
                    scope.launch {
                        val hadLocation = calculator != null
                        c.prayers.setLocation(place.latitude, place.longitude, place.zone, place.name)
                        c.settings.saveCalc(newCalc)
                        AlarmCoordinator.rescheduleAll(context)
                        screen = s.returnTo?.let { review ->
                            // Location set during first setup: Maghrib now follows sunset by default.
                            if (hadLocation) review
                            else review.copy(rules = review.rules.map {
                                if (it.prayer == Prayer.MAGHRIB) it.copy(mode = RuleMode.FOLLOW_CALCULATED) else it
                            })
                        } ?: Screen.Home
                    }
                },
                onBack = { screen = s.returnTo ?: Screen.Home },
            )
            is Screen.Review -> ReviewScreen(
                initial = s.rules,
                initialSettings = settings,
                agreement = s.agreement,
                highlighted = s.highlighted,
                astronomy = calculator,
                placeName = mosque?.placeName,
                calc = calc,
                onSave = { newRules, newSettings ->
                    scope.launch {
                        // FOLLOW rules store their offset from today's calculated time.
                        c.prayers.saveRules(newRules.map { RuleValidator.anchor(it, LocalDate.now(), calculator) })
                        c.settings.save(newSettings)
                        AlarmCoordinator.rescheduleAll(context)
                        Toast.makeText(context, "Alarms set", Toast.LENGTH_SHORT).show()
                        // First time on a phone that may block alarms: show the fixes right away.
                        val ok = ReliabilityChecker.checks(context).all { it.ok }
                        screen = if (ok) Screen.Home else Screen.Reliability
                    }
                },
                onRescan = { screen = Screen.Scan },
                onSetLocation = { edited -> screen = Screen.Location(returnTo = s.copy(rules = edited)) },
            )
        }
    }
}
