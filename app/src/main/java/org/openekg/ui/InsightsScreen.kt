package org.openekg.ui

import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.openekg.EcgViewModel
import org.openekg.Screen
import org.openekg.data.Insights
import org.openekg.data.Measurement
import org.openekg.data.MeasureType
import org.openekg.data.bmiOf
import org.openekg.ui.theme.LocalEcgColors
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Grouping(val label: String) { RECORDING("Per reading"), DAY("Daily"), WEEK("Weekly") }
private data class Pt(val x: Long, val y: Double, val id: String?, val color: Color)

@Composable
fun InsightsScreen(vm: EcgViewModel) {
    val all by vm.recordings.collectAsState()
    val measures by vm.measurements.collectAsState()
    val profile by vm.profile.collectAsState()
    var tag by remember { mutableStateOf<String?>(null) }
    var periodDays by remember { mutableStateOf(0) }           // 0 = all time
    var grouping by remember { mutableStateOf(Grouping.RECORDING) }
    val tags = remember(all) { Insights.tags(all) }

    if (all.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text("Record a few ECGs to see insights.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val filtered = remember(all, tag, periodDays) {
        val cutoff = if (periodDays == 0) Long.MIN_VALUE else System.currentTimeMillis() - periodDays * 86_400_000L
        all.filter { m -> (tag == null || tag in m.tags) && m.startedAtMillis >= cutoff }
    }
    val d = remember(filtered) { Insights.summarize(filtered) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPdf by remember { mutableStateOf<java.io.File?>(null) }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val f = pendingPdf
        if (uri != null && f != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
        }
        pendingPdf = null
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Filters
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "All time", 7 to "7d", 30 to "30d", 90 to "90d").forEach { (days, lbl) ->
                FilterChip(selected = periodDays == days, onClick = { periodDays = days }, label = { Text(lbl) })
            }
        }
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tag == null, onClick = { tag = null }, label = { Text("All tags") })
                tags.forEach { t -> FilterChip(selected = tag == t, onClick = { tag = if (tag == t) null else t }, label = { Text(t) }) }
            }
        }

        if (d.count == 0) {
            Text("No recordings match the filter.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Summary", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Button(onClick = {
                scope.launch { pendingPdf = vm.insightsPdf(filtered); savePdf.launch("openekg-insights.pdf") }
            }) { Text("Export PDF") }
        }

        // Rich summary tiles
        val cs = MaterialTheme.colorScheme
        val ec = LocalEcgColors.current
        val colorFor: (String) -> Color = { r ->
            when (r) {
                "Normal sinus rhythm" -> ec.good
                "Bradycardia", "Tachycardia" -> ec.fair
                "Possible AFib" -> cs.error
                else -> cs.onSurfaceVariant
            }
        }
        val flagged = d.rhythmCounts.filter { it.first != "Normal sinus rhythm" && it.first != "Unclassified" }.sumOf { it.second }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("${d.count}", "readings", cs.primaryContainer, cs.onPrimaryContainer)
            Tile(d.avgHr?.let { "${it.roundToInt()}" + (d.stdHr?.let { s -> " ±${s.roundToInt()}" } ?: "") } ?: "—", "avg bpm", cs.tertiaryContainer, cs.onTertiaryContainer)
            Tile(d.medianHr?.let { "${it.roundToInt()}" } ?: "—", "median bpm", cs.secondaryContainer, cs.onSecondaryContainer)
            Tile(d.restingHr?.let { "${it.roundToInt()}" } ?: "—", "resting bpm", cs.primaryContainer, cs.onPrimaryContainer)
            Tile(if (d.minHr != null) "${d.minHr.roundToInt()}–${d.maxHr!!.roundToInt()}" else "—", "bpm range", cs.tertiaryContainer, cs.onTertiaryContainer)
            Tile("${(d.reliableFraction * 100).roundToInt()}%", "clean signal", cs.secondaryContainer, cs.onSecondaryContainer)
            if (d.rhythmCounts.any { it.first != "Unclassified" })
                Tile("$flagged", "flagged", if (flagged > 0) cs.errorContainer else cs.secondaryContainer,
                    if (flagged > 0) cs.onErrorContainer else cs.onSecondaryContainer)
        }
        d.firstMs?.let { Text("${fmtDate(it)} – ${fmtDate(d.lastMs!!)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

        // Heart-rate trend with grouping toggle
        Section("Heart rate over time")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Grouping.entries.forEach { g ->
                FilterChip(selected = grouping == g, onClick = { grouping = g }, label = { Text(g.label) })
            }
        }
        val series = when (grouping) {
            Grouping.RECORDING -> d.hrTrend.map { Pt(it.timeMs, it.hr, it.id, colorFor(it.rhythm)) }
            Grouping.DAY -> d.perDay.mapNotNull { b -> b.avgHr?.let { Pt(b.startMs, it, null, cs.primary) } }
            Grouping.WEEK -> d.perWeek.mapNotNull { b -> b.avgHr?.let { Pt(b.startMs, it, null, cs.primary) } }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                if (series.size < 2) {
                    Text("Not enough data for this grouping yet.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    TrendChart(series, d.avgHr, Modifier.fillMaxWidth().height(180.dp)
                        .semantics { contentDescription = "Heart rate trend, ${series.size} points" }) { id ->
                        vm.navigate(Screen.Detail(id))
                    }
                    if (grouping == Grouping.RECORDING) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LegendDot(ec.good, "Normal"); LegendDot(ec.fair, "Brady/Tachy"); LegendDot(cs.error, "AFib?")
                        }
                        Text("Dots are coloured by rhythm. Tap one to open that reading.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // HR distribution
        if (d.histogram.isNotEmpty()) {
            Section("Heart-rate distribution")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                HistogramChart(d.histogram, Modifier.fillMaxWidth().height(140.dp))
            } }
        }

        // Frequency
        if (d.perDay.isNotEmpty()) {
            Section("Readings per day")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                FrequencyChart(d.perDay, Modifier.fillMaxWidth().height(110.dp))
            } }
        }

        // Rhythm breakdown
        val rhythms = d.rhythmCounts.filter { it.first != "Unclassified" }
        if (rhythms.isNotEmpty()) {
            Section("Rhythm (experimental — not a diagnosis)")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val maxC = rhythms.maxOf { it.second }
                rhythms.forEach { (label, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.width(140.dp), style = MaterialTheme.typography.bodyMedium)
                        Bar(n.toFloat() / maxC, Modifier.weight(1f).height(16.dp), fill = colorFor(label))
                        Text("  $n", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } }
        }

        // Tags
        if (d.tagStats.isNotEmpty()) {
            Section("By tag")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val maxCount = d.tagStats.maxOf { it.count }
                d.tagStats.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.tag, Modifier.width(110.dp), style = MaterialTheme.typography.bodyMedium)
                        Bar(t.count.toFloat() / maxCount, Modifier.weight(1f).height(16.dp))
                        Text("  ${t.count}" + (t.avgHr?.let { " · ${it.roundToInt()} bpm" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } }
        }

        // Questionnaire vs HR
        val qs = d.questionnaireStats.filter { it.n >= 1 }
        if (qs.isNotEmpty()) {
            Section("Questionnaire vs heart rate")
            qs.forEach { q -> QuestionnaireCard(q) }
        }

        VitalsSection(measures, profile.imperial, profile.labMetric)

        Text("Insights are for personal interest only and are not a medical assessment.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VitalsSection(measures: List<Measurement>, imperial: Boolean, labMetric: Boolean) {
    if (measures.isEmpty()) return
    val heights = measures.filter { it.type == MeasureType.HEIGHT }.sortedBy { it.timeMs }
    fun heightAt(t: Long) = heights.lastOrNull { it.timeMs <= t }?.value ?: heights.firstOrNull()?.value
    fun seriesOf(type: MeasureType, conv: (Double) -> Double = { it }) =
        measures.filter { it.type == type }.sortedBy { it.timeMs }.map { it.timeMs to conv(it.value) }
    val cholF: (Double) -> Double = { if (labMetric) it / 38.67 else it }
    val trigF: (Double) -> Double = { if (labMetric) it / 88.57 else it }
    val gluF: (Double) -> Double = { if (labMetric) it / 18.0 else it }
    val lu = if (labMetric) "mmol/L" else "mg/dL"
    val weight = seriesOf(MeasureType.WEIGHT) { if (imperial) it * 2.2046226 else it }
    val bmi = measures.filter { it.type == MeasureType.WEIGHT }.sortedBy { it.timeMs }
        .mapNotNull { w -> bmiOf(heightAt(w.timeMs), w.value)?.let { w.timeMs to it } }
    val sys = seriesOf(MeasureType.SYSTOLIC); val dia = seriesOf(MeasureType.DIASTOLIC)
    val chol = seriesOf(MeasureType.CHOLESTEROL, cholF); val hdl = seriesOf(MeasureType.HDL, cholF); val ldl = seriesOf(MeasureType.LDL, cholF)
    val trig = seriesOf(MeasureType.TRIGLYCERIDES, trigF); val sugar = seriesOf(MeasureType.BLOOD_SUGAR, gluF)

    if (listOf(weight, bmi, sys, chol, hdl, ldl, trig, sugar).all { it.isEmpty() }) return
    Section("Vitals over time")
    VitalCard("Weight (${if (imperial) "lb" else "kg"})", weight)
    VitalCard("BMI", bmi)
    VitalCard("Blood pressure (mmHg)", sys, dia)
    VitalCard("Total cholesterol ($lu)", chol)
    VitalCard("HDL cholesterol ($lu)", hdl)
    VitalCard("LDL cholesterol ($lu)", ldl)
    VitalCard("Triglycerides ($lu)", trig)
    VitalCard("Blood sugar ($lu)", sugar)
}

@Composable
private fun VitalCard(title: String, series: List<Pair<Long, Double>>, series2: List<Pair<Long, Double>> = emptyList()) {
    if (series.isEmpty()) return
    val c1 = MaterialTheme.colorScheme.primary
    val c2 = MaterialTheme.colorScheme.tertiary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val last = series.last().second
                val latest = if (series2.isNotEmpty()) "${last.roundToInt()}/${series2.last().second.roundToInt()}"
                else if (last % 1.0 == 0.0) "${last.roundToInt()}" else "%.1f".format(last)
                Text(latest, style = MaterialTheme.typography.titleSmall, color = c1)
            }
            if (series.size >= 2 || series2.size >= 2) {
                MiniTrend(series, series2, c1, c2, Modifier.fillMaxWidth().height(110.dp))
            } else {
                Text("Add more readings to see a trend.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MiniTrend(s1: List<Pair<Long, Double>>, s2: List<Pair<Long, Double>>, c1: Color, c2: Color, modifier: Modifier) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val all = s1 + s2
        val lo = all.minOf { it.second }; val hi = all.maxOf { it.second }
        val yspan = (hi - lo).coerceAtLeast(1.0)
        val tMin = all.minOf { it.first }; val tMax = all.maxOf { it.first }
        val tspan = (tMax - tMin).coerceAtLeast(1L)
        val padL = 30f; val padB = 14f
        fun px(t: Long) = padL + (size.width - padL) * (t - tMin).toFloat() / tspan
        fun py(v: Double) = (size.height - padB) * (1 - (v - lo) / yspan).toFloat()
        val axisPaint = Paint().apply { color = axis.toArgb(); textSize = 18f; isAntiAlias = true }
        listOf(lo, (lo + hi) / 2, hi).forEach { v ->
            val y = py(v); drawLine(grid, Offset(padL, y), Offset(size.width, y), 1f)
            label(if (v % 1.0 == 0.0) "${v.roundToInt()}" else "%.1f".format(v), 0f, y + 5f, axisPaint)
        }
        label(fmtShort(tMin), padL, size.height, axisPaint)
        val end = fmtShort(tMax); label(end, size.width - axisPaint.measureText(end), size.height, axisPaint)
        fun draw(s: List<Pair<Long, Double>>, col: Color) {
            if (s.size < 2) { if (s.size == 1) drawCircle(col, 3f, Offset(px(s[0].first), py(s[0].second))); return }
            val path = Path()
            s.forEachIndexed { i, p -> val x = px(p.first); val y = py(p.second); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            drawPath(path, col, style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            s.forEach { drawCircle(col, 3f, Offset(px(it.first), py(it.second))) }
        }
        draw(s1, c1); draw(s2, c2)
    }
}

@Composable
private fun Tile(value: String, label: String, container: Color, onContainer: Color) {
    Card(Modifier.width(104.dp), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, color = onContainer)
            Text(label, style = MaterialTheme.typography.labelSmall, color = onContainer.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun Section(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

private fun DrawScope.label(text: String, x: Float, y: Float, paint: Paint) =
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)

@Composable
private fun TrendChart(points: List<Pt>, avg: Double?, modifier: Modifier, onOpen: (String) -> Unit) {
    val colors = LocalEcgColors.current
    val line = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    val padL = 34f; val padB = 18f; val padT = 6f
    Canvas(
        modifier.pointerInput(points) {
            detectTapGestures { tap ->
                val lo = (points.minOf { it.y } - 4).coerceAtLeast(0.0)
                val hi = points.maxOf { it.y } + 4
                val tMin = points.first().x; val tMax = points.last().x
                val span = (tMax - tMin).coerceAtLeast(1L)
                fun px(t: Long) = padL + (size.width - padL) * (t - tMin).toFloat() / span
                val nearest = points.filter { it.id != null }.minByOrNull { abs(px(it.x) - tap.x) }
                if (nearest?.id != null && abs(px(nearest.x) - tap.x) < 40f) onOpen(nearest.id)
            }
        }
    ) {
        val lo = (points.minOf { it.y } - 4).coerceAtLeast(0.0)
        val hi = points.maxOf { it.y } + 4
        val yspan = (hi - lo).coerceAtLeast(1.0)
        val tMin = points.first().x; val tMax = points.last().x
        val tspan = (tMax - tMin).coerceAtLeast(1L)
        val plotW = size.width - padL
        val plotH = size.height - padB - padT
        fun px(t: Long) = padL + plotW * (t - tMin).toFloat() / tspan
        fun py(v: Double) = padT + (plotH * (1 - (v - lo) / yspan)).toFloat()

        val axisPaint = Paint().apply { color = axis.toArgb(); textSize = 20f; isAntiAlias = true }
        // y gridlines + bpm labels
        listOf(lo, (lo + hi) / 2, hi).forEach { v ->
            val y = py(v)
            drawLine(colors.minor, Offset(padL, y), Offset(size.width, y), 1f)
            label("${v.roundToInt()}", 2f, y + 6f, axisPaint)
        }
        // average reference line
        avg?.let {
            val y = py(it)
            drawLine(line.copy(alpha = 0.4f), Offset(padL, y), Offset(size.width, y), 1.5f)
        }
        // x date labels (first / last)
        label(fmtShort(tMin), padL, size.height - 4f, axisPaint)
        val endLbl = fmtShort(tMax)
        label(endLbl, size.width - axisPaint.measureText(endLbl), size.height - 4f, axisPaint)
        // line + points
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = px(p.x); val y = py(p.y)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, line, style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEach { drawCircle(it.color, 4f, Offset(px(it.x), py(it.y))) }
    }
}

@Composable
private fun HistogramChart(bins: List<Insights.Bin>, modifier: Modifier) {
    val fill = MaterialTheme.colorScheme.tertiary
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val maxC = bins.maxOf { it.count }.coerceAtLeast(1)
        val padB = 18f
        val bw = size.width / bins.size
        val axisPaint = Paint().apply { color = axis.toArgb(); textSize = 18f; isAntiAlias = true; textAlign = Paint.Align.CENTER }
        bins.forEachIndexed { i, b ->
            val h = (size.height - padB) * b.count / maxC
            val x = i * bw
            drawRoundRect(fill, Offset(x + 2f, size.height - padB - h), androidx.compose.ui.geometry.Size(bw - 4f, h),
                CornerRadius(3f, 3f))
            if (i % 2 == 0) label("${b.lo}", x + bw / 2, size.height - 4f, axisPaint)
        }
    }
}

@Composable
private fun FrequencyChart(days: List<Insights.Bucket>, modifier: Modifier) {
    val fill = MaterialTheme.colorScheme.secondary
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val maxC = days.maxOf { it.count }.coerceAtLeast(1)
        val padB = 16f
        val bw = size.width / days.size
        val axisPaint = Paint().apply { color = axis.toArgb(); textSize = 18f; isAntiAlias = true }
        days.forEachIndexed { i, b ->
            val h = (size.height - padB) * b.count / maxC
            drawRoundRect(fill, Offset(i * bw + 1f, size.height - padB - h),
                androidx.compose.ui.geometry.Size((bw - 2f).coerceAtLeast(1f), h), CornerRadius(2f, 2f))
        }
        label(days.first().label, 0f, size.height - 2f, axisPaint)
        val last = days.last().label
        label(last, size.width - axisPaint.measureText(last), size.height - 2f, axisPaint)
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(10.dp)) { drawCircle(color) }
        Text(" $label", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Bar(frac: Float, modifier: Modifier, fill: Color = MaterialTheme.colorScheme.primary) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val r = size.height / 2
        drawRoundRect(track, size = size, cornerRadius = CornerRadius(r, r))
        if (frac > 0f) drawRoundRect(fill, size = size.copy(width = size.width * frac.coerceIn(0.02f, 1f)),
            cornerRadius = CornerRadius(r, r))
    }
}

@Composable
private fun QuestionnaireCard(q: Insights.QStat) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(q.metric, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(correlationLabel(q.correlation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (q.avgHrByRating.isEmpty()) {
                Text("Not enough answers yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxHr = q.avgHrByRating.values.max()
                (1..5).forEach { rating ->
                    val hr = q.avgHrByRating[rating]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$rating", Modifier.width(16.dp), style = MaterialTheme.typography.bodySmall)
                        Bar(if (hr != null) (hr / maxHr).toFloat() else 0f, Modifier.weight(1f).height(14.dp))
                        Text("  " + (hr?.let { "${it.roundToInt()} bpm" } ?: "—"), Modifier.width(64.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun correlationLabel(r: Double?): String {
    if (r == null) return "n/a"
    val dir = if (r > 0) "higher" else "lower"
    val strength = when (abs(r)) {
        in 0.0..0.2 -> "little relation"
        in 0.2..0.5 -> "weak: $dir HR"
        in 0.5..0.8 -> "moderate: $dir HR"
        else -> "strong: $dir HR"
    }
    return "r=${"%.2f".format(r)} · $strength"
}

private fun fmtDate(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
private fun fmtShort(ms: Long): String = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ms))
