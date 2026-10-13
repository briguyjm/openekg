package org.openekg.dsp

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Offline R-peak detector in the spirit of Pan-Tompkins: 5-15 Hz band-pass, derivative,
 * squaring, 150 ms moving-window integration, then a threshold set from the median of
 * per-2-second maxima (robust to a few seconds of motion artefact). Polarity independent.
 */
object QrsDetector {
    private const val REFRACTORY_SEC = 0.25
    private const val INTEGRATION_SEC = 0.150
    private const val WINDOW_SEC = 2.0
    private const val THRESHOLD_FRACTION = 0.3

    fun detect(ecg: FloatArray, fs: Int): IntArray {
        if (ecg.size < fs * 2) return IntArray(0)
        val band = BiquadChain(
            listOf(Biquad.highpass(5.0, fs.toDouble()), Biquad.lowpass(15.0, fs.toDouble()))
        ).filtfilt(ecg, fs)

        val n = band.size
        val energy = DoubleArray(n)
        for (i in 2 until n - 2) {
            val d = (2 * band[i + 2] + band[i + 1] - band[i - 1] - 2 * band[i - 2]) / 8.0
            energy[i] = d * d
        }
        val half = (INTEGRATION_SEC * fs / 2).roundToInt()
        val integ = DoubleArray(n)
        var acc = 0.0
        for (i in 0 until n + half) {
            if (i < n) acc += energy[i]
            if (i - 2 * half - 1 >= 0) acc -= energy[i - 2 * half - 1]
            val c = i - half
            if (c in 0 until n) integ[c] = acc
        }

        val win = (WINDOW_SEC * fs).toInt()
        val maxima = (0 until n step win).map { s -> (s until minOf(n, s + win)).maxOf { integ[it] } }
        val typical = maxima.sorted()[maxima.size / 2]
        if (typical <= 0.0) return IntArray(0)
        val threshold = THRESHOLD_FRACTION * typical

        val refractory = (REFRACTORY_SEC * fs).toInt()
        val peaks = ArrayList<Int>()
        var i = 1
        while (i < n - 1) {
            if (integ[i] > threshold && integ[i] >= integ[i - 1] && integ[i] > integ[i + 1]) {
                val last = peaks.lastOrNull()
                if (last != null && i - last < refractory) {
                    if (integ[i] > integ[last]) peaks[peaks.size - 1] = i
                } else {
                    peaks.add(i)
                }
            }
            i++
        }

        // Refine each to the largest deflection of the band-limited ECG within +-80 ms.
        val search = (0.08 * fs).toInt()
        return peaks.map { p ->
            var best = p
            var bestV = -1f
            for (j in maxOf(0, p - search)..minOf(n - 1, p + search)) {
                val v = abs(band[j])
                if (v > bestV) { bestV = v; best = j }
            }
            best
        }.distinct().toIntArray()
    }

    /**
     * True if the R-wave deflections point predominantly downward, i.e. the signal should be
     * negated so R waves are upright (standard Lead I). Measures the largest signed excursion
     * from baseline within +-60 ms of each peak and takes the median sign; needs >=3 peaks.
     */
    fun isInverted(ecg: FloatArray, peaks: IntArray, fs: Int): Boolean {
        if (peaks.size < 3) return false
        val sorted = ecg.sortedArray()
        val baseline = sorted[sorted.size / 2]
        val search = (0.06 * fs).toInt()
        val extremes = peaks.map { p ->
            var ext = 0f
            for (j in maxOf(0, p - search)..minOf(ecg.size - 1, p + search)) {
                val v = ecg[j] - baseline
                if (abs(v) > abs(ext)) ext = v
            }
            ext
        }.sorted()
        return extremes[extremes.size / 2] < 0f
    }

    /** RR intervals in seconds. */
    fun rrIntervals(peaks: IntArray, fs: Int): DoubleArray =
        DoubleArray((peaks.size - 1).coerceAtLeast(0)) { (peaks[it + 1] - peaks[it]).toDouble() / fs }

    /** Heart rate from the median RR interval, or null with fewer than 3 beats. */
    fun heartRate(peaks: IntArray, fs: Int): Double? {
        val rr = rrIntervals(peaks, fs).filter { it in 0.25..2.5 }
        if (rr.size < 2) return null
        val median = rr.sorted()[rr.size / 2]
        return 60.0 / median
    }

    /**
     * Heart rate using only beats whose R-peak lands on a usable sample ([keep] true), so motion
     * or lead-off segments don't inject false beats. RR intervals spanning an excluded gap are
     * dropped before the median, making the estimate robust to bad stretches.
     */
    fun heartRate(peaks: IntArray, fs: Int, keep: BooleanArray): Double? {
        val good = peaks.filter { it in keep.indices && keep[it] }.toIntArray()
        if (good.size < 3) return null
        // keep only RR intervals with no excluded sample between the two beats
        val rr = ArrayList<Double>()
        for (i in 1 until good.size) {
            val a = good[i - 1]; val b = good[i]
            var clean = true
            var j = a
            while (j <= b) { if (!keep[j]) { clean = false; break }; j++ }
            if (clean) rr.add((b - a).toDouble() / fs)
        }
        val filt = rr.filter { it in 0.25..2.5 }.sorted()
        if (filt.size < 2) return null
        return 60.0 / filt[filt.size / 2]
    }
}
