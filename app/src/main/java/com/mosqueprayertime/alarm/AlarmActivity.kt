package com.mosqueprayertime.alarm

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosqueprayertime.scanner.Prayer

/** Full-screen alarm shown over the lock screen when a prayer alarm rings. */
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
        val prayer = intent.getStringExtra(AlarmScheduler.EXTRA_PRAYER)
            ?.let { runCatching { Prayer.valueOf(it) }.getOrNull() } ?: Prayer.FAJR
        setContent {
            Column(
                modifier = Modifier.fillMaxSize().background(Color(0xFF0B1F0E)).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(prayer.arabic, color = Color.White, fontSize = 56.sp)
                Text(prayer.english, color = Color(0xFF9CCC65), fontSize = 28.sp)
                Spacer(Modifier.height(16.dp))
                Text("Time for jamaat", color = Color.White, fontSize = 18.sp)
                Spacer(Modifier.height(48.dp))
                Button(
                    onClick = { AlarmNotifications.dismiss(this@AlarmActivity, prayer); finish() },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text("Stop", fontSize = 22.sp) }
            }
        }
    }
}
