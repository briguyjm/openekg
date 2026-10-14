package org.openekg.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openekg.EcgViewModel
import org.openekg.LiveStatus
import org.openekg.RecState
import org.openekg.Screen
import org.openekg.dsp.FmDemodulator
import org.openekg.dsp.SignalQuality
import org.openekg.ui.theme.LocalEcgColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenEkgApp(vm: EcgViewModel, micGranted: Boolean, onRequestMic: () -> Unit) {
    val screen = vm.screen
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (screen) {
                            Screen.Live -> "OpenEKG"
                            Screen.Recordings -> "Recordings"
                            is Screen.Detail -> "Recording"
                            is Screen.Annotate -> "Add details"
                            Screen.Insights -> "Insights"
                            Screen.Health -> "Health profile"
                            Screen.Settings -> "Settings"
                            Screen.Lists -> "Tags & questions"
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                navigationIcon = {
                    if (screen != Screen.Live) TextButton(onClick = { vm.back() }) { Text("‹ Back") }
                },
                actions = {
                    if (screen == Screen.Live) {
                        TextButton(onClick = { vm.navigate(Screen.Recordings) }) { Text("Records") }
                        var menu by remember { mutableStateOf(false) }
                        TextButton(onClick = { menu = true }) { Text("More ▾") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Insights") }, onClick = { menu = false; vm.navigate(Screen.Insights) })
                            DropdownMenuItem(text = { Text("Health profile") }, onClick = { menu = false; vm.navigate(Screen.Health) })
                            DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; vm.navigate(Screen.Settings) })
                        }
                    }
                    if (screen == Screen.Recordings) {
                        TextButton(onClick = { vm.navigate(Screen.Insights) }) { Text("Insights") }
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (screen) {
                Screen.Live -> LiveScreen(vm, micGranted, onRequestMic)
                Screen.Recordings -> RecordingsScreen(vm)
                is Screen.Detail -> DetailScreen(vm, screen.id)
                is Screen.Annotate -> AnnotateScreen(vm, screen.id, screen.afterRecording)
                Screen.Insights -> InsightsScreen(vm)
                Screen.Health -> HealthScreen(vm)
                Screen.Settings -> SettingsScreen(vm)
                Screen.Lists -> EditListsScreen(vm)
            }
        }
    }
}

@Composable
private fun LiveScreen(vm: EcgViewModel, micGranted: Boolean, onRequestMic: () -> Unit) {
    val status by vm.engine.status.collectAsState()
    val settings by vm.settings.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!micGranted) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Microphone access is needed", fontWeight = FontWeight.SemiBold)
                    Text("KardiaMobile sends the ECG to the phone as a near-ultrasonic tone, so OpenEKG listens with the microphone. Audio never leaves the device.")
                    Button(onClick = onRequestMic) { Text("Allow microphone") }
                }
            }
        }

        StatusRow(status)

        LiveEcgChart(
            trace = vm.engine.trace,
            version = vm.engine.traceVersion,
            fs = FmDemodulator.OUTPUT_RATE,
            secondsAcross = 4f,
            modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp))
                .semantics { contentDescription = "Live ECG waveform" },
        )

        RecordControls(vm, status, settings.durationSec, settings.autoStart)

        if (status.listening) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.autoDetectCarrier() }) { Text("Auto-tune carrier") }
                vm.carrierMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        status.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }

        vm.lastSaved?.let { id ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recording saved", Modifier.weight(1f))
                    TextButton(onClick = { vm.navigate(Screen.Detail(id)) }) { Text("View") }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("How to record", fontWeight = FontWeight.SemiBold)
                Text("1. Keep the KardiaMobile within about 30 cm of the phone, near its bottom microphone.")
                Text("2. Rest two fingers of each hand on the electrodes (left hand on one, right hand on the other). Relax your arms.")
                Text("3. Wait for a good signal. With auto-start on, recording begins by itself.")
                Text(
                    "Not a medical device. For personal record-keeping only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusRow(status: LiveStatus) {
    val c = LocalEcgColors.current
    val q = status.stats.quality
    val (color, label) = when {
        !status.listening -> c.none to "Microphone off"
        q == SignalQuality.GOOD -> c.good to "Good signal"
        q == SignalQuality.FAIR -> c.fair to "Weak signal"
        else -> c.none to "No signal"
    }
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = label + (status.heartRate?.let { ", $it beats per minute" } ?: "")
        }) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
            if (status.listening) {
                Text(
                    String.format(
                        Locale.US, "carrier %.0f dBFS · jitter %.0f Hz · offset %+.0f Hz",
                        status.stats.carrierDbfs, status.stats.noiseHz, status.stats.meanOffsetHz,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                status.heartRate?.toString() ?: "--",
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 40.sp,
            )
            Text("bpm", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RecordControls(vm: EcgViewModel, status: LiveStatus, durationSec: Int, autoStart: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (status.recState) {
            RecState.IDLE -> {
                Button(
                    onClick = { vm.record() },
                    enabled = status.listening,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text("Record ${formatDuration(durationSec)}", fontSize = 18.sp) }
            }
            RecState.ARMED -> {
                Text("Waiting for a good signal…", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { vm.engine.startNow() }, Modifier.weight(1f)) { Text("Start now") }
                    OutlinedButton(onClick = { vm.engine.cancel() }, Modifier.weight(1f)) { Text("Cancel") }
                }
            }
            RecState.RECORDING, RecState.PAUSED -> {
                val paused = status.recState == RecState.PAUSED
                Row {
                    Text(
                        if (paused) "Paused" else "Recording",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (paused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    Text("${status.recordedSec.toInt()} / ${status.targetSec} s", style = MaterialTheme.typography.titleMedium)
                }
                LinearProgressIndicator(
                    progress = { (status.recordedSec / status.targetSec).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
                if (paused) {
                    Text(
                        "Signal lost — rest two fingers of each hand on the electrodes. Recording resumes on its own.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { vm.engine.finish() }, Modifier.weight(1f)) { Text("Stop & save") }
                    OutlinedButton(
                        onClick = { vm.engine.cancel() },
                        Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Discard") }
                }
            }
            RecState.SAVING -> Text("Saving…", style = MaterialTheme.typography.titleMedium)
        }
        if (status.recState == RecState.IDLE && autoStart) {
            Text(
                "Recording starts automatically once the signal is good.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun formatDuration(sec: Int): String = when {
    sec % 60 == 0 && sec >= 60 -> "${sec / 60} min"
    else -> "$sec s"
}
