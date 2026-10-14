package org.openekg.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.openekg.AppSettings
import org.openekg.EcgViewModel
import org.openekg.audio.MicSource

@Composable
fun SettingsScreen(vm: EcgViewModel) {
    val s by vm.settings.collectAsState()
    fun set(f: (AppSettings) -> AppSettings) = vm.updateSettings(f(s))

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Section("Recording length")
        Chips(listOf(30, 60, 120, 300), s.durationSec, ::formatDuration) { v -> set { it.copy(durationSec = v) } }

        SwitchRow("Start automatically when the signal is good", s.autoStart) { v -> set { it.copy(autoStart = v) } }
        SwitchRow("Pause when contact is lost", s.leadOffPause) { v -> set { it.copy(leadOffPause = v) } }
        Text(
            "Recording pauses if you lift your fingers and resumes when the signal returns, keeping the saved strip continuous.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SwitchRow("Save raw microphone audio (WAV, ~5.8 MB/min)", s.saveAudio) { v -> set { it.copy(saveAudio = v) } }

        HorizontalDivider()
        Section("Filters")
        Text("Mains notch", style = MaterialTheme.typography.bodyMedium)
        Chips(listOf(60, 50, 0), s.mainsHz, { if (it == 0) "Off" else "$it Hz" }) { v -> set { it.copy(mainsHz = v) } }
        SwitchRow("Enhanced filter (40 Hz low-pass)", s.lowpassHz > 0) { v -> set { it.copy(lowpassHz = if (v) 40.0 else 0.0) } }
        Text(
            "Saved recordings always contain both the raw and the filtered signal.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()
        Section("Decoder")
        Text("Polarity", style = MaterialTheme.typography.bodyMedium)
        val polAuto = "Auto (R up)"
        val polAsRecorded = "As recorded"
        val polInverted = "Inverted"
        val polSel = when {
            s.autoPolarity -> polAuto
            s.invert -> polInverted
            else -> polAsRecorded
        }
        Chips(listOf(polAuto, polAsRecorded, polInverted), polSel, { it }) { v ->
            set { it.copy(autoPolarity = v == polAuto, invert = v == polInverted) }
        }
        Text(
            when (polSel) {
                polAuto -> "Flips the signal so R waves point up, however you hold the device."
                polAsRecorded -> "Keeps the orientation as recorded, like the Kardia app; flipping the device flips the trace."
                else -> "Always inverts the demodulated signal."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("Microphone source", style = MaterialTheme.typography.bodyMedium)
        Column {
            MicSource.entries.forEach { src ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = s.micSource == src, onClick = { set { it.copy(micSource = src) } }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.micSource == src, onClick = null)
                    Text(src.label, Modifier.padding(start = 8.dp, top = 10.dp, bottom = 10.dp))
                }
            }
        }
        NumberField("Carrier frequency (Hz)", s.carrierHz) { v -> if (v in 15_000.0..23_500.0) set { it.copy(carrierHz = v) } }
        NumberField("Deviation (Hz per mV)", s.hzPerMv) { v -> if (v in 10.0..2_000.0) set { it.copy(hzPerMv = v) } }

        HorizontalDivider()
        Section("Rhythm analysis")
        Text("Experimental labels (not a diagnosis). Thresholds below are tunable.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NumberField("Bradycardia below (bpm)", s.bradyBpm.toDouble()) { v -> if (v in 30.0..90.0) set { it.copy(bradyBpm = v.toInt()) } }
        NumberField("Tachycardia above (bpm)", s.tachyBpm.toDouble()) { v -> if (v in 90.0..220.0) set { it.copy(tachyBpm = v.toInt()) } }
        Text("Possible-AFib sensitivity", style = MaterialTheme.typography.bodyMedium)
        Chips(listOf("Off", "Conservative", "Balanced", "Sensitive"), s.afibSensitivity, { it }) { v -> set { it.copy(afibSensitivity = v) } }
        Text(
            when (s.afibSensitivity) {
                "Off" -> "No AFib flag; only rate-based labels."
                "Balanced" -> "Flags irregular rhythm more readily (more false positives)."
                "Sensitive" -> "Most eager to flag irregular rhythm (most false positives)."
                else -> "Default: flags only clearly irregular rhythms."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()
        Section("Questionnaire")
        SwitchRow("Ask after each recording", s.questionnaireEnabled) { v -> set { it.copy(questionnaireEnabled = v) } }
        Row(Modifier.fillMaxWidth().selectable(selected = false, onClick = { vm.navigate(org.openekg.Screen.Lists) }).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Edit tags & questions", Modifier.weight(1f))
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        HorizontalDivider()
        Section("Reminders")
        val ctx = LocalContext.current
        val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        SwitchRow("Daily reminder to take a reading", s.reminderEnabled) { on ->
            if (on && android.os.Build.VERSION.SDK_INT >= 33) notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            set { it.copy(reminderEnabled = on) }
        }
        if (s.reminderEnabled) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Time", Modifier.weight(1f))
                TextButton(onClick = {
                    android.app.TimePickerDialog(ctx, { _, h, m -> set { it.copy(reminderHour = h, reminderMinute = m) } },
                        s.reminderHour, s.reminderMinute, false).show()
                }) { Text("%02d:%02d".format(s.reminderHour, s.reminderMinute)) }
            }
        }

        HorizontalDivider()
        Section("Privacy")
        SwitchRow("Lock the app (device PIN / biometric)", s.appLock) { v -> set { it.copy(appLock = v) } }
        Text("Requires unlocking each time you open OpenEKG. Needs a screen lock set on the device. Exports and backups are not affected.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        HorizontalDivider()
        Section("Backup")
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
        var message by remember { mutableStateOf<String?>(null) }
        val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) scope.launch {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { vm.backup(it) } }
                message = "Backup saved."
            }
        }
        val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) restoreUri = uri
        }
        Text("Includes all recordings, audio, health profile, and settings.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { backupLauncher.launch("openekg-backup-${stamp()}.zip") }) { Text("Back up all data") }
            OutlinedButton(onClick = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) }) { Text("Restore…") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        restoreUri?.let { uri ->
            AlertDialog(
                onDismissRequest = { restoreUri = null },
                title = { Text("Restore backup?") },
                text = { Text("This adds the backup's recordings and overwrites the health profile and settings with the backup's versions.") },
                confirmButton = {
                    TextButton(onClick = {
                        restoreUri = null
                        scope.launch {
                            val n = runCatching { context.contentResolver.openInputStream(uri)?.use { vm.restore(it) } ?: 0 }.getOrDefault(-1)
                            message = if (n >= 0) "Restored ($n files)." else "Restore failed."
                        }
                    }) { Text("Restore") }
                },
                dismissButton = { TextButton(onClick = { restoreUri = null }) { Text("Cancel") } },
            )
        }

        HorizontalDivider()
        Section("Storage")
        Text(
            "Recordings also pull to a computer with:\nadb pull ${vm.store.root.absolutePath.replace("/storage/emulated/0", "/sdcard")}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
        }
    }
}

@Composable
private fun NumberField(label: String, value: Double, onCommit: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            t.toDoubleOrNull()?.let(onCommit)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
