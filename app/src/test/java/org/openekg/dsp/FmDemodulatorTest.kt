package org.openekg.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

class FmDemodulatorTest {
    private val fs = 48_000

    /** Gaussian-bump synthetic lead I, 72 bpm, ~1.2 mV R waves. */
    private fun ecg(t: Double, bpm: Double = 72.0): Double {
        val period = 60.0 / bpm
        val ph = ((t % period) + period) % period - 0.3 // R at 0.3 s into each beat
        fun g(a: Double, mu: Double, s: Double) = a * exp(-(ph - mu) * (ph - mu) / (2 * s * s))
        return g(0.15, -0.20, 0.025) + g(-0.10, -0.03, 0.010) + g(1.2, 0.0, 0.012) +
            g(-0.25, 0.03, 0.010) + g(0.30, 0.25, 0.050)
    }

    private fun synth(
        seconds: Double, carrier: Double = 19_000.0, hzPerMv: Double = 200.0,
        amp: Double = 0.05, noise: Double = 0.01, interferer: Double = 0.2, seed: Long = 1,
    ): FloatArray {
        val rnd = Random(seed)
        val n = (seconds * fs).toInt()
        var phase = 0.0
        return FloatArray(n) { i ->
            val t = i.toDouble() / fs
            phase += 2 * PI * (carrier + hzPerMv * ecg(t)) / fs
            (amp * sin(phase) + interferer * sin(2 * PI * 1_000 * t) + noise * rnd.nextGaussian()).toFloat()
        }
    }

    private fun demodulate(x: FloatArray, d: FmDemodulator): FloatArray {
        val out = FloatSink()
        var i = 0
        val block = FloatArray(2400)
        while (i < x.size) {
            val n = minOf(block.size, x.size - i)
            System.arraycopy(x, i, block, 0, n)
            d.process(block, n, out)
            i += n
        }
        return out.toArray()
    }

    /** Output sample j is centred on input sample 160 j - 2372 (see delay analysis in the decoder). */
    private fun referenceTime(j: Int) = (160.0 * j - 2372) / fs

    @Test
    fun recoversEcgWaveform() {
        val d = FmDemodulator()
        val y = demodulate(synth(10.0), d)
        assertEquals(3000, y.size)
        var se = 0.0
        var n = 0
        for (j in 300 until y.size) {
            val e = y[j] - ecg(referenceTime(j))
            se += e * e; n++
        }
        val rms = sqrt(se / n)
        println("waveform RMS error = %.4f mV".format(rms))
        assertTrue("RMS error $rms mV", rms < 0.01)
    }

    @Test
    fun carrierOffsetAppearsAsDcAndInStats() {
        val d = FmDemodulator(carrierHz = 19_000.0)
        val y = demodulate(synth(5.0, carrier = 19_040.0), d)
        val st = d.takeStats()
        val mean = y.drop(300).average()
        val ecgMean = (300 until y.size).map { ecg(referenceTime(it)) }.average()
        println("offset stats: $st, dc=${mean - ecgMean}")
        assertEquals(0.2, mean - ecgMean, 0.01) // 40 Hz / 200 Hz/mV
        assertEquals(SignalQuality.GOOD, st.quality)
    }

    @Test
    fun invertFlipsPolarity() {
        val a = demodulate(synth(3.0), FmDemodulator())
        val b = demodulate(synth(3.0), FmDemodulator(invert = true))
        for (j in 300 until a.size) assertEquals(-a[j], b[j], 1e-5f)
    }

    @Test
    fun qualityTracksSignal() {
        fun stats(x: FloatArray) = FmDemodulator().let { d -> demodulate(x, d); d.takeStats() }
        val clean = stats(synth(2.0))
        val weak = stats(synth(2.0, amp = 0.002, noise = 0.01))
        val none = stats(synth(2.0, amp = 0.0, noise = 0.01))
        val silent = stats(FloatArray(fs * 2))
        println("clean=$clean\nweak=$weak\nnone=$none\nsilent=$silent")
        assertEquals(SignalQuality.GOOD, clean.quality)
        assertEquals(SignalQuality.NONE, none.quality)
        assertEquals(SignalQuality.NONE, silent.quality)
        assertTrue(weak.noiseHz > clean.noiseHz)
    }

    @Test
    fun detectsBeatsAndHeartRate() {
        val raw = demodulate(synth(30.0, noise = 0.02), FmDemodulator())
        val filtered = EcgFilterSpec().applyOffline(raw, 300)
        val peaks = QrsDetector.detect(filtered, 300)
        val hr = QrsDetector.heartRate(peaks, 300)
        println("beats=${peaks.size} hr=$hr")
        assertEquals(36.0, peaks.size.toDouble(), 1.0)
        assertEquals(72.0, hr!!, 1.0)
    }
}
