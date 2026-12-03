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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.mosqueprayertime.alarm.CheckIns
import com.mosqueprayertime.alarm.Tones
import com.mosqueprayertime.content.Verses
import com.mosqueprayertime.core.EventPlanner
import com.mosqueprayertime.core.LogSource
import com.mosqueprayertime.core.PrayerRule
import com.mosqueprayertime.core.PrayerStatus
import com.mosqueprayertime.core.RuleMode
import com.mosqueprayertime.core.RuleValidator
import com.mosqueprayertime.core.ToneRef
import com.mosqueprayertime.data.AlarmSettings
import com.mosqueprayertime.data.CalcSettings
import com.mosqueprayertime.data.VerseLanguage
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
import com.mosqueprayertime.ui.SettingsScreen
import com.mosqueprayertime.ui.StatsScreen
import com.mosqueprayertime.ui.TonePickerScreen
import com.mosqueprayertime.ui.rememberReliability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private sealed interface Screen {
    /** Top-level tabs show the bottom navigation bar. */
    sealed interface Tab : Screen
    data object Home : Tab
    data object Stats : Tab
    data object Settings : Tab

    data object Scan : Screen
    data object Busy : Screen
    data class Reliability(val returnTo: Screen) : Screen
    /** [returnTo] may be a Review being edited, so its times survive the detour. */
    data class Location(val returnTo: Screen) : Screen
    data class Tone(val prayer: Prayer?) : Screen
    data class Review(val rules: List<PrayerRule>, val agreement: List<Double>?, val highlighted: Int?) : Screen
}

private fun Screen.back(): Screen = when (this) {
    is Screen.Location -> returnTo
    is Screen.Reliability -> returnTo
    is Screen.Tone -> Screen.Settings
    else -> Screen.Home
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
    val checkIn by c.settings.checkInFlow.collectAsState(initial = 30)
    val verseLanguage by c.settings.verseLanguageFlow.collectAsState(initial = VerseLanguage.BOTH)
    val calculator by remember { c.prayers.calculatorFlow(c.settings) }.collectAsState(initial = null)
    val todayLogs by remember { c.prayers.logsFor(LocalDate.now()) }.collectAsState(initial = emptyList())
    val qaza by c.prayers.qazaFlow.collectAsState(initial = emptyMap())
    val firstLogDate by c.prayers.firstLogDateFlow.collectAsState(initial = null)
    val verses = remember { runCatching { Verses.load(context) }.getOrNull() }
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

    fun mark(date: LocalDate, prayer: Prayer, status: PrayerStatus?) {
        CheckIns.cancel(context, prayer)
        scope.launch {
            if (status == null) c.prayers.clearLog(date, prayer)
            else c.prayers.logPrayer(date, prayer, status, LogSource.MANUAL)
        }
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

    BackHandler(enabled = screen != Screen.Home) { screen = screen.back() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.weight(1f)) {
            when (val s = screen) {
                Screen.Home -> HomeScreen(
                    rules = rules,
                    nextRings = rules?.let { EventPlanner.nextRings(LocalDateTime.now(), it, astronomy = calculator) } ?: emptyMap(),
                    todayLog = todayLogs.associate { it.prayer to it.status },
                    scannedAtMillis = mosque?.lastScannedAt,
                    reliability = reliability,
                    astronomy = calculator,
                    placeName = mosque?.placeName,
                    calc = calc,
                    drift = calculator?.let { a -> rules?.let { RuleValidator.drift(it, LocalDate.now(), a) } }.orEmpty(),
                    verse = verses?.forDate(LocalDate.now()),
                    verseLanguage = verseLanguage,
                    onScan = { screen = Screen.Scan },
                    onEdit = { screen = Screen.Review(defaults(), null, null) },
                    onReliability = { screen = Screen.Reliability(Screen.Home) },
                    onLocation = { screen = Screen.Location(Screen.Home) },
                    onMark = { p, st -> mark(LocalDate.now(), p, st) },
                )
                Screen.Stats -> StatsScreen(
                    rules = rules,
                    logsBetween = c.prayers::logsBetween,
                    firstLogDate = firstLogDate,
                    qaza = qaza,
                    onMark = ::mark,
                    onQaza = { p, d -> scope.launch { c.prayers.adjustQaza(p, d) } },
                )
                Screen.Settings -> SettingsScreen(
                    alarm = settings,
                    rules = rules,
                    checkInMinutes = checkIn,
                    verseLanguage = verseLanguage,
                    verseAttribution = verses?.attribution.orEmpty(),
                    onAlarm = { scope.launch { c.settings.save(it) } },
                    onCheckIn = { scope.launch { c.settings.setCheckIn(it); AlarmCoordinator.rescheduleAll(context) } },
                    onVerseLanguage = { scope.launch { c.settings.setVerseLanguage(it) } },
                    onTone = { screen = Screen.Tone(it) },
                    onLocation = { screen = Screen.Location(Screen.Settings) },
                    onReliability = { screen = Screen.Reliability(Screen.Settings) },
                )
                is Screen.Tone -> TonePickerScreen(
                    prayer = s.prayer,
                    current = if (s.prayer == null) ToneRef.parse(settings.defaultTone)
                    else rules?.firstOrNull { it.prayer == s.prayer }?.tone?.let(ToneRef::parse),
                    onSave = { tone ->
                        scope.launch {
                            if (s.prayer == null) c.settings.save(settings.copy(defaultTone = tone?.serialize()))
                            else c.prayers.setTone(s.prayer, tone?.serialize())
                            deleteUnusedToneFiles(context)
                            screen = Screen.Settings
                        }
                    },
                    onBack = { screen = Screen.Settings },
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
                is Screen.Reliability -> ReliabilityScreen(onBack = { screen = s.returnTo })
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
                            val back = s.returnTo
                            // Location set during first setup: Maghrib now follows sunset by default.
                            screen = if (back is Screen.Review && !hadLocation) {
                                back.copy(rules = back.rules.map {
                                    if (it.prayer == Prayer.MAGHRIB) it.copy(mode = RuleMode.FOLLOW_CALCULATED) else it
                                })
                            } else back
                        }
                    },
                    onBack = { screen = s.returnTo },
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
                            screen = if (ok) Screen.Home else Screen.Reliability(Screen.Home)
                        }
                    },
                    onRescan = { screen = Screen.Scan },
                    onSetLocation = { edited -> screen = Screen.Location(returnTo = s.copy(rules = edited)) },
                )
            }
        }
        if (screen is Screen.Tab) {
            NavigationBar {
                listOf(Screen.Home to ("🕌" to "Home"), Screen.Stats to ("📊" to "Stats"), Screen.Settings to ("⚙️" to "Settings"))
                    .forEach { (tab, iconLabel) ->
                        NavigationBarItem(
                            selected = screen == tab,
                            onClick = { screen = tab },
                            icon = { Text(iconLabel.first) },
                            label = { Text(iconLabel.second) },
                        )
                    }
            }
        }
    }
}

/** Removes imported tone files that no prayer or the default setting uses any more. */
private suspend fun deleteUnusedToneFiles(context: android.content.Context) = withContext(Dispatchers.IO) {
    val c = context.container
    val used = (c.prayers.activeRules().map { it.tone } + c.settings.current().defaultTone)
        .mapNotNull { (ToneRef.parse(it) as? ToneRef.UserFile)?.fileName }.toSet()
    Tones.dir(context).listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
}
