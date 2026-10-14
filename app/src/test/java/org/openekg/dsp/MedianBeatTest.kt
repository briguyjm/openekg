package org.openekg.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class MedianBeatTest {
    private val fs = 300

    /** Synthetic lead-I-like beats: Gaussian R (~40 ms wide) + T wave, at [bpm]. */
    private fun signal(seconds: Double, bpm: Double): Pair<FloatArray, IntArray> {
        val period = 60.0 / bpm
        val n = (seconds * fs).toInt()
        val x = FloatArray(n)
        val peaks = ArrayList<Int>()
        var t = 0.3
        while (t < seconds - 0.5) { peaks.add((t * fs).toInt()); t += period }
        for (i in 0 until n) {
            val tt = i.toDouble() / fs
            var v = 0.0
            for (p in peaks) {
                val dt = tt - p.toDouble() / fs
                v += 1.2 * exp(-(dt * dt) / (2 * 0.020 * 0.020))      // R, 20 ms sigma (~47 ms FWHM)
                v += 0.3 * exp(-((dt - 0.25) * (dt - 0.25)) / (2 * 0.04 * 0.04))  // T
            }
            x[i] = v.toFloat()
        }
        return x to peaks.toIntArray()
    }

    @Test fun qrsWidthAndAmplitudeAreReasonable() {
        val (x, peaks) = signal(20.0, 72.0)
        val r = MedianBeat.compute(x, fs, peaks)!!
        assertEquals(1.2, r.rAmpMv!!, 0.15)
        assertNotNull(r.qrsMs)
        assertTrue("QRS width should be ~30-90 ms (got ${r.qrsMs})", r.qrsMs!! in 30.0..110.0)
        assertTrue("beat axis spans R at 0", r.tMs.first() < 0 && r.tMs.last() > 0)
    }

    @Test fun tooFewBeatsReturnsNull() {
        val (x, peaks) = signal(1.0, 72.0)
        assertEquals(null, MedianBeat.compute(x, fs, peaks))
    }
}
