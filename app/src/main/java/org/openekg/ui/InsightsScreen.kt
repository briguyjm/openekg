package org.openekg.ui

import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import org.openekg.ui.theme.LocalOekg
import org.openekg.ui.theme.MonoFamily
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
private data class Pt(val x: Long, val y: Double, val id: String?, val color: Color, val flagged: Boolean = false)

@Composable
fun InsightsScreen(vm: EcgViewModel) {
    val t = LocalOekg.current
    val all by vm.recordings.collectAsState()
    val measures by vm.measurements.collectAsState()
    val profile by vm.profile.collectAsState()
    var tag by remember { mutableStateOf<String?>(null) }
    var periodDays by remember { mutableStateOf(0) }           // 0 = all time
    var grouping by remember { mutableStateOf(Grouping.RECORDING) }
    var tagMenu by remember { mutableStateOf(false) }
    val tags = remember(all) { Insights.tags(all) }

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

    Column(Modifier.fillMaxSize()) {
        TabHeader("Insights") {
            if (d.count > 0) HeaderIcon(OIcons.Download, "Export insights as PDF") {
                scope.launch { pendingPdf = vm.insightsPdf(filtered); savePdf.launch("openekg-insights.pdf") }
            }
        }
        if (all.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("Record a few ECGs to see insights.", color = t.ink2)
            }
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PeriodSelector(periodDays, { periodDays = it }, Modifier.weight(1f))
                if (tags.isNotEmpty()) Box {
                    Row(
                        Modifier.height(42.dp).clip(RoundedCornerShape(10.dp)).background(t.surface)
                            .border(1.dp, t.line2, RoundedCornerShape(10.dp)).clickable { tagMenu = true }
                            .padding(start = 14.dp, end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tag ?: "All tags", fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        Icon(OIcons.ChevronDown, null, Modifier.size(18.dp), tint = t.ink)
                    }
                    DropdownMenu(expanded = tagMenu, onDismissRequest = { tagMenu = false }) {
                        DropdownMenuItem(text = { Text("All tags") }, onClick = { tag = null; tagMenu = false })
                        tags.forEach { tg -> DropdownMenuItem(text = { Text(tg) }, onClick = { tag = tg; tagMenu = false }) }
                    }
                }
            }

            if (d.count == 0) {
                Text("No recordings match the filter.", color = t.ink2)
                return@Column
            }

            val range = d.firstMs?.let { "${fmtMonthDay(it)} – ${fmtMonthDay(d.lastMs!!)}" } ?: ""
            d.restingHr?.let { rhr ->
                val restingN = filtered.count { m -> m.heartRateReliable && m.heartRateBpm != null && m.tags.any { it.equals("Resting", true) } }
                OCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Resting heart rate", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.ink3)
                        BigNumber("${rhr.roundToInt()}", "bpm", size = 52)
                        Text(
                            (if (restingN > 0) "Median of $restingN reading${if (restingN == 1) "" else "s"} tagged Resting"
                            else "Estimated from your lowest readings — tag calm readings Resting to sharpen it") + " · $range",
                            fontSize = 13.sp, color = t.ink2,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Readings", "${d.count}", Modifier.weight(1f))
                    StatTile("Average", d.avgHr?.let { "${it.roundToInt()} bpm" } ?: "—", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Range", if (d.minHr != null) "${d.minHr.roundToInt()}–${d.maxHr!!.roundToInt()}" else "—", Modifier.weight(1f))
                    StatTile("Clean signal", "${(d.reliableFraction * 100).roundToInt()}%", Modifier.weight(1f))
                }
            }

            val flaggedKinds = d.rhythmCounts.filter { it.first in FLAGGED_RHYTHMS }
            val flagged = flaggedKinds.sumOf { it.second }
            if (flagged > 0) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.warnBg)
                        .clickable { vm.openFlaggedHistory() }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(OIcons.Warning, null, Modifier.size(22.dp), tint = t.warnFg)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("$flagged reading${if (flagged == 1) "" else "s"} flagged", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = t.warnFg)
                        Text(flaggedKinds.joinToString(" · ") { "${it.second} ${it.first.lowercase().replace("afib", "AFib")}" },
                            fontSize = 13.sp, color = t.warnFg)
                    }
                    Icon(OIcons.Chevron, "Show flagged readings", Modifier.size(20.dp), tint = t.warnFg)
                }
            }

            // Heart-rate trend
            val series = when (grouping) {
                Grouping.RECORDING -> d.hrTrend.map { Pt(it.timeMs, it.hr, it.id, rhythmDot(it.rhythm), it.rhythm in FLAGGED_RHYTHMS) }
                Grouping.DAY -> d.perDay.mapNotNull { b -> b.avgHr?.let { Pt(b.startMs, it, null, t.primary) } }
                Grouping.WEEK -> d.perWeek.mapNotNull { b -> b.avgHr?.let { Pt(b.startMs, it, null, t.primary) } }
            }
            OCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    CardTitle("Heart rate over time", Modifier.weight(1f))
                    if (grouping == Grouping.RECORDING && series.size >= 2) Text("tap a dot to open", fontSize = 12.sp, color = t.ink2)
                }
                Segmented(Grouping.entries.map { it to it.label }, grouping, { grouping = it })
                if (series.size < 2) {
                    Text("Not enough data for this grouping yet.", fontSize = 13.sp, color = t.ink2)
                } else {
                    TrendChart(series, d.avgHr, Modifier.fillMaxWidth().height(180.dp)
                        .semantics { contentDescription = "Heart rate trend, ${series.size} points" + (d.avgHr?.let { ", average ${it.roundToInt()} bpm" } ?: "") }) { id ->
                        vm.navigate(Screen.Detail(id))
                    }
                    if (grouping == Grouping.RECORDING) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LegendDot(t.good, "Normal sinus"); LegendDot(t.warn, "Brady / tachycardia"); LegendDot(t.bad, "Possible AFib")
                        }
                    }
                }
            }

            // Heart rate by tag
            val tagRows = d.tagStats.filter { it.avgHr != null }
            if (tagRows.isNotEmpty()) {
                OCard(Modifier.fillMaxWidth()) {
                    CardTitle("Heart rate by tag")
                    tagRows.forEach { ts ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.width(112.dp)) {
                                Text(ts.tag, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Text(" · ${ts.count}", fontSize = 12.sp, color = t.ink2, modifier = Modifier.padding(top = 2.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Bar(((ts.avgHr!! - 40) / 70).toFloat(), Modifier.weight(1f).height(10.dp))
                            Text("${ts.avgHr.roundToInt()} bpm", Modifier.width(66.dp), fontFamily = MonoFamily, fontSize = 14.sp,
                                textAlign = TextAlign.End)
                        }
                    }
                }
            }

            // Questionnaire vs HR
            val qs = d.questionnaireStats.filter { it.avgHrByRating.isNotEmpty() }
            if (qs.isNotEmpty()) {
                val allHr = qs.flatMap { it.avgHrByRating.values }
                val lo = allHr.min(); val hi = allHr.max()
                OCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CardTitle("How you felt vs. heart rate")
                        Text("Average bpm at each answer, 1 → 5", fontSize = 13.sp, color = t.ink2)
                    }
                    qs.forEach { q -> QuestionnaireRow(q, lo, hi) }
                }
            }

            if (d.histogram.isNotEmpty()) {
                OCard(Modifier.fillMaxWidth()) {
                    CardTitle("Heart-rate distribution")
                    HistogramChart(d.histogram, Modifier.fillMaxWidth().height(140.dp))
                }
            }
            if (d.perDay.isNotEmpty()) {
                OCard(Modifier.fillMaxWidth()) {
                    CardTitle("Readings per day")
                    FrequencyChart(d.perDay, Modifier.fillMaxWidth().height(110.dp))
                }
            }
            val rhythms = d.rhythmCounts.filter { it.first != "Unclassified" }
            if (rhythms.isNotEmpty()) {
                OCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CardTitle("Rhythm labels")
                        Text("Experimental — not a diagnosis", fontSize = 13.sp, color = t.ink2)
                    }
                    val maxC = rhythms.maxOf { it.second }
                    rhythms.forEach { (label, n) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.width(150.dp), fontSize = 14.sp)
                            Bar(n.toFloat() / maxC, Modifier.weight(1f).height(10.dp), fill = rhythmDot(label))
                            Text("$n", Modifier.width(36.dp), fontFamily = MonoFamily, fontSize = 14.sp, textAlign = TextAlign.End)
                        }
                    }
                }
            }

            VitalsSection(measures, profile.imperial, profile.labMetric)

            Text("For personal interest only — not a medical assessment.", fontSize = 12.sp, lineHeight = 17.sp, color = t.ink2)
        }
    }
}

private val FLAGGED_RHYTHMS = setOf("Bradycardia", "Tachycardia", "Possible AFib")

@Composable
private fun rhythmDot(rhythm: String): Color {
    val t = LocalOekg.current
    return when (rhythm) {
        "Normal sinus rhythm" -> t.good
        "Bradycardia", "Tachycardia" -> t.warn
        "Possible AFib" -> t.bad
        else -> t.ink2
    }
}

@Composable
private fun PeriodSelector(days: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val t = LocalOekg.current
    Row(modifier.height(IntrinsicSize.Min).clip(RoundedCornerShape(10.dp)).background(t.surface).border(1.dp, t.line2, RoundedCornerShape(10.dp))) {
        listOf(7 to "7d", 30 to "30d", 90 to "90d", 0 to "All").forEach { (v, label) ->
            val on = v == days
            Box(
                Modifier.weight(1f).height(40.dp).background(if (on) t.invBg else t.surface).clickable { onSelect(v) },
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) t.invFg else t.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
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
    Text("Vitals over time", Modifier.padding(start = 4.dp, top = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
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
    val t = LocalOekg.current
    OCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.ink3)
            val last = series.last().second
            val latest = if (series2.isNotEmpty()) "${last.roundToInt()}/${series2.last().second.roundToInt()}"
            else if (last % 1.0 == 0.0) "${last.roundToInt()}" else "%.1f".format(last)
            Text(latest, fontFamily = MonoFamily, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
        if (series.size >= 2 || series2.size >= 2) {
            MiniTrend(series, series2, t.primary, t.record, Modifier.fillMaxWidth().height(110.dp))
        } else {
            Text("Add more readings to see a trend.", fontSize = 12.sp, color = t.ink2)
        }
    }
}

@Composable
private fun MiniTrend(s1: List<Pair<Long, Double>>, s2: List<Pair<Long, Double>>, c1: Color, c2: Color, modifier: Modifier) {
    val grid = LocalOekg.current.line
    val axis = LocalOekg.current.ink2
    val tf = rememberPlexMono()
    Canvas(modifier) {
        val all = s1 + s2
        val lo = all.minOf { it.second }; val hi = all.maxOf { it.second }
        val yspan = (hi - lo).coerceAtLeast(1.0)
        val tMin = all.minOf { it.first }; val tMax = all.maxOf { it.first }
        val tspan = (tMax - tMin).coerceAtLeast(1L)
        val padL = 30f; val padB = 14f
        fun px(t: Long) = padL + (size.width - padL) * (t - tMin).toFloat() / tspan
        fun py(v: Double) = (size.height - padB) * (1 - (v - lo) / yspan).toFloat()
        val axisPaint = monoPaint(axis, 10.dp.toPx(), tf)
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

private fun DrawScope.label(text: String, x: Float, y: Float, paint: Paint) =
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)

private fun monoPaint(color: Color, px: Float, tf: android.graphics.Typeface?, align: Paint.Align = Paint.Align.LEFT) = Paint().apply {
    this.color = color.toArgb(); textSize = px; isAntiAlias = true; typeface = tf ?: android.graphics.Typeface.MONOSPACE; textAlign = align
}

/** IBM Plex Mono as a platform Typeface, for axis labels drawn on the native canvas. */
@Composable
private fun rememberPlexMono(): android.graphics.Typeface? {
    val ctx = LocalContext.current
    return remember { runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, org.openekg.R.font.ibm_plex_mono_regular) }.getOrNull() }
}

/** Gridline step and bounds that land on round bpm values. */
private fun niceRange(lo: Double, hi: Double): Triple<Double, Double, Double> {
    val step = if (hi - lo > 50) 20.0 else 10.0
    val a = kotlin.math.floor(lo / step) * step
    var b = kotlin.math.ceil(hi / step) * step
    if (b <= a) b = a + step
    return Triple(a.coerceAtLeast(0.0), b, step)
}

@Composable
private fun TrendChart(points: List<Pt>, avg: Double?, modifier: Modifier, onOpen: (String) -> Unit) {
    val t = LocalOekg.current
    val gridCol = t.line
    val axis = t.ink2
    val padLdp = 30.dp; val padBdp = 18.dp; val padTdp = 8.dp
    val (lo, hi, step) = remember(points) { niceRange(points.minOf { it.y }, points.maxOf { it.y }) }
    val tMin = points.minOf { it.x }; val tMax = points.maxOf { it.x }
    val tspan = (tMax - tMin).coerceAtLeast(1L)
    val tf = rememberPlexMono()
    Canvas(
        modifier.pointerInput(points) {
            detectTapGestures { tap ->
                val padL = padLdp.toPx(); val padB = padBdp.toPx(); val padT = padTdp.toPx()
                fun px(x: Long) = padL + (size.width - padL - 6.dp.toPx()) * (x - tMin).toFloat() / tspan
                fun py(v: Double) = padT + ((size.height - padB - padT) * (1 - (v - lo) / (hi - lo))).toFloat()
                val nearest = points.filter { it.id != null }
                    .minByOrNull { val dx = px(it.x) - tap.x; val dy = py(it.y) - tap.y; dx * dx + dy * dy }
                if (nearest?.id != null && abs(px(nearest.x) - tap.x) < 24.dp.toPx()) onOpen(nearest.id)
            }
        }
    ) {
        val padL = padLdp.toPx(); val padB = padBdp.toPx(); val padT = padTdp.toPx()
        val plotW = size.width - padL - 6.dp.toPx()
        val plotH = size.height - padB - padT
        fun px(x: Long) = padL + plotW * (x - tMin).toFloat() / tspan
        fun py(v: Double) = padT + (plotH * (1 - (v - lo) / (hi - lo))).toFloat()

        val axisPaint = monoPaint(axis, 10.dp.toPx(), tf)
        var g = lo
        while (g <= hi + 0.01) {
            val y = py(g)
            drawLine(gridCol, Offset(padL, y), Offset(size.width, y), 1.dp.toPx())
            label("${g.roundToInt()}", 0f, y + 3.5.dp.toPx(), axisPaint)
            g += step
        }
        avg?.let {
            val y = py(it)
            drawLine(t.primary, Offset(padL, y), Offset(size.width, y), 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
            label("avg ${it.roundToInt()}", size.width, y - 4.dp.toPx(), monoPaint(t.primary, 10.dp.toPx(), tf, Paint.Align.RIGHT))
        }
        val yLbl = size.height - 2.dp.toPx()
        label(fmtMonthDay(tMin), padL, yLbl, axisPaint)
        label(fmtMonthDay(tMin + tspan / 2), padL + plotW / 2, yLbl, monoPaint(axis, 10.dp.toPx(), tf, Paint.Align.CENTER))
        label(fmtMonthDay(tMax), size.width, yLbl, monoPaint(axis, 10.dp.toPx(), tf, Paint.Align.RIGHT))
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = px(p.x); val y = py(p.y)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, t.line2, style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round))
        points.forEach {
            val r = (if (it.flagged) 5.5f else 4f).dp.toPx()
            val c = Offset(px(it.x), py(it.y))
            drawCircle(t.surface, r + 1.5.dp.toPx(), c)
            drawCircle(it.color, r, c)
        }
    }
}

@Composable
private fun HistogramChart(bins: List<Insights.Bin>, modifier: Modifier) {
    val fill = LocalOekg.current.primary
    val axis = LocalOekg.current.ink2
    val tf = rememberPlexMono()
    Canvas(modifier) {
        val maxC = bins.maxOf { it.count }.coerceAtLeast(1)
        val padB = 18f
        val bw = size.width / bins.size
        val axisPaint = monoPaint(axis, 10.dp.toPx(), tf, Paint.Align.CENTER)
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
    val fill = LocalOekg.current.primary
    val axis = LocalOekg.current.ink2
    val tf = rememberPlexMono()
    Canvas(modifier) {
        val maxC = days.maxOf { it.count }.coerceAtLeast(1)
        val padB = 16f
        val bw = size.width / days.size
        val axisPaint = monoPaint(axis, 10.dp.toPx(), tf)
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
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.sp, color = LocalOekg.current.ink3)
    }
}

@Composable
private fun Bar(frac: Float, modifier: Modifier, fill: Color = LocalOekg.current.primary) {
    val track = LocalOekg.current.neutralBg
    Canvas(modifier) {
        val r = size.height / 2
        drawRoundRect(track, size = size, cornerRadius = CornerRadius(r, r))
        if (frac > 0f) drawRoundRect(fill, size = size.copy(width = size.width * frac.coerceIn(0.04f, 1f)),
            cornerRadius = CornerRadius(r, r))
    }
}

/** One questionnaire metric: five mini bars (avg bpm at answers 1–5) and a plain-words link strength. */
@Composable
private fun QuestionnaireRow(q: Insights.QStat, lo: Double, hi: Double) {
    val t = LocalOekg.current
    val (text, color) = linkLabel(q.correlation)
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "${q.metric}: $text" }, verticalAlignment = Alignment.Bottom) {
        Text(q.metric, Modifier.width(84.dp).padding(bottom = 2.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.weight(1f).height(34.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            (1..5).forEach { rating ->
                val hr = q.avgHrByRating[rating]
                val h = when {
                    hr == null -> 4.dp
                    hi - lo < 1 -> 20.dp
                    else -> (6 + (hr - lo) / (hi - lo) * 28).dp
                }
                Box(Modifier.weight(1f).height(h).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                    .background(if (hr == null) t.line else t.primary))
            }
        }
        Text(text, Modifier.width(100.dp).padding(bottom = 2.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            color = color, textAlign = TextAlign.End)
    }
}

@Composable
private fun linkLabel(r: Double?): Pair<String, Color> {
    val t = LocalOekg.current
    if (r == null) return "Too few answers" to t.ink2
    val arrow = if (r > 0) "↑" else "↓"
    return when (abs(r)) {
        in 0.0..0.2 -> "No clear link" to t.ink2
        in 0.2..0.5 -> "Weak $arrow" to t.ink3
        in 0.5..0.8 -> "Moderate $arrow" to t.primary
        else -> "Strong $arrow" to t.primary
    }
}

private fun fmtDate(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
private fun fmtMonthDay(ms: Long): String = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(Date(ms))
private fun fmtShort(ms: Long): String = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ms))
