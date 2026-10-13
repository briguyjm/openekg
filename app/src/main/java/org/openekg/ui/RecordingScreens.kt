package org.openekg.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import org.openekg.EcgViewModel
import org.openekg.Screen
import org.openekg.data.RecordingMeta
import org.openekg.ui.theme.LocalEcgColors
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RecordingsScreen(vm: EcgViewModel) {
    val list by vm.recordings.collectAsState()
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text("No recordings yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(list, key = { it.id }) { m ->
            Card(Modifier.fillMaxWidth().clickable { vm.navigate(Screen.Detail(m.id)) }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(formatWhen(m.startedAtMillis), style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${m.durationSec.toInt()} s · signal ${(m.goodSignalFraction * 100).toInt()}% good" +
                                if (!m.heartRateReliable) " · ⚠ low quality" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (m.heartRateReliable) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        m.heartRateBpm?.let { "${it.toInt()} bpm" } ?: "-- bpm",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private class Loaded(val meta: RecordingMeta, val raw: FloatArray, val filtered: FloatArray)

@Composable
fun DetailScreen(vm: EcgViewModel, id: String) {
    var loaded by remember(id) { mutableStateOf<Loaded?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var showRaw by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(id) {
        runCatching { vm.load(id) }
            .onSuccess { (m, r, f) -> loaded = Loaded(m, r, f) }
            .onFailure { error = it.message }
    }

    val data = loaded
    if (data == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (error != null) Text("Could not load: $error") else CircularProgressIndicator()
        }
        return
    }
    val m = data.meta
    val rowSeconds = 5
    val fs = m.sampleRate
    val rows = (m.sampleCount + fs * rowSeconds - 1) / (fs * rowSeconds)
    val signal = if (showRaw) data.raw else data.filtered
    // raw carries a DC offset from carrier error; centre each row on its median for display
    val colors = LocalEcgColors.current

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(formatWhen(m.startedAtMillis), style = MaterialTheme.typography.titleLarge)
                Text(
                    buildString {
                        append(m.heartRateBpm?.let { "${it.toInt()} bpm${if (!m.heartRateReliable) " (approx.)" else " average"}" }
                            ?: "Heart rate not determined")
                        append(" · ${m.rPeaks.size} beats · ${"%.1f".format(Locale.US, m.durationSec)} s")
                    },
                )
                if (!m.heartRateReliable) {
                    Text(
                        "⚠ Signal was weak or interrupted (${(m.goodSignalFraction * 100).toInt()}% good). " +
                            "Shaded spans below are unreliable; heart rate is approximate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    "Lead I · 25 mm/s · 10 mm/mV · ${if (showRaw) "raw (demodulated only)" else m.filters}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !showRaw, onClick = { showRaw = false }, label = { Text("Filtered") })
                    FilterChip(selected = showRaw, onClick = { showRaw = true }, label = { Text("Raw") })
                }
            }
        }
        item { AnnotationsCard(vm, m) }
        items(rows) { row ->
            val from = row * fs * rowSeconds
            val to = minOf(m.sampleCount, from + fs * rowSeconds)
            val baseline = if (showRaw) median(signal, from, to) else 0f
            Column {
                Text("${row * rowSeconds} s", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                Canvas(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(6.dp))) {
                    drawEcg(
                        signal, from, to, fs, rowSeconds.toFloat(), colors,
                        baselineMv = baseline, peaks = m.rPeaks,
                        quality = m.qualityCodes.takeIf { it.isNotEmpty() },
                        qualityWindowSamples = (m.qualityWindowSec * fs).roundToInt(),
                    )
                }
            }
        }
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                val zip = vm.zip(id)
                                shareFile(context, zip, "application/zip", "ECG ${formatWhen(m.startedAtMillis)}", "Export data")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Export data") }
                    Button(
                        onClick = {
                            scope.launch {
                                val pdf = vm.pdf(id)
                                shareFile(context, pdf, "application/pdf", "ECG report ${formatWhen(m.startedAtMillis)}", "Share / print report")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("PDF report") }
                }
                OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete") }
                Text(
                    buildString {
                        append("Signal good ${(m.goodSignalFraction * 100).toInt()}% of the time")
                        m.carrierOffsetHz?.let { append(" · carrier ${"%.0f".format(Locale.US, m.carrierHz + it)} Hz") }
                        append("\nFolder: ${vm.store.dir(id).absolutePath}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete recording?") },
            text = { Text("This removes the ECG data and audio from this phone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(id) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AnnotationsCard(vm: EcgViewModel, m: RecordingMeta) {
    val hasAny = m.tags.isNotEmpty() || m.notes.isNotBlank() || m.ratings.isNotEmpty()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Details", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { vm.navigate(Screen.Annotate(m.id)) }) { Text(if (hasAny) "Edit" else "Add") }
            }
            if (!hasAny) {
                Text("No tags, notes, or questionnaire yet.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                if (m.tags.isNotEmpty()) {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        m.tags.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
                    }
                }
                if (m.ratings.isNotEmpty()) {
                    Text(m.ratings.entries.joinToString("   ") { "${it.key} ${it.value}/5" },
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (m.notes.isNotBlank()) {
                    Text(m.notes, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private fun median(x: FloatArray, from: Int, to: Int): Float {
    if (to <= from) return 0f
    val s = x.copyOfRange(from, to).also { it.sort() }
    return s[s.size / 2]
}

fun formatWhen(ms: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

private fun shareFile(context: android.content.Context, file: File, mime: String, subject: String, chooser: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, chooser))
}
