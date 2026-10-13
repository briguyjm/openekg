package org.openekg.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class QrsDetectorTest {
    private val fs = 300

    /** Gaussian-bump Lead I at [bpm], scaled by [sign] (negative = inverted). */
    private fun ecg(seconds: Double, bpm: Double = 72.0, sign: Double = 1.0): FloatArray {
        val period = 60.0 / bpm
        val n = (seconds * fs).toInt()
        return FloatArray(n) { i ->
            val t = i.toDouble() / fs
            val ph = ((t % period) + period) % period - 0.3
            fun g(a: Double, mu: Double, s: Double) = a * exp(-(ph - mu) * (ph - mu) / (2 * s * s))
            val v = g(0.15, -0.20, 0.025) + g(-0.10, -0.03, 0.010) + g(1.2, 0.0, 0.012) +
                g(-0.25, 0.03, 0.010) + g(0.30, 0.25, 0.050)
            // add a little baseline wander so the median-baseline path is exercised
            (sign * v + 0.05 * sin(2 * PI * 0.3 * t)).toFloat()
        }
    }

    @Test fun detectsRateAndUprightIsNotInverted() {
        val x = ecg(20.0, bpm = 72.0, sign = 1.0)
        val peaks = QrsDetector.detect(x, fs)
        assertEquals(72.0, QrsDetector.heartRate(peaks, fs)!!, 2.0)
        assertFalse("upright R waves must not be flagged inverted", QrsDetector.isInverted(x, peaks, fs))
    }

    @Test fun invertedSignalIsDetected() {
        val x = ecg(20.0, bpm = 72.0, sign = -1.0)
        val peaks = QrsDetector.detect(x, fs)
        // detection is polarity-independent, so the rate is still right
        assertEquals(72.0, QrsDetector.heartRate(peaks, fs)!!, 2.0)
        assertTrue("downward R waves must be flagged inverted", QrsDetector.isInverted(x, peaks, fs))
    }

    @Test fun tooFewBeatsIsNotInverted() {
        val x = ecg(1.0, sign = -1.0)
        assertFalse(QrsDetector.isInverted(x, QrsDetector.detect(x, fs), fs))
    }

    @Test fun robustHeartRateIgnoresBadSegment() {
        // Construct beats directly: 12 real beats at 72 bpm over the first 10 s, then a 10 s run of
        // dense artefact beats (~170 bpm) that are marked unusable. The artefact beats outnumber the
        // real ones, so the naive median lands near the artefact rate; the mask-aware estimate must
        // drop them (and the RR interval that bridges the gap) and recover 72.
        val n = 20 * fs
        val keep = BooleanArray(n) { it < 10 * fs }
        val peaks = ArrayList<Int>()
        var p = 0
        while (p < 10 * fs) { peaks.add(p); p += (60.0 / 72 * fs).toInt() }   // real, 0..10 s
        p = 10 * fs
        while (p < n) { peaks.add(p); p += (0.35 * fs).toInt() }               // artefact, 10..20 s
        val arr = peaks.toIntArray()
        val naive = QrsDetector.heartRate(arr, fs)!!
        val robust = QrsDetector.heartRate(arr, fs, keep)!!
        assertTrue("artefact majority should pull the naive estimate above 72 (got $naive)", naive > 85)
        assertEquals("robust estimate should recover 72 bpm", 72.0, robust, 3.0)
    }

    @Test fun robustHeartRateNullWhenNoGoodBeats() {
        val x = ecg(20.0, bpm = 72.0)
        val keep = BooleanArray(x.size) { false }
        assertEquals(null, QrsDetector.heartRate(QrsDetector.detect(x, fs), fs, keep))
    }
}
