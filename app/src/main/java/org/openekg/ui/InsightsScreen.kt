package org.openekg.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openekg.EcgViewModel
import org.openekg.data.Insights
import org.openekg.ui.theme.LocalEcgColors
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun InsightsScreen(vm: EcgViewModel) {
    val list by vm.recordings.collectAsState()
    val d = remember(list) { Insights.summarize(list) }

    if (d.count == 0) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text("Record a few ECGs to see insights.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Summary tiles
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("${d.count}", "recordings")
            Tile(d.avgHr?.let { "${it.roundToInt()}" } ?: "—", "avg bpm")
            Tile(if (d.minHr != null && d.maxHr != null) "${d.minHr.roundToInt()}–${d.maxHr.roundToInt()}" else "—", "bpm range")
            Tile("${(d.reliableFraction * 100).roundToInt()}%", "reliable")
        }
        d.firstMs?.let { first ->
            Text("From ${fmtDate(first)} to ${fmtDate(d.lastMs!!)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (d.hrTrend.size >= 2) {
            Section("Heart rate over time")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    HrTrendChart(d.hrTrend, Modifier.fillMaxWidth().height(160.dp))
                }
            }
        }

        if (d.tagStats.isNotEmpty()) {
            Section("By tag")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val maxCount = d.tagStats.maxOf { it.count }
                    d.tagStats.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.tag, Modifier.width(110.dp), style = MaterialTheme.typography.bodyMedium)
                            Bar(t.count.toFloat() / maxCount, Modifier.weight(1f).height(16.dp))
                            Text(
                                "  ${t.count}" + (t.avgHr?.let { " · ${it.roundToInt()} bpm" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        val qs = d.questionnaireStats.filter { it.n >= 1 }
        if (qs.isNotEmpty()) {
            Section("Questionnaire vs heart rate")
            qs.forEach { q -> QuestionnaireCard(q) }
        }

        Text(
            "Insights are for personal interest only and are not a medical assessment.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Tile(value: String, label: String) {
    Card(Modifier.width(80.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Section(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun HrTrendChart(points: List<Insights.Point>, modifier: Modifier) {
    val colors = LocalEcgColors.current
    val onSurface = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val lo = (points.minOf { it.hr } - 5).coerceAtLeast(0.0)
        val hi = points.maxOf { it.hr } + 5
        val span = (hi - lo).coerceAtLeast(1.0)
        val n = points.size
        fun px(i: Int) = size.width * i / (n - 1)
        fun py(hr: Double) = (size.height * (1 - (hr - lo) / span)).toFloat()
        // gridlines at lo, mid, hi
        listOf(lo, (lo + hi) / 2, hi).forEach { v ->
            val y = py(v)
            drawLine(colors.minor, Offset(0f, y), Offset(size.width, y), 1f)
        }
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = px(i); val y = py(p.hr)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, line, style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEachIndexed { i, p -> drawCircle(line, 3.5f, Offset(px(i), py(p.hr))) }
    }
}

@Composable
private fun Bar(frac: Float, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val r = size.height / 2
        drawRoundRect(track, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        if (frac > 0f) drawRoundRect(
            fill, size = size.copy(width = size.width * frac.coerceIn(0.02f, 1f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
        )
    }
}

@Composable
private fun QuestionnaireCard(q: Insights.QStat) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(q.metric, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(correlationLabel(q.correlation), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (q.avgHrByRating.isEmpty()) {
                Text("Not enough answers yet.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxHr = q.avgHrByRating.values.max()
                (1..5).forEach { rating ->
                    val hr = q.avgHrByRating[rating]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$rating", Modifier.width(16.dp), style = MaterialTheme.typography.bodySmall)
                        Bar(if (hr != null) (hr / maxHr).toFloat() else 0f, Modifier.weight(1f).height(14.dp))
                        Text("  " + (hr?.let { "${it.roundToInt()} bpm" } ?: "—"),
                            Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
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
