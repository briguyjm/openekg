package org.openekg.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object Fir {
    /**
     * Windowed-sinc lowpass (Blackman window, ~74 dB stopband), normalized to unity DC gain.
     * Transition width is roughly 5.5 * sampleRate / numTaps, centred on [cutoffHz].
     */
    fun lowpass(numTaps: Int, cutoffHz: Double, sampleRate: Double): FloatArray {
        require(numTaps % 2 == 1) { "use an odd tap count for integer group delay" }
        val m = numTaps - 1
        val fc = cutoffHz / sampleRate
        val h = DoubleArray(numTaps) { i ->
            val x = i - m / 2.0
            val sinc = if (x == 0.0) 2 * fc else sin(2 * PI * fc * x) / (PI * x)
            val w = 0.42 - 0.5 * cos(2 * PI * i / m) + 0.08 * cos(4 * PI * i / m)
            sinc * w
        }
        val sum = h.sum()
        return FloatArray(numTaps) { (h[it] / sum).toFloat() }
    }
}

/**
 * Streaming FIR filter + integer decimator. Samples go in one at a time; every [factor]
 * inputs one output is produced. The delay line is stored twice back-to-back so the dot
 * product always runs over a contiguous slice.
 */
class FirDecimator(private val taps: FloatArray, private val factor: Int) {
    private val n = taps.size
    private val buf = FloatArray(2 * n)
    private var pos = 0
    private var phase = 0

    /** Group delay in input samples. */
    val delay: Int get() = (n - 1) / 2

    /** Returns true when an output is ready; read it with [output]. */
    fun push(x: Float): Boolean {
        buf[pos] = x
        buf[pos + n] = x
        pos++
        if (pos == n) pos = 0
        phase++
        if (phase < factor) return false
        phase = 0
        var acc = 0f
        var j = pos
        for (k in 0 until n) {
            acc += taps[k] * buf[j]
            j++
        }
        output = acc
        return true
    }

    var output: Float = 0f
        private set

    fun reset() {
        buf.fill(0f)
        pos = 0
        phase = 0
        output = 0f
    }
}
