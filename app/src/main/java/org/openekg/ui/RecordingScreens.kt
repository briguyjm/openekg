package org.openekg.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import org.openekg.EcgViewModel
import org.openekg.Screen
import org.openekg.data.RecordingMeta
import org.openekg.data.summaryLine
import org.openekg.ui.theme.LocalEcgColors
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecordingsScreen(vm: EcgViewModel) {
    val list by vm.recordings.collectAsState()
    val baselineId = vm.settings.collectAsState().value.baselineId
    val selected = remember { mutableStateListOf<String>() }
    val selecting = selected.isNotEmpty()
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pendingSave by remember { mutableStateOf<File?>(null) }
    val saveZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        writeTo(context, uri, pendingSave); pendingSave = null; selected.clear()
    }
    val savePdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        writeTo(context, uri, pendingSave); pendingSave = null; selected.clear()
    }

    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text("No recordings yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${selected.size} selected", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { if (selected.size == list.size) selected.clear() else { selected.clear(); selected.addAll(list.map { it.id }) } },
                    contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (selected.size == list.size) "None" else "All") }
                TextButton(onClick = {
                    val ids = selected.toList()
                    scope.launch { pendingSave = vm.bundlePdf(ids); savePdfLauncher.launch("openekg-report-${stamp()}.pdf") }
                }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("PDF") }
                Button(onClick = {
                    val ids = selected.toList()
                    scope.launch { pendingSave = vm.bulkExport(ids); saveZipLauncher.launch("openekg-export-${stamp()}.zip") }
                }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Data") }
            }
        }
        if (!selecting) {
            OutlinedTextField(
                query, { query = it },
                label = { Text("Search tags, notes, rhythm…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) list else list.filter { m ->
            (m.tags.joinToString(" ") + " " + m.notes + " " + m.rhythm + " " +
                formatWhen(m.startedAtMillis) + " " + (m.heartRateBpm?.toInt() ?: "")).lowercase().contains(q)
        }
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No recordings match “$query”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }
        val groups = filtered.groupBy { dayLabel(it.startedAtMillis) }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            groups.forEach { (day, recs) ->
                item(key = "hdr-$day") {
                    Text(day, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
                }
                items(recs, key = { it.id }) { m ->
                val isSel = m.id in selected
                Card(
                    Modifier.fillMaxWidth().combinedClickable(
                        onClick = { if (selecting) toggle(selected, m.id) else vm.navigate(Screen.Detail(m.id)) },
                        onLongClick = { toggle(selected, m.id) },
                    ),
                    colors = if (isSel) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        else CardDefaults.cardColors(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (selecting) {
                            Checkbox(checked = isSel, onCheckedChange = { toggle(selected, m.id) })
                            Spacer(Modifier.width(8.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            if (m.id == baselineId) {
                                Text("★ Baseline", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            Text(formatWhen(m.startedAtMillis), style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${m.durationSec.toInt()} s · signal ${(m.goodSignalFraction * 100).toInt()}% good" +
                                    if (!m.heartRateReliable) " · ⚠ low quality" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (m.heartRateReliable) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.error,
                            )
                            if (m.rhythm != "Unclassified") {
                                Text(m.rhythm, style = MaterialTheme.typography.labelMedium,
                                    color = rhythmColor(m.rhythm))
                            }
                            if (m.tags.isNotEmpty()) {
                                Text(m.tags.joinToString(" · "), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary)
                            }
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
    }
}

private fun toggle(set: androidx.compose.runtime.snapshots.SnapshotStateList<String>, id: String) {
    if (id in set) set.remove(id) else set.add(id)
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
    var pendingSave by remember { mutableStateOf<File?>(null) }
    val saveZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        writeTo(context, uri, pendingSave); pendingSave = null
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        writeTo(context, uri, pendingSave); pendingSave = null
    }
    val baselineId = vm.settings.collectAsState().value.baselineId
    var baseline by remember(id, baselineId) { mutableStateOf<Pair<org.openekg.dsp.MedianBeat.Result, Double?>?>(null) }
    LaunchedEffect(id, baselineId) {
        baseline = if (baselineId.isNotBlank() && baselineId != id) runCatching {
            val (bm, _, bf) = vm.load(baselineId)
            org.openekg.dsp.MedianBeat.compute(bf, bm.sampleRate, bm.rPeaks)?.let { it to bm.heartRateBpm }
        }.getOrNull() else null
    }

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
                RhythmLabel(m.rhythm)
                m.health?.takeIf { !it.isEmpty }?.let {
                    Text(it.summaryLine(), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
                Canvas(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(6.dp))
                    .semantics { contentDescription = "ECG strip from ${row * rowSeconds} seconds" }) {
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
            MedianBeatCard(data.filtered, fs, m.rPeaks, baseline, m.heartRateBpm,
                isBaseline = m.id == baselineId, onToggleBaseline = { vm.toggleBaseline(m.id) })
        }
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { scope.launch { pendingSave = vm.zip(id); saveZip.launch("openekg-$id.zip") } },
                        modifier = Modifier.weight(1f),
                    ) { Text("Save data") }
                    Button(
                        onClick = { scope.launch { pendingSave = vm.pdf(id); savePdf.launch("openekg-$id.pdf") } },
                        modifier = Modifier.weight(1f),
                    ) { Text("Save PDF") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val pdf = vm.pdf(id)
                                shareFile(context, pdf, "application/pdf", "ECG report ${formatWhen(m.startedAtMillis)}", "Share report")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Share") }
                    OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) { Text("Delete") }
                }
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
private fun rhythmColor(rhythm: String): androidx.compose.ui.graphics.Color {
    val c = LocalEcgColors.current
    return when (rhythm) {
        "Normal sinus rhythm" -> c.good
        "Bradycardia", "Tachycardia" -> c.fair
        "Possible AFib" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
private fun RhythmLabel(rhythm: String) {
    if (rhythm == "Unclassified") return
    val experimental = rhythm == "Possible AFib"
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(rhythmColor(rhythm)))
            Spacer(Modifier.width(8.dp))
            Text(rhythm, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = rhythmColor(rhythm))
        }
        Text(
            if (experimental)
                "Experimental rhythm hint from beat timing — not a diagnosis. Discuss any concern with a clinician."
            else "Automatic rhythm estimate from heart rate — not a diagnosis.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MedianBeatCard(
    sig: FloatArray, fs: Int, peaks: IntArray,
    baseline: Pair<org.openekg.dsp.MedianBeat.Result, Double?>?,
    currentHr: Double?, isBaseline: Boolean, onToggleBaseline: () -> Unit,
) {
    val r = remember(sig) { org.openekg.dsp.MedianBeat.compute(sig, fs, peaks) }
    val colors = LocalEcgColors.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Average beat" + (r?.let { " (${it.beats} beats)" } ?: ""),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onToggleBaseline) { Text(if (isBaseline) "★ Baseline" else "Set as baseline") }
            }
            if (r == null) {
                Text("Not enough beats for an average.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val overlay = baseline?.first?.beat
            Canvas(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(6.dp))
                .semantics { contentDescription = "Averaged ECG beat" + if (overlay != null) " with baseline overlay" else "" }) {
                drawEcg(r.beat, 0, r.beat.size, fs, r.beat.size.toFloat() / fs, colors, baselineMv = 0f,
                    overlay = overlay, overlayColor = colors.none)
            }
            if (baseline != null && !isBaseline) {
                val bHr = baseline.second; val bQrs = baseline.first.qrsMs
                val parts = buildList {
                    if (currentHr != null && bHr != null) add("HR %+d bpm".format((currentHr - bHr).toInt()))
                    if (r.qrsMs != null && bQrs != null) add("QRS %+d ms".format((r.qrsMs - bQrs).toInt()))
                }
                Text("vs baseline (grey): " + parts.joinToString(" · ").ifEmpty { "overlaid" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            } else if (isBaseline) {
                Text("This recording is your baseline. Others compare against it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Metric("R amplitude", r.rAmpMv?.let { "%.2f mV".format(it) })
                Metric("QRS", r.qrsMs?.let { "${it.toInt()} ms" })
                Metric("QT (approx)", r.qtMs?.let { "${it.toInt()} ms" })
                Metric("QTc (approx)", r.qtcMs?.let { "${it.toInt()} ms" })
            }
            Text("Intervals are rough estimates from the averaged beat, not a diagnosis.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Metric(label: String, value: String?) {
    Column {
        Text(value ?: "—", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                if (m.notes.isNotBlank()) {
                    Text(m.notes, style = MaterialTheme.typography.bodyMedium)
                }
                if (m.ratings.isNotEmpty()) {
                    Text(m.ratings.entries.joinToString("   ") { "${it.key} ${it.value}/5" },
                        style = MaterialTheme.typography.bodyMedium)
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

private fun dayLabel(ms: Long): String =
    DateFormat.getDateInstance(DateFormat.FULL).format(Date(ms))

fun stamp(): String =
    java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

private fun writeTo(context: android.content.Context, uri: android.net.Uri?, file: File?) {
    if (uri == null || file == null) return
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
    }
}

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
