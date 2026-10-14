package org.openekg.data

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders a printable one-page (or more) ECG report to a PDF, in the style of a clinical strip:
 * the filtered Lead I on a 25 mm/s, 10 mm/mV grid across several rows, with heart rate, date,
 * tags, questionnaire answers, and notes. US Letter, 72 pt/inch so the grid is true to scale.
 */
object PdfReport {
    private const val PAGE_W = 612f          // 8.5 in
    private const val PAGE_H = 792f          // 11 in
    private const val MARGIN = 36f           // 0.5 in
    private const val PT_PER_MM = 72f / 25.4f
    private const val MM_PER_S = 25f
    private const val MM_PER_MV = 10f
    private const val ROW_SECONDS = 7f       // fits the usable width with margin
    private const val ROW_H = 150f           // points per strip row
    private const val ROW_GAP = 10f

    fun build(context: Context, meta: RecordingMeta, filtered: FloatArray, outDir: File): File {
        val doc = PdfDocument()
        val fs = meta.sampleRate
        val perRow = (ROW_SECONDS * fs).toInt()
        val rows = max(1, (meta.sampleCount + perRow - 1) / perRow)

        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), 1).create())
        var c = page.canvas
        var y = MARGIN

        y = header(c, meta, y)
        val winSamples = (meta.qualityWindowSec * fs).toInt().coerceAtLeast(1)

        for (row in 0 until rows) {
            if (y + ROW_H > PAGE_H - MARGIN) {
                doc.finishPage(page)
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(),
                    doc.pages.size + 1).create())
                c = page.canvas
                y = MARGIN
            }
            val from = row * perRow
            val to = min(meta.sampleCount, from + perRow)
            drawStrip(c, filtered, from, to, fs, MARGIN, y, PAGE_W - 2 * MARGIN, ROW_H,
                meta.rPeaks, meta.qualityCodes, winSamples, "${row * ROW_SECONDS.toInt()} s", showCal = row == 0)
            y += ROW_H + ROW_GAP
        }

        y = annotations(c, meta, y)
        footer(c)

        doc.finishPage(page)
        outDir.mkdirs()
        val file = File(outDir, "openekg-${meta.id}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun header(c: android.graphics.Canvas, m: RecordingMeta, top: Float): Float {
        val title = Paint().apply { color = Color.BLACK; textSize = 18f; isFakeBoldText = true; isAntiAlias = true }
        val body = Paint().apply { color = Color.DKGRAY; textSize = 10f; isAntiAlias = true }
        val big = Paint().apply { color = Color.BLACK; textSize = 15f; isFakeBoldText = true; isAntiAlias = true }
        var y = top + 16
        c.drawText("OpenEKG — ECG Report", MARGIN, y, title)
        y += 18
        c.drawText(DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT)
            .format(Date(m.startedAtMillis)), MARGIN, y, body)
        y += 16
        val hr = m.heartRateBpm?.let { "${it.toInt()} bpm" + if (!m.heartRateReliable) " (approx.)" else "" } ?: "—"
        c.drawText(hr, MARGIN, y + 2, big)
        c.drawText("   ·   ${m.rPeaks.size} beats   ·   ${"%.0f".format(Locale.US, m.durationSec)} s" +
            "   ·   Lead I   ·   signal ${(m.goodSignalFraction * 100).toInt()}% good",
            MARGIN + 70, y, body)
        y += 14
        if (m.rhythm != "Unclassified") {
            c.drawText("Rhythm (experimental, not a diagnosis): ${m.rhythm}", MARGIN, y, body); y += 13
        }
        m.health?.takeIf { !it.isEmpty }?.let { h ->
            for (line in wrap("Patient: ${h.summaryLine()}", 95)) { c.drawText(line, MARGIN, y, body); y += 12 }
            if (h.medications.isNotEmpty()) { c.drawText("Medications: ${h.medications.joinToString(", ")}", MARGIN, y, body); y += 12 }
            if (h.medAllergies.isNotEmpty()) { c.drawText("Allergies: ${h.medAllergies.joinToString(", ")}", MARGIN, y, body); y += 12 }
        }
        c.drawText("25 mm/s · 10 mm/mV · ${m.filters}", MARGIN, y, body)
        return y + 8
    }

    private fun drawStrip(
        c: android.graphics.Canvas, x: FloatArray, from: Int, to: Int, fs: Int,
        left: Float, top: Float, w: Float, h: Float, peaks: IntArray,
        quality: IntArray, winSamples: Int, rowLabel: String, showCal: Boolean = false,
    ) {
        val pxPerMm = w / (ROW_SECONDS * MM_PER_S)
        val pxPerMv = pxPerMm * MM_PER_MV
        val pxPerSample = pxPerMm * MM_PER_S / fs
        val baseY = top + h * 0.55f

        val minor = Paint().apply { color = Color.rgb(246, 211, 207); strokeWidth = 0.4f }
        val major = Paint().apply { color = Color.rgb(232, 163, 156); strokeWidth = 0.9f }
        val weak = Paint().apply { color = Color.argb(70, 249, 168, 37) }
        val none = Paint().apply { color = Color.argb(70, 120, 120, 120) }
        val trace = Paint().apply { color = Color.BLACK; strokeWidth = 1.1f; isAntiAlias = true; style = Paint.Style.STROKE }
        val mark = Paint().apply { color = Color.rgb(198, 40, 40); strokeWidth = 1f }
        val lab = Paint().apply { color = Color.GRAY; textSize = 7f }

        // quality shading
        if (quality.isNotEmpty()) {
            var i = from
            while (i < to) {
                val wIdx = i / winSamples
                val code = if (wIdx < quality.size) quality[wIdx] else 2
                val end = min(to, (wIdx + 1) * winSamples)
                if (code < 2) {
                    val x0 = left + (i - from) * pxPerSample
                    c.drawRect(x0, top, x0 + (end - i) * pxPerSample, top + h, if (code <= 0) none else weak)
                }
                i = end
            }
        }
        // grid
        var gx = left
        while (gx <= left + w) { c.drawLine(gx, top, gx, top + h, minor); gx += pxPerMm }
        var gy = top; while (gy <= top + h) { c.drawLine(left, gy, left + w, gy, minor); gy += pxPerMm }
        gx = left; while (gx <= left + w) { c.drawLine(gx, top, gx, top + h, major); gx += pxPerMm * 5 }
        var yy = top; while (yy <= top + h) { c.drawLine(left, yy, left + w, yy, major); yy += pxPerMm * 5 }

        // trace (centre each row on its median so baseline wander doesn't clip)
        val base = median(x, from, to)
        val path = android.graphics.Path()
        for (i in from until to) {
            val px = left + (i - from) * pxPerSample
            val py = (baseY - (x[i] - base) * pxPerMv).coerceIn(top, top + h)
            if (i == from) path.moveTo(px, py) else path.lineTo(px, py)
        }
        c.drawPath(path, trace)
        peaks.forEach { p -> if (p in from until to) {
            val px = left + (p - from) * pxPerSample
            c.drawLine(px, top, px, top + pxPerMm * 2.5f, mark)
        } }
        // Standard 1 mV calibration mark at the start of the first row.
        if (showCal) {
            val calX = left + 3f
            val cap = pxPerMm * 1.5f
            c.drawLine(calX, baseY, calX, baseY - pxPerMv, trace)              // vertical 1 mV
            c.drawLine(calX, baseY, calX + cap, baseY, trace)                  // bottom cap
            c.drawLine(calX, baseY - pxPerMv, calX + cap, baseY - pxPerMv, trace)  // top cap
            c.drawText("1 mV", calX + cap + 2f, baseY - pxPerMv / 2f, Paint().apply { color = Color.DKGRAY; textSize = 7f; isAntiAlias = true })
        }
        // Row time label with a small paper-coloured backdrop so it clears the grid and trace.
        val labW = lab.measureText(rowLabel)
        c.drawRect(left + 2, top + 2, left + 6 + labW, top + 13, Paint().apply { color = Color.rgb(255, 247, 246) })
        c.drawText(rowLabel, left + 4, top + 11, lab)
    }

    private fun annotations(c: android.graphics.Canvas, m: RecordingMeta, top: Float): Float {
        var y = top + 10
        val head = Paint().apply { color = Color.BLACK; textSize = 11f; isFakeBoldText = true; isAntiAlias = true }
        val body = Paint().apply { color = Color.DKGRAY; textSize = 10f; isAntiAlias = true }
        if (m.tags.isEmpty() && m.ratings.isEmpty() && m.notes.isBlank()) return y
        c.drawText("Details", MARGIN, y, head); y += 14
        if (m.tags.isNotEmpty()) { c.drawText("Tags: ${m.tags.joinToString(", ")}", MARGIN, y, body); y += 13 }
        if (m.ratings.isNotEmpty()) {
            c.drawText(m.ratings.entries.joinToString("   ") { "${it.key} ${it.value}/5" }, MARGIN, y, body); y += 13
        }
        if (m.notes.isNotBlank()) {
            for (line in wrap(m.notes, 95)) { c.drawText(line, MARGIN, y, body); y += 12 }
        }
        return y
    }

    private fun footer(c: android.graphics.Canvas) {
        val p = Paint().apply { color = Color.GRAY; textSize = 8f; isAntiAlias = true }
        c.drawText("Generated by OpenEKG. Not a medical device — for personal record-keeping only.",
            MARGIN, PAGE_H - MARGIN + 10, p)
    }

    // ---- Insights / bundle reports -------------------------------------------------------------

    private class Pager(val doc: PdfDocument) {
        var page = doc.startPage(info(1)); private set
        var y = MARGIN
        val c get() = page.canvas
        fun ensure(space: Float) { if (y + space > PAGE_H - MARGIN) newPage() }
        fun newPage() { doc.finishPage(page); page = doc.startPage(info(doc.pages.size + 1)); y = MARGIN }
        fun finish() { footer(page.canvas); doc.finishPage(page) }
        private fun info(n: Int) = PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), n).create()
    }

    private fun paint(size: Float, color: Int = Color.BLACK, bold: Boolean = false) =
        Paint().apply { this.color = color; textSize = size; isFakeBoldText = bold; isAntiAlias = true }

    /** Insights summary report over [metas] (no per-recording strips). */
    fun buildInsightsReport(context: Context, metas: List<RecordingMeta>, outDir: File): File {
        val doc = PdfDocument()
        val p = Pager(doc)
        drawInsights(p, metas)
        p.finish()
        outDir.mkdirs()
        val file = File(outDir, "openekg-insights.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    /** Combined report: an insights cover, then each recording's strip. [items] = meta to filtered signal. */
    fun buildBundleReport(context: Context, items: List<Pair<RecordingMeta, FloatArray>>, outDir: File): File {
        val doc = PdfDocument()
        val p = Pager(doc)
        drawInsights(p, items.map { it.first })
        items.sortedBy { it.first.startedAtMillis }.forEach { (m, filtered) ->
            p.newPage()
            drawRecording(p, m, filtered)
        }
        p.finish()
        outDir.mkdirs()
        val file = File(outDir, "openekg-report-${items.size}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun drawInsights(p: Pager, metas: List<RecordingMeta>) {
        val d = Insights.summarize(metas)
        val c = p.c
        c.drawText("OpenEKG — Insights", MARGIN, p.y + 16, paint(18f, bold = true)); p.y += 24
        if (d.firstMs != null) {
            c.drawText("${dateOnly(d.firstMs)} – ${dateOnly(d.lastMs!!)}   ·   ${d.count} readings",
                MARGIN, p.y + 2, paint(10f, Color.DKGRAY)); p.y += 18
        }
        // stat line
        val stats = buildString {
            append("Avg ${d.avgHr?.round() ?: "—"}")
            d.stdHr?.let { append(" ±${it.round()}") }
            append(" bpm   ·   median ${d.medianHr?.round() ?: "—"}   ·   resting ${d.restingHr?.round() ?: "—"}")
            if (d.minHr != null) append("   ·   range ${d.minHr.round()}–${d.maxHr!!.round()}")
            append("   ·   clean ${(d.reliableFraction * 100).toInt()}%")
        }
        c.drawText(stats, MARGIN, p.y + 2, paint(11f)); p.y += 20

        if (d.hrTrend.size >= 2) {
            section(p, "Heart rate over time"); p.ensure(150f)
            drawTrend(p.c, MARGIN, p.y, PAGE_W - 2 * MARGIN, 130f, d.hrTrend.map { it.timeMs to it.hr }, d.avgHr)
            p.y += 140
        }
        if (d.histogram.isNotEmpty()) {
            section(p, "Heart-rate distribution"); p.ensure(110f)
            drawHistogram(p.c, MARGIN, p.y, PAGE_W - 2 * MARGIN, 90f, d.histogram)
            p.y += 100
        }
        val rhythms = d.rhythmCounts.filter { it.first != "Unclassified" }
        if (rhythms.isNotEmpty()) {
            section(p, "Rhythm (experimental — not a diagnosis)")
            rhythms.forEach { (label, n) ->
                p.ensure(14f)
                p.c.drawText("$label: $n", MARGIN, p.y + 10, paint(10f, Color.DKGRAY)); p.y += 14
            }
        }
        if (d.tagStats.isNotEmpty()) {
            section(p, "By tag")
            d.tagStats.forEach { t ->
                p.ensure(14f)
                p.c.drawText("${t.tag}: ${t.count}" + (t.avgHr?.let { " · ${it.round()} bpm avg" } ?: ""),
                    MARGIN, p.y + 10, paint(10f, Color.DKGRAY)); p.y += 14
            }
        }
        val qs = d.questionnaireStats.filter { it.n >= 1 }
        if (qs.isNotEmpty()) {
            section(p, "Questionnaire vs heart rate")
            qs.forEach { q ->
                p.ensure(14f)
                val by = (1..5).mapNotNull { r -> q.avgHrByRating[r]?.let { "$r→${it.round()}" } }.joinToString("  ")
                p.c.drawText("${q.metric} (${corr(q.correlation)}):  $by", MARGIN, p.y + 10, paint(10f, Color.DKGRAY)); p.y += 14
            }
        }
        // recordings table
        section(p, "Readings")
        p.c.drawText("date · heart rate · tags", MARGIN, p.y + 10, paint(9f, Color.GRAY)); p.y += 14
        metas.sortedByDescending { it.startedAtMillis }.forEach { m ->
            p.ensure(13f)
            val hr = m.heartRateBpm?.let { "${it.toInt()} bpm" + if (!m.heartRateReliable) "*" else "" } ?: "—"
            p.c.drawText("${dateTime(m.startedAtMillis)}   ·   $hr" + (m.tags.takeIf { it.isNotEmpty() }?.let { "   ·   ${it.joinToString(", ")}" } ?: ""),
                MARGIN, p.y + 10, paint(10f)); p.y += 13
        }
    }

    private fun drawRecording(p: Pager, m: RecordingMeta, filtered: FloatArray) {
        val fs = m.sampleRate
        val perRow = (ROW_SECONDS * fs).toInt()
        val rows = max(1, (m.sampleCount + perRow - 1) / perRow)
        p.y = header(p.c, m, p.y)
        val winSamples = (m.qualityWindowSec * fs).toInt().coerceAtLeast(1)
        for (row in 0 until rows) {
            p.ensure(ROW_H + ROW_GAP)
            val from = row * perRow
            val to = min(m.sampleCount, from + perRow)
            drawStrip(p.c, filtered, from, to, fs, MARGIN, p.y, PAGE_W - 2 * MARGIN, ROW_H,
                m.rPeaks, m.qualityCodes, winSamples, "${row * ROW_SECONDS.toInt()} s", showCal = row == 0)
            p.y += ROW_H + ROW_GAP
        }
        p.y = annotations(p.c, m, p.y)
    }

    private fun section(p: Pager, title: String) {
        p.ensure(24f); p.y += 8
        p.c.drawText(title, MARGIN, p.y + 10, paint(12f, bold = true)); p.y += 16
    }

    private fun drawTrend(c: android.graphics.Canvas, left: Float, top: Float, w: Float, h: Float,
                          pts: List<Pair<Long, Double>>, avg: Double?) {
        if (pts.size < 2) return
        val padL = 26f; val padB = 14f
        val lo = (pts.minOf { it.second } - 4).coerceAtLeast(0.0)
        val hi = pts.maxOf { it.second } + 4
        val yspan = (hi - lo).coerceAtLeast(1.0)
        val tMin = pts.first().first; val tMax = pts.last().first
        val tspan = (tMax - tMin).coerceAtLeast(1L)
        fun px(t: Long) = left + padL + (w - padL) * (t - tMin).toFloat() / tspan
        fun py(v: Double) = top + ((h - padB) * (1 - (v - lo) / yspan)).toFloat()
        val grid = Paint().apply { color = Color.rgb(230, 230, 230); strokeWidth = 0.6f }
        val axisP = paint(8f, Color.GRAY)
        listOf(lo, (lo + hi) / 2, hi).forEach { v ->
            c.drawLine(left + padL, py(v), left + w, py(v), grid)
            c.drawText("${v.toInt()}", left, py(v) + 3, axisP)
        }
        avg?.let { c.drawLine(left + padL, py(it), left + w, py(it), Paint().apply { color = Color.rgb(120, 160, 230); strokeWidth = 1f }) }
        c.drawText(dateOnly(tMin), left + padL, top + h, axisP)
        val end = dateOnly(tMax); c.drawText(end, left + w - axisP.measureText(end), top + h, axisP)
        val path = android.graphics.Path()
        pts.forEachIndexed { i, pt -> val x = px(pt.first); val y = py(pt.second); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        c.drawPath(path, Paint().apply { color = Color.rgb(33, 99, 180); strokeWidth = 1.6f; style = Paint.Style.STROKE; isAntiAlias = true })
        pts.forEach { c.drawCircle(px(it.first), py(it.second), 2f, Paint().apply { color = Color.rgb(33, 99, 180); isAntiAlias = true }) }
    }

    private fun drawHistogram(c: android.graphics.Canvas, left: Float, top: Float, w: Float, h: Float, bins: List<Insights.Bin>) {
        val padB = 12f
        val maxC = bins.maxOf { it.count }.coerceAtLeast(1)
        val bw = w / bins.size
        val axisP = paint(7f, Color.GRAY).apply { textAlign = Paint.Align.CENTER }
        val fill = Paint().apply { color = Color.rgb(150, 110, 200); isAntiAlias = true }
        bins.forEachIndexed { i, b ->
            val bh = (h - padB) * b.count / maxC
            c.drawRect(left + i * bw + 1, top + (h - padB) - bh, left + (i + 1) * bw - 1, top + h - padB, fill)
            if (i % 2 == 0) c.drawText("${b.lo}", left + i * bw + bw / 2, top + h, axisP)
        }
    }

    private fun corr(r: Double?) = if (r == null) "n/a" else "r=${"%.2f".format(r)}"
    private fun Double.round() = roundToInt().toString()
    private fun dateOnly(ms: Long) = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ms))
    private fun dateTime(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

    private fun median(x: FloatArray, from: Int, to: Int): Float {
        if (to <= from) return 0f
        val s = x.copyOfRange(from, to).also { it.sort() }
        return s[s.size / 2]
    }

    private fun wrap(s: String, width: Int): List<String> {
        val out = ArrayList<String>()
        var line = StringBuilder()
        for (word in s.split(Regex("\\s+"))) {
            if (line.isNotEmpty() && line.length + 1 + word.length > width) { out.add(line.toString()); line = StringBuilder() }
            if (line.isNotEmpty()) line.append(' ')
            line.append(word)
        }
        if (line.isNotEmpty()) out.add(line.toString())
        return out.ifEmpty { listOf("") }
    }
}
