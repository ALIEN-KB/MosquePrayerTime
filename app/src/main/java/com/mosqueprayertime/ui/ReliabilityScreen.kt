package com.mosqueprayertime.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mosqueprayertime.alarm.AlarmCoordinator
import com.mosqueprayertime.reliability.CheckId
import com.mosqueprayertime.reliability.ReliabilityChecker
import com.mosqueprayertime.reliability.ReliabilityState
import com.mosqueprayertime.data.toLocalDateTime
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

/** Re-evaluates reliability every time the screen resumes (e.g. back from system settings). */
@Composable
fun rememberReliability(): ReliabilityState? {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val state by produceState<ReliabilityState?>(null, tick) { value = ReliabilityChecker.evaluate(context) }
    return state
}

@Composable
fun ReliabilityScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberReliability()
    var testAt by remember { mutableStateOf<Long?>(null) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) ReliabilityChecker.fix(context, CheckId.NOTIFICATIONS)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Make alarms reliable", style = MaterialTheme.typography.headlineSmall)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))) {
            Text(
                "Some phones (Xiaomi, Oppo, Vivo, Realme, Infinix, Tecno…) stop alarms to save battery. " +
                    "Fix every item below so prayer alarms always ring.",
                Modifier.padding(12.dp), color = Color(0xFF5D4037),
            )
        }
        if (state == null) return@Column

        state.checks.forEach { check ->
            Card {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (check.ok) "✅" else "❌", fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(check.title, style = MaterialTheme.typography.titleSmall)
                        Text(check.why, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!check.ok) {
                        OutlinedButton(onClick = {
                            if (check.id == CheckId.NOTIFICATIONS && Build.VERSION.SDK_INT >= 33) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                ReliabilityChecker.fix(context, check.id)
                            }
                        }) { Text("Fix") }
                    }
                }
            }
        }

        state.brand?.let { guide ->
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Your phone: ${guide.brand}", style = MaterialTheme.typography.titleSmall)
                    Text("This brand has extra settings the app can't check. Please do these steps:", style = MaterialTheme.typography.bodySmall)
                    guide.steps.forEachIndexed { i, step -> Text("${i + 1}. $step") }
                    OutlinedButton(onClick = {
                        if (!guide.open(context)) Toast.makeText(context, "Open these settings manually", Toast.LENGTH_LONG).show()
                    }) { Text("Open ${guide.brand} settings") }
                }
            }
        }

        val report = state.report
        if (!report.healthy) {
            val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Recent alarm problems", style = MaterialTheme.typography.titleSmall, color = Color(0xFFB71C1C))
                    report.missed.takeLast(3).forEach {
                        Text("Did not ring: ${it.scheduledAtMillis.toLocalDateTime().format(fmt)}", color = Color(0xFF5D4037))
                    }
                    report.late.takeLast(3).forEach {
                        val mins = ((it.firedAtMillis ?: 0) - it.scheduledAtMillis) / 60_000
                        Text("Rang $mins min late: ${it.scheduledAtMillis.toLocalDateTime().format(fmt)}", color = Color(0xFF5D4037))
                    }
                    Text("Your phone blocked or delayed these alarms. Please complete the steps above.", style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (report.checked > 0) {
            Text("✅ Your last ${report.checked} alarms rang on time.", style = MaterialTheme.typography.bodyMedium)
        }

        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Test alarm", style = MaterialTheme.typography.titleSmall)
                Text("Rings in 1 minute. Lock your phone and wait to make sure it rings.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = {
                    scope.launch { testAt = AlarmCoordinator.scheduleTestAlarm(context) }
                }, modifier = Modifier.fillMaxWidth()) { Text("Ring a test alarm") }
                testAt?.let {
                    Text("Test alarm set for ${it.toLocalDateTime().format(DateTimeFormatter.ofPattern("h:mm:ss a"))}.")
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}
