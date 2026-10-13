package org.openekg.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** RBJ-cookbook biquad, transposed direct form II, double precision (0.5 Hz HPF at 300 Hz needs it). */
class Biquad private constructor(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun reset() {
        z1 = 0.0; z2 = 0.0
    }

    fun copy() = Biquad(b0, b1, b2, a1, a2)

    companion object {
        private const val BUTTERWORTH_Q = 0.7071067811865476

        private fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

        fun lowpass(fc: Double, fs: Double, q: Double = BUTTERWORTH_Q): Biquad {
            val w = 2 * PI * fc / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            return make((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        fun highpass(fc: Double, fs: Double, q: Double = BUTTERWORTH_Q): Biquad {
            val w = 2 * PI * fc / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            return make((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        fun notch(fc: Double, fs: Double, q: Double = 30.0): Biquad {
            val w = 2 * PI * fc / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            return make(1.0, -2 * c, 1.0, 1 + alpha, -2 * c, 1 - alpha)
        }

        @Suppress("unused")
        fun gainAt(b: Biquad, f: Double, fs: Double): Double {
            val w = 2 * PI * f / fs
            val cr = cos(w); val ci = -sin(w)
            val c2r = cos(2 * w); val c2i = -sin(2 * w)
            val nr = b.b0 + b.b1 * cr + b.b2 * c2r
            val ni = b.b1 * ci + b.b2 * c2i
            val dr = 1 + b.a1 * cr + b.a2 * c2r
            val di = b.a1 * ci + b.a2 * c2i
            return sqrt((nr * nr + ni * ni) / (dr * dr + di * di))
        }
    }
}

/** A chain of biquads applied in series. */
class BiquadChain(private val stages: List<Biquad>) {
    fun process(x: Double): Double {
        var y = x
        for (s in stages) y = s.process(y)
        return y
    }

    fun reset() = stages.forEach { it.reset() }

    /**
     * Zero-phase (forward-backward) filtering of a whole record, with reflected padding at
     * both ends to suppress start-up transients. Effective order is doubled.
     */
    fun filtfilt(x: FloatArray, padLen: Int): FloatArray {
        if (x.isEmpty()) return x
        val pad = padLen.coerceAtMost(x.size - 1).coerceAtLeast(0)
        val n = x.size + 2 * pad
        val ext = DoubleArray(n)
        // odd reflection about the end points keeps the padded signal continuous
        for (i in 0 until pad) ext[i] = 2.0 * x[0] - x[pad - i]
        for (i in x.indices) ext[pad + i] = x[i].toDouble()
        for (i in 0 until pad) ext[pad + x.size + i] = 2.0 * x[x.size - 1] - x[x.size - 2 - i]

        val fwd = stages.map { it.copy() }
        for (i in 0 until n) {
            var y = ext[i]
            for (s in fwd) y = s.process(y)
            ext[i] = y
        }
        val bwd = stages.map { it.copy().also { c -> c.reset() } }
        for (i in n - 1 downTo 0) {
            var y = ext[i]
            for (s in bwd) y = s.process(y)
            ext[i] = y
        }
        return FloatArray(x.size) { ext[pad + it].toFloat() }
    }
}
