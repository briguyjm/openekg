package org.openekg.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.openekg.AppSettings
import org.openekg.EcgViewModel
import org.openekg.Screen
import org.openekg.audio.MicSource
import org.openekg.ui.theme.LocalOekg
import org.openekg.ui.theme.MonoFamily
import java.util.Locale

@Composable
fun SettingsScreen(vm: EcgViewModel) {
    val t = LocalOekg.current
    val s by vm.settings.collectAsState()
    fun set(f: (AppSettings) -> AppSettings) = vm.updateSettings(f(s))
    var micDialog by remember { mutableStateOf(false) }
    var decoderDialog by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GroupLabel("Appearance")
        SettingsCard {
            Block("Theme") {
                SegmentedFull(listOf("System" to "System", "Light" to "Light", "Dark" to "Dark"), s.theme, { v -> set { it.copy(theme = v) } })
                Caption(when (s.theme) {
                    "Light" -> "Always light, whatever the phone is set to."
                    "Dark" -> "Always dark, whatever the phone is set to."
                    else -> "System follows your phone's dark theme setting."
                })
            }
        }

        GroupLabel("Recording")
        SettingsCard {
            Block("Length") {
                SegmentedFull(listOf(30, 60, 120, 300).map { it to formatDuration(it) }, s.durationSec, { v -> set { it.copy(durationSec = v) } }, mono = true)
            }
            Divider()
            SwitchRow("Start automatically", "Begins once the signal is steady", s.autoStart) { v -> set { it.copy(autoStart = v) } }
            Divider()
            SwitchRow("Pause when contact is lost", "Picks up again when your fingers return", s.leadOffPause) { v -> set { it.copy(leadOffPause = v) } }
            Divider()
            SwitchRow("Keep raw audio", "WAV file, about 5.8 MB per minute", s.saveAudio) { v -> set { it.copy(saveAudio = v) } }
            Divider()
            NavRow("Microphone", s.micSource.label) { micDialog = true }
        }

        GroupLabel("Signal processing")
        SettingsCard {
            Block("Mains filter", "Match your local power grid") {
                SegmentedFull(listOf(60 to "60 Hz", 50 to "50 Hz", 0 to "Off"), s.mainsHz, { v -> set { it.copy(mainsHz = v) } }, mono = true)
            }
            Divider()
            SwitchRow("Smoothing filter", "40 Hz low-pass: cleaner trace, softer sharp detail. Saved files keep both raw and filtered signals.",
                s.lowpassHz > 0) { v -> set { it.copy(lowpassHz = if (v) 40.0 else 0.0) } }
            Divider()
            val polSel = when { s.autoPolarity -> "auto"; s.invert -> "inv"; else -> "rec" }
            Block("Polarity", when (polSel) {
                "auto" -> "Auto flips the trace if the device is held reversed"
                "rec" -> "Keeps the trace as recorded, like the Kardia app"
                else -> "Always inverts the demodulated signal"
            }) {
                SegmentedFull(listOf("auto" to "Auto", "rec" to "As recorded", "inv" to "Inverted"), polSel,
                    { v -> set { it.copy(autoPolarity = v == "auto", invert = v == "inv") } })
            }
            Divider()
            NavRow("Carrier & deviation", String.format(Locale.US, "%,.0f Hz · %.0f Hz/mV", s.carrierHz, s.hzPerMv)) { decoderDialog = true }
        }

        GroupLabel("Rhythm labels · experimental")
        SettingsCard {
            Block("Possible-AFib sensitivity") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Off", "Conservative", "Balanced", "Sensitive").forEach { v ->
                        FilterPill(v, s.afibSensitivity == v) { set { it.copy(afibSensitivity = v) } }
                    }
                }
                Caption(when (s.afibSensitivity) {
                    "Off" -> "No AFib flag; only rate-based labels."
                    "Balanced", "Sensitive" -> "Higher sensitivity flags more readings, including some false alarms."
                    else -> "Flags only clearly irregular rhythms."
                })
            }
            Divider()
            Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Slow below", fontSize = 13.sp, color = t.ink3)
                    NumberField(s.bradyBpm.toDouble(), "bpm") { v -> if (v in 30.0..90.0) set { it.copy(bradyBpm = v.toInt()) } }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Fast above", fontSize = 13.sp, color = t.ink3)
                    NumberField(s.tachyBpm.toDouble(), "bpm") { v -> if (v in 90.0..220.0) set { it.copy(tachyBpm = v.toInt()) } }
                }
            }
        }

        GroupLabel("After each recording")
        SettingsCard {
            SwitchRow("Ask for details", "Open tags, notes and questions after saving", s.questionnaireEnabled) { v -> set { it.copy(questionnaireEnabled = v) } }
            Divider()
            NavRow("Tags & questions", "${s.customTags.size} tags · ${s.questionnaireItems.size} questions") { vm.navigate(Screen.Lists) }
        }

        GroupLabel("Reminders")
        val ctx = LocalContext.current
        val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        SettingsCard {
            SwitchRow("Daily reminder", "A notification to take a reading", s.reminderEnabled) { on ->
                if (on && android.os.Build.VERSION.SDK_INT >= 33) notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                set { it.copy(reminderEnabled = on) }
            }
            if (s.reminderEnabled) {
                Divider()
                NavRow("Time", "%02d:%02d".format(s.reminderHour, s.reminderMinute)) {
                    android.app.TimePickerDialog(ctx, { _, h, m -> set { it.copy(reminderHour = h, reminderMinute = m) } },
                        s.reminderHour, s.reminderMinute, false).show()
                }
            }
        }

        GroupLabel("Privacy")
        SettingsCard {
            SwitchRow("Lock the app", "Unlock with your device PIN or biometrics each time you open OpenEKG. Exports and backups are not affected.",
                s.appLock) { v -> set { it.copy(appLock = v) } }
        }

        GroupLabel("Backup")
        BackupCard(vm)

        GroupLabel("Storage")
        SettingsCard {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Recordings folder", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(vm.store.root.absolutePath.replace("/storage/emulated/0", "/sdcard"), fontFamily = MonoFamily, fontSize = 12.sp, color = t.ink2)
                Caption("Pull to a computer with adb pull and this path.")
            }
        }

        Text("OpenEKG is not a medical device. For personal record-keeping only.",
            Modifier.padding(start = 4.dp, top = 12.dp), fontSize = 13.sp, lineHeight = 18.sp, color = t.ink2)
    }

    if (micDialog) MicDialog(s.micSource, onDismiss = { micDialog = false }) { src -> set { it.copy(micSource = src) }; micDialog = false }
    if (decoderDialog) DecoderDialog(s, onDismiss = { decoderDialog = false }) { c, d -> set { it.copy(carrierHz = c, hzPerMv = d) }; decoderDialog = false }
}

@Composable
private fun BackupCard(vm: EcgViewModel) {
    val t = LocalOekg.current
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
    SettingsCard {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Caption("Includes all recordings, audio, health profile, and settings.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinePillButton("Back up", { backupLauncher.launch("openekg-backup-${stamp()}.zip") }, Modifier.weight(1f), height = 44.dp)
                OutlinePillButton("Restore…", { restoreLauncher.launch(arrayOf("application/zip", "*/*")) }, Modifier.weight(1f), height = 44.dp)
            }
            message?.let { Text(it, fontSize = 13.sp, color = t.primary) }
        }
    }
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
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    OCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        Column(content = content)
    }
}

@Composable
private fun Divider() = HorizontalDivider(color = LocalOekg.current.line)

@Composable
private fun Caption(text: String) = Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = LocalOekg.current.ink2)

/** Titled block with an optional subtitle and a control underneath. */
@Composable
private fun Block(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) Caption(subtitle)
        }
        content()
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Switch) { onChange(!checked) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) Caption(subtitle)
        }
        OSwitch(checked, onChange)
    }
}

@Composable
private fun NavRow(title: String, value: String, onClick: () -> Unit) {
    val t = LocalOekg.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(value, fontSize = 14.sp, color = t.ink2)
        Spacer(Modifier.width(6.dp))
        Icon(OIcons.Chevron, null, Modifier.size(18.dp), tint = t.ink2)
    }
}

@Composable
private fun NumberField(value: Double, suffix: String?, modifier: Modifier = Modifier.fillMaxWidth(), label: String? = null,
                        onCommit: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { v -> text = v; v.toDoubleOrNull()?.let(onCommit) },
        label = label?.let { { Text(it) } },
        suffix = suffix?.let { { Text(it, fontSize = 13.sp) } },
        singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = MonoFamily, fontSize = 18.sp),
        shape = RoundedCornerShape(10.dp),
        colors = fieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun MicDialog(current: MicSource, onDismiss: () -> Unit, onSelect: (MicSource) -> Unit) {
    val t = LocalOekg.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Microphone") },
        text = {
            Column {
                MicSource.entries.forEach { src ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = current == src, role = Role.RadioButton, onClick = { onSelect(src) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == src, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = t.primary))
                        Text(src.label, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun DecoderDialog(s: AppSettings, onDismiss: () -> Unit, onSave: (Double, Double) -> Unit) {
    var carrier by remember { mutableStateOf(s.carrierHz) }
    var deviation by remember { mutableStateOf(s.hzPerMv) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Carrier & deviation") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Caption("KardiaMobile defaults are 19,000 Hz and 200 Hz/mV. Auto-tune on the Record screen sets the carrier for you.")
                NumberField(carrier, "Hz", label = "Carrier frequency") { carrier = it }
                NumberField(deviation, "Hz/mV", label = "Deviation") { deviation = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = carrier in 15_000.0..23_500.0 && deviation in 10.0..2_000.0,
                onClick = { onSave(carrier, deviation) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
