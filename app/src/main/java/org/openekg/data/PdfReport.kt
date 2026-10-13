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
                meta.rPeaks, meta.qualityCodes, winSamples, "${row * ROW_SECONDS.toInt()} s")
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
        c.drawText("25 mm/s · 10 mm/mV · ${m.filters}", MARGIN, y, body)
        return y + 8
    }

    private fun drawStrip(
        c: android.graphics.Canvas, x: FloatArray, from: Int, to: Int, fs: Int,
        left: Float, top: Float, w: Float, h: Float, peaks: IntArray,
        quality: IntArray, winSamples: Int, rowLabel: String,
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
