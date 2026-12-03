package com.mosqueprayertime.alarm

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosqueprayertime.container
import com.mosqueprayertime.data.toLocalDateTime
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter

/** Full-screen alarm shown over the lock screen while [RingService] is ringing. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val ringing by RingService.ringing.collectAsState()
            val settings by container.settings.flow.collectAsState(initial = null)
            val r = ringing
            LaunchedEffect(r) { if (r == null) finish() }
            BackHandler { /* the alarm must be answered with a button */ }
            if (r != null) {
                AlarmContent(
                    request = r,
                    defaultSnooze = settings?.snoozeMinutes ?: 10,
                    onGoing = { send(RingService.ACTION_IM_GOING) },
                    onSnooze = { send(RingService.ACTION_SNOOZE, it) },
                    onDismiss = { send(RingService.ACTION_DISMISS) },
                )
            }
        }
    }

    private fun send(action: String, snoozeMinutes: Int? = null) {
        startService(RingService.action(this, action, snoozeMinutes))
        finish()
    }
}

private val Night = Color(0xFF0B1F17)
private val Emerald = Color(0xFF2E9E6A)
private val Gold = Color(0xFFD4AF6A)

@Composable
private fun AlarmContent(
    request: RingService.Request,
    defaultSnooze: Int,
    onGoing: () -> Unit,
    onSnooze: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var snooze by remember(defaultSnooze) { mutableIntStateOf(defaultSnooze) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 1f, targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "scale",
    )
    val jamaat = request.jamaatMillis.toLocalDateTime()
    val minutesToJamaat = ((request.jamaatMillis - now) / 60_000L).toInt()

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF14382A), Night, Color.Black)))
            .safeDrawingPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(220.dp).scale(pulse).border(2.dp, Gold.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (request.test) "⏰" else request.prayer?.arabic ?: "",
                color = Color.White, fontSize = 52.sp, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            if (request.test) "Test alarm" else "${request.prayer?.english} Jamaat",
            color = Gold, fontSize = 26.sp,
        )
        Text(jamaat.format(DateTimeFormatter.ofPattern("h:mm a")), color = Color.White, fontSize = 44.sp)
        Text(
            when {
                request.test -> "Alarms can ring on this phone."
                minutesToJamaat > 0 -> "Jamaat starts in $minutesToJamaat min"
                else -> "Jamaat time"
            },
            color = Color(0xFFB8C9BF), fontSize = 16.sp,
        )
        Spacer(Modifier.weight(1f))

        if (!request.test) {
            Button(
                onClick = onGoing,
                colors = ButtonDefaults.buttonColors(containerColor = Emerald),
                modifier = Modifier.fillMaxWidth().height(68.dp),
            ) { Text("🚶  I'm going", fontSize = 22.sp) }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                listOf(5, 10, 20).forEach { m ->
                    FilterChip(
                        selected = snooze == m,
                        onClick = { snooze = m },
                        label = { Text("$m min", fontSize = 16.sp) },
                        modifier = Modifier.padding(horizontal = 6.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            labelColor = Color.White,
                            selectedContainerColor = Gold,
                            selectedLabelColor = Night,
                        ),
                    )
                }
            }
            OutlinedButton(
                onClick = { onSnooze(snooze) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Remind me in $snooze min", fontSize = 18.sp, color = Color.White) }
            Spacer(Modifier.height(8.dp))
        }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(if (request.test) "Stop" else "Dismiss", color = Color(0xFFB8C9BF), fontSize = 18.sp)
        }
    }
}
