package org.openekg.dsp

import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Builds a representative (median) beat by aligning fixed windows on the R-peaks, and estimates a
 * few intervals from it. QRS duration and R amplitude are robust; QT is a rough tangent-style
 * estimate and is labelled approximate in the UI. Not a diagnostic measurement.
 */
object MedianBeat {
    data class Result(
        val tMs: FloatArray,       // time axis, R at 0
        val beat: FloatArray,      // median beat, oriented R-up, baseline-removed (mV)
        val beats: Int,
        val rAmpMv: Double?,
        val qrsMs: Double?,
        val qtMs: Double?,
        val qtcMs: Double?,        // Bazett-corrected using median RR
    )

    fun compute(sig: FloatArray, fs: Int, peaks: IntArray, pre: Double = 0.30, post: Double = 0.45): Result? {
        val a = (pre * fs).toInt(); val b = (post * fs).toInt()
        val segs = peaks.filter { it - a >= 0 && it + b <= sig.size }.map { sig.copyOfRange(it - a, it + b) }
        if (segs.size < 3) return null
        val n = a + b
        val beat = FloatArray(n) { i -> median(FloatArray(segs.size) { s -> segs[s][i] }) }
        val tMs = FloatArray(n) { (it - a).toFloat() / fs * 1000f }

        val base = median(beat.copyOfRange(0, (0.08 * fs).toInt().coerceAtLeast(1)))  // PR baseline
        val dev = DoubleArray(n) { (beat[it] - base).toDouble() }
        val search = (0.06 * fs).toInt()
        var rIdx = a; var rBest = 0.0
        for (j in (a - search).coerceAtLeast(0)..(a + search).coerceAtMost(n - 1)) {
            if (abs(dev[j]) > abs(rBest)) { rBest = dev[j]; rIdx = j }
        }
        if (rBest == 0.0) return Result(tMs, FloatArray(n) { (dev[it]).toFloat() }, segs.size, null, null, null, null)
        val s = sign(rBest)
        val up = DoubleArray(n) { dev[it] * s }                 // R positive
        val rAmp = up[rIdx]

        // QRS half-amplitude width
        val half = rAmp / 2
        var i = rIdx; while (i > 0 && up[i] > half) i--
        var j = rIdx; while (j < n - 1 && up[j] > half) j++
        val qrsMs = (j - i).toDouble() / fs * 1000

        // QRS onset for QT, and T-wave end (return toward baseline after the T peak)
        val thr = 0.08 * rAmp
        var on = rIdx; while (on > 0 && up[on] > thr) on--
        val tLo = rIdx + (0.10 * fs).toInt(); val tHi = (rIdx + (0.42 * fs).toInt()).coerceAtMost(n - 1)
        var qtMs: Double? = null
        if (tLo < tHi) {
            var tPk = tLo; var tBest = 0.0
            for (k in tLo..tHi) if (abs(up[k]) > abs(tBest)) { tBest = up[k]; tPk = k }
            if (abs(tBest) > 2 * thr) {
                var te = tPk; val tEndThr = abs(tBest) * 0.1
                while (te < n - 1 && abs(up[te]) > tEndThr) te++
                qtMs = (te - on).toDouble() / fs * 1000
            }
        }
        val rrSec = medianRr(peaks, fs)
        val qtc = if (qtMs != null && rrSec != null) qtMs / sqrt(rrSec) else null

        return Result(tMs, FloatArray(n) { up[it].toFloat() }, segs.size, rAmp, qrsMs, qtMs, qtc)
    }

    private fun medianRr(peaks: IntArray, fs: Int): Double? {
        val rr = (1 until peaks.size).map { (peaks[it] - peaks[it - 1]).toDouble() / fs }.filter { it in 0.3..2.0 }.sorted()
        return if (rr.isEmpty()) null else rr[rr.size / 2]
    }

    private fun median(x: FloatArray): Float {
        val s = x.copyOf().also { it.sort() }
        return s[s.size / 2]
    }
}
