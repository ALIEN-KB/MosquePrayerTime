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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.mosqueprayertime.alarm.AlarmNotifications
import com.mosqueprayertime.alarm.AlarmScheduler
import com.mosqueprayertime.alarm.AlarmStore
import com.mosqueprayertime.scan.decodeForScan
import com.mosqueprayertime.scanner.ClockScanner
import com.mosqueprayertime.scanner.ClockTime
import com.mosqueprayertime.scanner.Prayer
import com.mosqueprayertime.scanner.PrayerAlarm
import com.mosqueprayertime.ui.HomeScreen
import com.mosqueprayertime.ui.ReviewScreen
import com.mosqueprayertime.ui.ScanScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Screen {
    data object Home : Screen
    data object Scan : Screen
    data object Busy : Screen
    data class Review(val alarms: List<PrayerAlarm>, val agreement: List<Double>?, val highlighted: Int?) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmNotifications.ensureChannel(this)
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
    val store = remember { AlarmStore(context) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(store.load()) }
    var triggers by remember { mutableStateOf(AlarmScheduler.scheduleAll(context)) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }

    fun defaults(): List<PrayerAlarm> = saved ?: listOf("5:00", "1:30", "4:30", "5:45", "7:30", "1:30").mapIndexed { i, t ->
        PrayerAlarm(Prayer.entries[i], t.split(":").let { ClockTime(it[0].toInt(), it[1].toInt()) })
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
                    defaults().mapIndexed { i, a -> a.copy(time = times[i]) },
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
                alarms = saved,
                nextTriggers = triggers,
                scannedAtMillis = store.scannedAt(),
                onScan = { screen = Screen.Scan },
                onEdit = { screen = Screen.Review(defaults(), null, null) },
            )
            Screen.Scan -> ScanScreen(
                onScanned = { c ->
                    screen = Screen.Review(
                        defaults().mapIndexed { i, a -> a.copy(time = c.times[i]) },
                        agreement = c.agreement,
                        highlighted = c.highlighted,
                    )
                },
                onPickPhoto = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onManual = { screen = Screen.Review(defaults(), null, null) },
                onBack = { screen = Screen.Home },
            )
            Screen.Busy -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            is Screen.Review -> ReviewScreen(
                initial = s.alarms,
                agreement = s.agreement,
                highlighted = s.highlighted,
                onSave = { alarms ->
                    store.save(alarms)
                    saved = alarms
                    triggers = AlarmScheduler.scheduleAll(context)
                    Toast.makeText(context, "Alarms set", Toast.LENGTH_SHORT).show()
                    screen = Screen.Home
                },
                onRescan = { screen = Screen.Scan },
            )
        }
    }
}
