package com.mosqueprayertime.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mosqueprayertime.core.AsrMadhab
import com.mosqueprayertime.core.CalcMethod
import com.mosqueprayertime.core.Cities
import com.mosqueprayertime.core.PrayerCalculator
import com.mosqueprayertime.data.CalcSettings
import com.mosqueprayertime.location.LocationFinder
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Where the mosque is. Only coordinates and a label are kept, on the phone. */
data class Place(val name: String, val latitude: Double, val longitude: Double, val zone: ZoneId)

@Composable
fun LocationScreen(
    initialPlace: Place?,
    initialCalc: CalcSettings,
    onSave: (Place, CalcSettings) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var place by remember { mutableStateOf(initialPlace) }
    var calc by remember { mutableStateOf(initialCalc) }
    var query by remember { mutableStateOf("") }
    var locating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun locate() {
        locating = true; error = null
        scope.launch {
            val fix = LocationFinder.find(context)
            locating = false
            if (fix == null) {
                error = "Couldn't get your location. Turn on Location in quick settings, or pick your city below."
            } else {
                val near = Cities.nearest(fix.latitude, fix.longitude)
                place = Place(near?.let { "Near ${it.name}" } ?: "Current location", fix.latitude, fix.longitude, ZoneId.systemDefault())
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) locate()
        else error = "Location permission was not given. Pick your city below instead."
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Location & calculation", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Used on this phone only, to calculate sunset and prayer start times so Maghrib follows sunset " +
                "and you're warned when your mosque's times change. It is never sent anywhere.",
            style = MaterialTheme.typography.bodyMedium,
        )

        Button(
            onClick = { if (LocationFinder.hasPermission(context)) locate() else permission.launch(LocationFinder.permissions) },
            enabled = !locating,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (locating) CircularProgressIndicator(Modifier.height(20.dp)) else Text("📍 Use my current location")
        }
        error?.let { Text(it, color = Color(0xFFE65100), style = MaterialTheme.typography.bodyMedium) }

        place?.let { p ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Text("%.3f, %.3f · %s".format(p.latitude, p.longitude, p.zone.id), style = MaterialTheme.typography.bodySmall)
                    TodayPreview(p, calc)
                }
            }
        }

        Text("Or choose your city", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Search city") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        if (query.isNotBlank()) {
            val matches = Cities.search(query).take(8)
            if (matches.isEmpty()) Text("No match. Use your current location instead.", style = MaterialTheme.typography.bodySmall)
            matches.forEach { city ->
                Text(
                    "${city.name}, ${city.country}",
                    Modifier.fillMaxWidth().clickable {
                        place = Place(city.name, city.latitude, city.longitude, city.zone)
                        calc = calc.copy(method = city.suggestedMethod)
                        query = ""
                    }.padding(vertical = 10.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                HorizontalDivider()
            }
        }

        Text("Calculation method", style = MaterialTheme.typography.titleSmall)
        CalcMethod.entries.forEach { m ->
            Choice(m.label, calc.method == m) { calc = calc.copy(method = m) }
        }
        Text("Asr", style = MaterialTheme.typography.titleSmall)
        AsrMadhab.entries.forEach { m ->
            Choice(m.label, calc.madhab == m) { calc = calc.copy(madhab = m) }
        }
        Text(
            "Most mosques in Pakistan and India use Karachi with Hanafi Asr. If your mosque's Asr is about an hour " +
                "earlier than the Hanafi time, choose Shafi.",
            style = MaterialTheme.typography.bodySmall,
        )

        Button(
            onClick = { place?.let { onSave(it, calc) } },
            enabled = place != null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Save") }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun TodayPreview(p: Place, calc: CalcSettings) {
    val day = remember(p, calc) {
        PrayerCalculator(p.latitude, p.longitude, p.zone, calc.method, calc.madhab).on(LocalDate.now(p.zone))
    }
    Text(
        "Today: Fajr starts ${day.fajr.formatted()} · Sunrise ${day.sunrise.formatted()} · Zuhr ${day.dhuhr.formatted()} · " +
            "Asr ${day.asr.formatted()} · Sunset ${day.sunset.formatted()} · Isha ${day.isha.formatted()}",
        Modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.bodySmall,
    )
}

/** Small "📍 Lahore · Karachi, Hanafi Asr  Change" line used on Home and Review. */
@Composable
fun LocationLine(placeName: String?, calc: CalcSettings, onChange: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "📍 ${placeName ?: "Location set"} · ${calc.method.name.lowercase().replaceFirstChar { it.uppercase() }.replace('_', ' ')}, " +
                "${calc.madhab.name.lowercase().replaceFirstChar { it.uppercase() }} Asr",
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = onChange) { Text("Change") }
    }
}
