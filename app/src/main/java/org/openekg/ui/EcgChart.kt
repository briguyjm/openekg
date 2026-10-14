package org.openekg.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.flow.StateFlow
import org.openekg.TraceBuffer
import org.openekg.ui.theme.EcgColors
import org.openekg.ui.theme.LocalEcgColors

/** Standard ECG paper scale. */
const val MM_PER_SEC = 25f
const val MM_PER_MV = 10f

/**
 * Draws ECG paper (1 mm / 5 mm grid at 25 mm/s, 10 mm/mV) scaled so [secondsAcross] fills the
 * width, then the samples [from, to) of [x]. [baselineMv] is drawn at [baselineFrac] of the height.
 */
fun DrawScope.drawEcg(
    x: FloatArray,
    from: Int,
    to: Int,
    fs: Int,
    secondsAcross: Float,
    colors: EcgColors,
    baselineMv: Float = 0f,
    baselineFrac: Float = 0.6f,
    peaks: IntArray? = null,
    quality: IntArray? = null,
    qualityWindowSamples: Int = 0,
    overlay: FloatArray? = null,
    overlayColor: androidx.compose.ui.graphics.Color? = null,
) {
    val pxPerMm = size.width / (secondsAcross * MM_PER_SEC)
    val pxPerMv = pxPerMm * MM_PER_MV
    val pxPerSample = pxPerMm * MM_PER_SEC / fs
    val y0 = size.height * baselineFrac

    drawRect(colors.paper)
    if (pxPerMm >= 3f) {
        var gx = 0f
        while (gx <= size.width) { drawLine(colors.minor, Offset(gx, 0f), Offset(gx, size.height), 1f); gx += pxPerMm }
        var gy = y0 % pxPerMm
        while (gy <= size.height) { drawLine(colors.minor, Offset(0f, gy), Offset(size.width, gy), 1f); gy += pxPerMm }
    }
    val major = pxPerMm * 5
    var gx = 0f
    while (gx <= size.width) { drawLine(colors.major, Offset(gx, 0f), Offset(gx, size.height), 1.5f); gx += major }
    var gy = y0 % major
    while (gy <= size.height) { drawLine(colors.major, Offset(0f, gy), Offset(size.width, gy), 1.5f); gy += major }

    // Shade stretches where the signal was weak (fair) or absent (none) behind the trace.
    if (quality != null && qualityWindowSamples > 0) {
        var i = from
        while (i < to) {
            val w = i / qualityWindowSamples
            val code = if (w < quality.size) quality[w] else 2
            val end = minOf(to, (w + 1) * qualityWindowSamples)
            if (code < 2) {
                val px0 = (i - from) * pxPerSample
                val col = if (code <= 0) colors.none else colors.fair
                drawRect(col.copy(alpha = 0.18f), Offset(px0, 0f), Size((end - i) * pxPerSample, size.height))
            }
            i = end
        }
    }

    if (to - from < 2) return
    val path = Path()
    for (i in from until to) {
        val px = (i - from) * pxPerSample
        val py = (y0 - (x[i] - baselineMv) * pxPerMv).coerceIn(-2f, size.height + 2f)
        if (i == from) path.moveTo(px, py) else path.lineTo(px, py)
    }
    // Optional comparison trace (e.g. the baseline beat), drawn beneath the main trace colour.
    if (overlay != null && overlayColor != null) {
        val op = Path()
        val n = minOf(overlay.size, to - from)
        for (i in 0 until n) {
            val px = i * pxPerSample
            val py = (y0 - (overlay[i] - baselineMv) * pxPerMv).coerceIn(-2f, size.height + 2f)
            if (i == 0) op.moveTo(px, py) else op.lineTo(px, py)
        }
        drawPath(op, overlayColor, style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    drawPath(path, colors.trace, style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))

    peaks?.forEach { p ->
        if (p in from until to) {
            val px = (p - from) * pxPerSample
            drawLine(colors.marker, Offset(px, 0f), Offset(px, pxPerMm * 2.5f), 3f)
        }
    }
}

/** Scrolling live trace of the last [secondsAcross] seconds. */
@Composable
fun LiveEcgChart(trace: TraceBuffer, version: StateFlow<Long>, fs: Int, secondsAcross: Float, modifier: Modifier) {
    val colors = LocalEcgColors.current
    val v by version.collectAsState()
    val buf = remember(secondsAcross) { FloatArray((secondsAcross * fs).toInt()) }
    Canvas(modifier) {
        @Suppress("UNUSED_EXPRESSION") v // redraw on every new block
        val n = trace.snapshot(buf)
        drawEcg(buf, 0, n, fs, secondsAcross, colors)
    }
}
