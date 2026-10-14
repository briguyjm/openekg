package org.openekg.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import org.openekg.EcgViewModel
import org.openekg.Screen
import org.openekg.data.RecordingMeta
import org.openekg.data.summaryLine
import org.openekg.ui.theme.EcgColors
import org.openekg.ui.theme.LocalEcgColors
import org.openekg.ui.theme.LocalOekg
import org.openekg.ui.theme.MonoFamily
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val FLAGGED = setOf("Bradycardia", "Tachycardia", "Possible AFib")
private const val ALL = "\u0000all"
private const val FLAGGED_FILTER = "\u0000flagged"

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecordingsScreen(vm: EcgViewModel) {
    val t = LocalOekg.current
    val list by vm.recordings.collectAsState()
    val baselineId = vm.settings.collectAsState().value.baselineId
    val selected = remember { mutableStateListOf<String>() }
    var selectMode by remember { mutableStateOf(false) }
    val selecting = selectMode || selected.isNotEmpty()
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(if (vm.historyFlaggedOnce) FLAGGED_FILTER else ALL) }
    LaunchedEffect(Unit) { vm.historyFlaggedOnce = false }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pendingSave by remember { mutableStateOf<File?>(null) }
    fun endSelect() { selected.clear(); selectMode = false }
    val saveZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        writeTo(context, uri, pendingSave); pendingSave = null; endSelect()
    }
    val savePdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        writeTo(context, uri, pendingSave); pendingSave = null; endSelect()
    }

    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderIcon(OIcons.Close, "Cancel selection") { endSelect() }
                Text("${selected.size} selected", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { if (selected.size == list.size) selected.clear() else { selected.clear(); selected.addAll(list.map { it.id }) } },
                    contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (selected.size == list.size) "None" else "All") }
                TextButton(enabled = selected.isNotEmpty(), onClick = {
                    val ids = selected.toList()
                    scope.launch { pendingSave = vm.bundlePdf(ids); savePdfLauncher.launch("openekg-report-${stamp()}.pdf") }
                }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("PDF") }
                PrimaryPillButton("Export", enabled = selected.isNotEmpty(), height = 40.dp, onClick = {
                    val ids = selected.toList()
                    scope.launch { pendingSave = vm.bulkExport(ids); saveZipLauncher.launch("openekg-export-${stamp()}.zip") }
                })
            }
        } else {
            TabHeader("History") {
                HeaderIcon(OIcons.Search, "Search notes and tags") { searching = !searching; if (!searching) query = "" }
                HeaderIcon(OIcons.Select, "Select recordings to export") { selectMode = true }
            }
        }

        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No recordings yet.", color = t.ink2)
            }
            return@Column
        }

        if (searching && !selecting) {
            OutlinedTextField(
                query, { query = it },
                placeholder = { Text("Search tags, notes, rhythm…") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        }

        val topTags = remember(list) {
            list.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterPill("All", filter == ALL) { filter = ALL }
            FilterPill("Flagged", filter == FLAGGED_FILTER) { filter = if (filter == FLAGGED_FILTER) ALL else FLAGGED_FILTER }
            topTags.forEach { tag -> FilterPill(tag, filter == tag) { filter = if (filter == tag) ALL else tag } }
        }

        val q = query.trim().lowercase()
        val filtered = list.filter { m ->
            when (filter) {
                ALL -> true
                FLAGGED_FILTER -> m.rhythm in FLAGGED
                else -> filter in m.tags
            } && (q.isEmpty() || (m.tags.joinToString(" ") + " " + m.notes + " " + m.rhythm + " " +
                formatWhen(m.startedAtMillis) + " " + (m.heartRateBpm?.toInt() ?: "")).lowercase().contains(q))
        }
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(if (q.isNotEmpty()) "No recordings match “$query”." else "No recordings in this filter.", color = t.ink2)
            }
            return@Column
        }
        val groups = filtered.groupBy { dayLabel(it.startedAtMillis) }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            groups.forEach { (day, recs) ->
                item(key = "hdr-$day") {
                    val hrs = recs.mapNotNull { it.heartRateBpm }
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
                        Text(day, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.ink3)
                        Text(
                            "${recs.size}" + if (hrs.isNotEmpty()) " · avg ${hrs.average().roundToInt()}" else "",
                            fontFamily = MonoFamily, fontSize = 12.sp, color = t.ink2,
                        )
                    }
                }
                items(recs, key = { it.id }) { m ->
                    val isSel = m.id in selected
                    HistoryRow(
                        vm, m, isBaseline = m.id == baselineId, selecting = selecting, selected = isSel,
                        modifier = Modifier.combinedClickable(
                            onClick = { if (selecting) toggle(selected, m.id) else vm.navigate(Screen.Detail(m.id)) },
                            onLongClick = { toggle(selected, m.id) },
                        ),
                        onCheck = { toggle(selected, m.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    vm: EcgViewModel, m: RecordingMeta, isBaseline: Boolean, selecting: Boolean, selected: Boolean,
    modifier: Modifier, onCheck: () -> Unit,
) {
    val t = LocalOekg.current
    val ecg = LocalEcgColors.current
    val thumb by produceState<FloatArray?>(null, m.id) { value = runCatching { vm.thumbnail(m.id, m.sampleRate) }.getOrNull() }
    val style = rhythmStyle(m.rhythm, m.heartRateReliable)
    val hr = m.heartRateBpm?.roundToInt()
    Surface(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(modifier).semantics(mergeDescendants = true) {
            contentDescription = "${formatWhen(m.startedAtMillis)}, " +
                (hr?.let { "$it beats per minute" } ?: "heart rate unknown") + (style?.let { ", ${it.short}" } ?: "")
        },
        shape = RoundedCornerShape(14.dp),
        color = if (selected) t.psoft else t.surface,
        border = BorderStroke(1.dp, if (selected) t.primary else t.line),
    ) {
        Row(Modifier.padding(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                Checkbox(selected, { onCheck() }, colors = CheckboxDefaults.colors(checkedColor = t.primary))
            }
            Canvas(Modifier.size(84.dp, 52.dp).clip(RoundedCornerShape(8.dp))) { drawThumbnail(thumb, ecg) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(timeLabel(m.startedAtMillis), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(" · ${formatDuration(m.durationSec.roundToInt())}", fontSize = 15.sp, color = t.ink2)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    style?.let { Badge(it.short, it.bg, it.fg); Spacer(Modifier.width(6.dp)) }
                    val extra = buildList {
                        if (isBaseline) add("★ Baseline")
                        if (!m.heartRateReliable) add("${(m.goodSignalFraction * 100).roundToInt()}% clean")
                        addAll(m.tags)
                    }.joinToString(" · ")
                    Text(extra, fontSize = 12.sp, color = t.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    hr?.let { if (m.heartRateReliable) "$it" else "~$it" } ?: "--",
                    fontFamily = MonoFamily, fontSize = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = (-1).sp, lineHeight = 28.sp,
                )
                Text("bpm", fontSize = 11.sp, color = t.ink2)
            }
        }
    }
}

/** Paper + a trace auto-scaled to fit — a preview, so it deliberately ignores the 10 mm/mV scale. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawThumbnail(x: FloatArray?, c: EcgColors) {
    drawRect(c.paper)
    val minor = 4.dp.toPx()
    var g = 0f
    while (g <= size.width) { drawLine(c.minor, Offset(g, 0f), Offset(g, size.height), 1f); g += minor }
    g = 0f
    while (g <= size.height) { drawLine(c.minor, Offset(0f, g), Offset(size.width, g), 1f); g += minor }
    g = 0f
    while (g <= size.width) { drawLine(c.major, Offset(g, 0f), Offset(g, size.height), 1f); g += minor * 5 }
    g = 0f
    while (g <= size.height) { drawLine(c.major, Offset(0f, g), Offset(size.width, g), 1f); g += minor * 5 }
    if (x == null || x.size < 2) return
    val sorted = x.copyOf().also { it.sort() }
    val lo = sorted[(sorted.size * 0.005f).toInt()]
    val hi = sorted[((sorted.size - 1) * 0.995f).toInt()]
    val span = (hi - lo).coerceAtLeast(0.2f)
    val h = size.height * 0.8f
    val top = size.height * 0.1f
    val path = Path()
    for (i in x.indices) {
        val px = i * size.width / (x.size - 1)
        val py = top + h - ((x[i] - lo) / span).coerceIn(-0.1f, 1.1f) * h
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    drawPath(path, c.trace, style = Stroke(width = 1.1.dp.toPx(), join = StrokeJoin.Round))
}

private fun toggle(set: androidx.compose.runtime.snapshots.SnapshotStateList<String>, id: String) {
    if (id in set) set.remove(id) else set.add(id)
}

private class Loaded(val meta: RecordingMeta, val raw: FloatArray, val filtered: FloatArray)

@Composable
fun DetailScreen(vm: EcgViewModel, id: String) {
    val t = LocalOekg.current
    var loaded by remember(id) { mutableStateOf<Loaded?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var showRaw by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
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
    fun share() {
        val m = data?.meta ?: return
        scope.launch {
            val pdf = vm.pdf(id)
            shareFile(context, pdf, "application/pdf", "ECG report ${formatWhen(m.startedAtMillis)}", "Share report")
        }
    }

    Column(Modifier.fillMaxSize()) {
        BackHeader(data?.meta?.let { detailTitle(it.startedAtMillis) } ?: "Recording", onBack = { vm.back() }) {
            if (data != null) {
                HeaderIcon(OIcons.Share, "Share report") { share() }
                Box {
                    HeaderIcon(OIcons.More, "More: export data, delete") { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Export data") }, onClick = {
                            menu = false
                            scope.launch { pendingSave = vm.zip(id); saveZip.launch("openekg-$id.zip") }
                        })
                        DropdownMenuItem(text = { Text("Edit details") }, onClick = { menu = false; vm.navigate(Screen.Annotate(id)) })
                        DropdownMenuItem(text = { Text("Delete recording", color = t.danger) }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
        }
        if (data == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (error != null) Text("Could not load: $error") else CircularProgressIndicator(color = t.primary)
            }
            return@Column
        }
        DetailBody(vm, data, showRaw, { showRaw = it }, baselineId, baseline,
            onShare = { share() },
            onSavePdf = { scope.launch { pendingSave = vm.pdf(id); savePdf.launch("openekg-$id.pdf") } },
            onExport = { scope.launch { pendingSave = vm.zip(id); saveZip.launch("openekg-$id.zip") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete recording?") },
            text = { Text("This removes the ECG data and audio from this phone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(id) }) { Text("Delete", color = t.danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DetailBody(
    vm: EcgViewModel, data: Loaded, showRaw: Boolean, setRaw: (Boolean) -> Unit,
    baselineId: String, baseline: Pair<org.openekg.dsp.MedianBeat.Result, Double?>?,
    onShare: () -> Unit, onSavePdf: () -> Unit, onExport: () -> Unit,
) {
    val t = LocalOekg.current
    val m = data.meta
    val rowSeconds = 5
    val fs = m.sampleRate
    val rows = (m.sampleCount + fs * rowSeconds - 1) / (fs * rowSeconds)
    val signal = if (showRaw) data.raw else data.filtered
    val colors = LocalEcgColors.current
    val style = rhythmStyle(m.rhythm)

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.weight(1f)) {
                        BigNumber(
                            m.heartRateBpm?.let { (if (m.heartRateReliable) "" else "~") + it.roundToInt() } ?: "--",
                            if (m.heartRateReliable) "bpm avg" else "bpm approx.", size = 60,
                        )
                    }
                    if (style != null) {
                        Box(Modifier.padding(bottom = 4.dp)) { Badge(m.rhythm, style.bg, style.fg, dot = style.dot, large = true) }
                    }
                }
                StatTiles(listOf(
                    "Duration" to "%.1f s".format(Locale.US, m.durationSec),
                    "Beats" to "${m.rPeaks.size}",
                    "Clean signal" to "${(m.goodSignalFraction * 100).roundToInt()}%",
                ))
                if (!m.heartRateReliable) {
                    Text(
                        "Signal was weak or interrupted. Shaded spans below are unreliable; heart rate is approximate.",
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.warnBg).padding(horizontal = 14.dp, vertical = 10.dp),
                        color = t.warnFg, fontSize = 14.sp, lineHeight = 20.sp,
                    )
                }
                if (m.rhythm != "Unclassified") {
                    Text(
                        if (m.rhythm == "Possible AFib")
                            "Experimental hint from beat timing — not a diagnosis. Discuss any concern with a clinician."
                        else "Automatic estimate from heart rate and beat timing — not a diagnosis.",
                        fontSize = 13.sp, lineHeight = 18.sp, color = t.ink2,
                    )
                }
                m.health?.takeIf { !it.isEmpty }?.let { Text(it.summaryLine(), fontSize = 13.sp, color = t.ink2) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Segmented(listOf(false to "Filtered", true to "Raw"), showRaw, setRaw)
                Spacer(Modifier.weight(1f))
                Text("Lead I · 25 mm/s · 10 mm/mV", fontFamily = MonoFamily, fontSize = 11.sp, color = t.ink2)
            }
        }
        items(rows) { row ->
            val from = row * fs * rowSeconds
            val to = minOf(m.sampleCount, from + fs * rowSeconds)
            // raw carries a DC offset from carrier error; centre each row on its median for display
            val base = if (showRaw) median(signal, from, to) else 0f
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${row * rowSeconds} s", fontFamily = MonoFamily, fontSize = 11.sp, color = t.ink2)
                Canvas(Modifier.fillMaxWidth().height(100.dp).clip(RoundedCornerShape(8.dp))
                    .border(1.dp, t.paperLine, RoundedCornerShape(8.dp))
                    .semantics { contentDescription = "ECG strip from ${row * rowSeconds} seconds" }) {
                    drawEcg(
                        signal, from, to, fs, rowSeconds.toFloat(), colors,
                        baselineMv = base, peaks = m.rPeaks,
                        quality = m.qualityCodes.takeIf { it.isNotEmpty() },
                        qualityWindowSamples = (m.qualityWindowSec * fs).roundToInt(),
                    )
                }
            }
        }
        item {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnnotationsCard(vm, m)
                MedianBeatCard(data.filtered, fs, m.rPeaks, baseline, m.heartRateBpm,
                    isBaseline = m.id == baselineId, onToggleBaseline = { vm.toggleBaseline(m.id) })
                Spacer(Modifier.height(8.dp))
                PrimaryPillButton("Share PDF report", onShare, Modifier.fillMaxWidth(), icon = OIcons.Share)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinePillButton("Save PDF", onSavePdf, Modifier.weight(1f), height = 48.dp)
                    OutlinePillButton("Export data", onExport, Modifier.weight(1f), height = 48.dp)
                }
                Text(
                    buildString {
                        m.carrierOffsetHz?.let { append("Carrier %,.0f Hz · ".format(Locale.US, m.carrierHz + it)) }
                        append(m.filters)
                        append("\n${vm.store.dir(m.id).absolutePath}")
                    },
                    fontFamily = MonoFamily, fontSize = 11.sp, lineHeight = 17.sp, color = t.ink2,
                )
            }
        }
    }
}

@Composable
private fun StatTiles(stats: List<Pair<String, String>>) {
    val t = LocalOekg.current
    Surface(shape = RoundedCornerShape(14.dp), color = t.surface, border = BorderStroke(1.dp, t.line)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            stats.forEachIndexed { i, (label, value) ->
                if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(t.line))
                Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, fontSize = 12.sp, color = t.ink2)
                    Text(value, fontFamily = MonoFamily, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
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
    val t = LocalOekg.current
    OCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Average beat" + (r?.let { " · ${it.beats} beats" } ?: ""),
                Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onToggleBaseline) { Text(if (isBaseline) "★ Baseline" else "Set as baseline", fontWeight = FontWeight.SemiBold) }
        }
        Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (r == null) {
                Text("Not enough beats for an average.", fontSize = 13.sp, color = t.ink2)
                return@Column
            }
            val overlay = baseline?.first?.beat
            Canvas(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(8.dp))
                .border(1.dp, t.paperLine, RoundedCornerShape(8.dp))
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
                Text("vs baseline (grey): " + parts.joinToString(" · ").ifEmpty { "overlaid" }, fontSize = 13.sp, color = t.primary)
            } else if (isBaseline) {
                Text("This recording is your baseline. Others compare against it.", fontSize = 13.sp, color = t.primary)
            }
            Row(Modifier.fillMaxWidth()) {
                Metric("R amp", r.rAmpMv?.let { "%.2f mV".format(it) }, Modifier.weight(1f))
                Metric("QRS", r.qrsMs?.let { "${it.toInt()} ms" }, Modifier.weight(1f))
                Metric("QT ≈", r.qtMs?.let { "${it.toInt()} ms" }, Modifier.weight(1f))
                Metric("QTc ≈", r.qtcMs?.let { "${it.toInt()} ms" }, Modifier.weight(1f))
            }
            Text("Intervals are rough estimates from the averaged beat, not a diagnosis.", fontSize = 12.sp, color = t.ink2)
        }
    }
}

@Composable
private fun Metric(label: String, value: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 12.sp, color = LocalOekg.current.ink2)
        Text(value ?: "—", fontFamily = MonoFamily, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun AnnotationsCard(vm: EcgViewModel, m: RecordingMeta) {
    val t = LocalOekg.current
    val hasAny = m.tags.isNotEmpty() || m.notes.isNotBlank() || m.ratings.isNotEmpty()
    OCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Details", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { vm.navigate(Screen.Annotate(m.id)) }) { Text(if (hasAny) "Edit" else "Add", fontWeight = FontWeight.SemiBold) }
        }
        Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!hasAny) {
                Text("No tags, notes, or questionnaire yet.", fontSize = 13.sp, color = t.ink2)
                return@Column
            }
            if (m.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    m.tags.forEach {
                        Text(it, Modifier.clip(RoundedCornerShape(8.dp)).background(t.psoft).padding(horizontal = 12.dp, vertical = 6.dp),
                            color = t.onPsoft, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (m.notes.isNotBlank()) Text(m.notes, fontSize = 15.sp, lineHeight = 22.sp)
            if (m.ratings.isNotEmpty()) {
                m.ratings.entries.chunked(4).forEach { chunk ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        chunk.forEach { (label, v) -> RatingDots(label, v, Modifier.weight(1f)) }
                        repeat(4 - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingDots(label: String, value: Int, modifier: Modifier) {
    val t = LocalOekg.current
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "$label $value of 5" },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 12.sp, color = t.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(5) { i ->
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(if (i < value) t.primary else t.neutralBg))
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

private fun timeLabel(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

/** "Mon, Oct 13 · 5:47 PM" */
private fun detailTitle(ms: Long): String =
    SimpleDateFormat(if (sameYear(ms)) "EEE, MMM d" else "EEE, MMM d, yyyy", Locale.getDefault()).format(Date(ms)) + " · " + timeLabel(ms)

private fun sameYear(ms: Long): Boolean {
    val a = Calendar.getInstance().apply { timeInMillis = ms }
    return a.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)
}

/** Today / Yesterday / "Sat, Oct 11". */
private fun dayLabel(ms: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val today = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val days = ((today.timeInMillis - day.timeInMillis + 43_200_000L) / 86_400_000L).toInt()
    return when (days) {
        0 -> "Today"
        1 -> "Yesterday"
        else -> SimpleDateFormat(if (sameYear(ms)) "EEE, MMM d" else "EEE, MMM d, yyyy", Locale.getDefault()).format(Date(ms))
    }
}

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
