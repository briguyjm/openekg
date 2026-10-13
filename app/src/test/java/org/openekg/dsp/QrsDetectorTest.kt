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
}
