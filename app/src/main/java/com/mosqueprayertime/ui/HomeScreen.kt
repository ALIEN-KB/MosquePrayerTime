package com.mosqueprayertime.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mosqueprayertime.alarm.AlarmScheduler
import com.mosqueprayertime.scanner.Prayer
import com.mosqueprayertime.scanner.PrayerAlarm
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    alarms: List<PrayerAlarm>?,
    nextTriggers: Map<Prayer, LocalDateTime>,
    scannedAtMillis: Long,
    onScan: () -> Unit,
    onEdit: () -> Unit,
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Mosque Prayer Alarm", style = MaterialTheme.typography.headlineSmall)

        // Permission warnings (re-evaluated when `refresh` changes).
        refresh.let { }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Warning("Allow notifications so alarms can ring.", "Allow") {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (!AlarmScheduler.canScheduleExact(context) && Build.VERSION.SDK_INT >= 31) {
            Warning("Allow exact alarms so prayers ring on time.", "Open settings") {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
            }
        }
        if (Build.VERSION.SDK_INT >= 34 && !context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
            Warning("Allow full-screen alarms to show over the lock screen.", "Open settings") {
                context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")))
            }
        }

        if (alarms == null) {
            Text(
                "Scan your mosque's prayer clock and the app will set an alarm for each jamaat time.",
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
            alarms.forEach { a ->
                Card {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.prayer.arabic, fontSize = 20.sp)
                            Text(a.prayer.english, style = MaterialTheme.typography.bodySmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatWithAmPm(a.prayer, a.time), fontSize = 22.sp)
                            Text(
                                if (!a.enabled) "Off" else nextTriggers[a.prayer]?.let { "Rings ${it.format(fmt)}" } ?: "",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            val days = ((System.currentTimeMillis() - scannedAtMillis) / 86_400_000L).toInt()
            Text(
                "Last scanned ${if (days == 0) "today" else "$days days ago"}. Mosques change times with the seasons — rescan when the clock changes.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) { Text("Edit times") }
        }

        Button(onClick = onScan, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(if (alarms == null) "Scan mosque clock" else "Rescan clock", fontSize = 18.sp)
        }
    }
}

@Composable
private fun Warning(text: String, action: String, onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), color = Color(0xFF5D4037))
            OutlinedButton(onClick = onClick) { Text(action) }
        }
    }
}
