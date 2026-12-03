package com.mosqueprayertime.ui

import android.widget.Toast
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mosqueprayertime.alarm.Tones
import com.mosqueprayertime.core.ToneRef
import com.mosqueprayertime.core.label
import com.mosqueprayertime.scanner.Prayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Choose a tone for all prayers ([prayer] = null) or one prayer. A null selection for one
 * prayer means "same as all prayers". Tapping a tone previews it.
 */
@Composable
fun TonePickerScreen(
    prayer: Prayer?,
    current: ToneRef?,
    onSave: (ToneRef?) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val previewer = remember { Tones.Previewer(context) }
    DisposableEffect(Unit) { onDispose { previewer.stop() } }
    var selected by remember { mutableStateOf(current) }
    var imported by remember { mutableStateOf(current as? ToneRef.UserFile) }
    val phoneSounds by produceState(emptyList<ToneRef.System>()) { value = withContext(Dispatchers.IO) { Tones.phoneSounds(context) } }

    fun choose(t: ToneRef?) {
        selected = t
        if (t == null) previewer.stop() else previewer.play(t)
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val tone = Tones.import(context, uri)
            if (tone == null) {
                Toast.makeText(context, "That file can't be played (or is over 20 MB).", Toast.LENGTH_LONG).show()
            } else {
                imported = tone
                choose(tone)
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(if (prayer == null) "Alarm sound for all prayers" else "Alarm sound for ${prayer.english}", style = MaterialTheme.typography.headlineSmall)
        Text("Tap a sound to hear it.", style = MaterialTheme.typography.bodyMedium)

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            if (prayer != null) Option("Same as all prayers", selected == null) { choose(null) }
            Option(ToneRef.Default.label(), selected == ToneRef.Default) { choose(ToneRef.Default) }

            Heading("Built in")
            ToneRef.builtIns.forEach { (t, label) -> Option(label, selected == t) { choose(t) } }

            Heading("Your file (e.g. an Adhan recording)")
            imported?.let { t -> Option(t.label(), selected == t) { choose(t) } }
            OutlinedButton(onClick = { pickFile.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Choose an audio file…")
            }
            Text("The file is copied into the app, so it keeps working if you move or delete the original.", style = MaterialTheme.typography.bodySmall)

            Heading("Phone sounds")
            if (phoneSounds.isEmpty()) Text("Loading…", style = MaterialTheme.typography.bodySmall)
            phoneSounds.forEach { t -> Option(t.title, selected == t) { choose(t) } }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { previewer.stop(); onBack() }, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(onClick = { previewer.stop(); onSave(selected) }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Save") }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Option(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge)
    }
}
