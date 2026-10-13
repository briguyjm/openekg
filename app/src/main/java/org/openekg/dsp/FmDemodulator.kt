package org.openekg.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming demodulator for the KardiaMobile acoustic link: the ECG frequency-modulates a
 * ~19 kHz tone at ~200 Hz per mV (AliveCor US 8,301,232).
 *
 *   48 kHz real audio
 *     -> complex mix down by the carrier
 *     -> FIR lowpass (+-1.6 kHz), decimate by 8           => 6 kHz complex baseband
 *     -> phase-difference discriminator                   => instantaneous frequency offset (Hz)
 *     -> FIR lowpass (120 Hz), decimate by 20             => 300 Hz
 *     -> divide by Hz-per-mV                              => ECG in mV
 *
 * Output is "raw": no baseline or mains filtering, and it carries a DC term equal to the
 * carrier's offset from [carrierHz] divided by [hzPerMv].
 */
class FmDemodulator(
    val inputRate: Int = 48_000,
    val carrierHz: Double = 19_000.0,
    val hzPerMv: Double = 200.0,
    val invert: Boolean = false,
) {
    val midRate = inputRate / DECIM1
    val outputRate = OUTPUT_RATE

    init {
        require(inputRate % DECIM1 == 0 && midRate % OUTPUT_RATE == 0) {
            "input rate must be a multiple of ${DECIM1 * OUTPUT_RATE} Hz"
        }
    }

    private val decim2 = midRate / OUTPUT_RATE
    private val firI = FirDecimator(Fir.lowpass(255, 1_600.0, inputRate.toDouble()), DECIM1)
    private val firQ = FirDecimator(Fir.lowpass(255, 1_600.0, inputRate.toDouble()), DECIM1)
    private val firF = FirDecimator(Fir.lowpass(601, 120.0, midRate.toDouble()), decim2)

    /** End-to-end latency of the decoder in seconds. */
    val latencySec: Double = firI.delay.toDouble() / inputRate + firF.delay.toDouble() / midRate

    // local oscillator exp(-j w n), advanced by complex rotation
    private val stepRe = cos(-2 * PI * carrierHz / inputRate)
    private val stepIm = sin(-2 * PI * carrierHz / inputRate)
    private var oscRe = 1.0
    private var oscIm = 0.0
    private var renorm = 0

    private var prevI = 0f
    private var prevQ = 0f
    private var prevF = 0.0
    private val scale = (if (invert) -1.0 else 1.0) / hzPerMv

    // running statistics, drained by takeStats()
    private var statPower = 0.0
    private var statDiff2 = 0.0
    private var statFreq = 0.0
    private var statN = 0
    private var inputPower = 0.0
    private var inputN = 0

    /**
     * Demodulates [count] samples of [input] (full scale = +-1.0) and appends ECG samples in
     * mV to [out]. Returns the number of samples appended.
     */
    fun process(input: FloatArray, count: Int, out: FloatSink): Int {
        var produced = 0
        for (n in 0 until count) {
            val x = input[n]
            inputPower += (x * x).toDouble()
            inputN++
            val i = (x * oscRe).toFloat()
            val q = (x * oscIm).toFloat()
            val re = oscRe * stepRe - oscIm * stepIm
            oscIm = oscRe * stepIm + oscIm * stepRe
            oscRe = re
            if (++renorm == 4096) {
                renorm = 0
                val mag = sqrt(oscRe * oscRe + oscIm * oscIm)
                oscRe /= mag; oscIm /= mag
            }

            val readyI = firI.push(i)
            firQ.push(q)
            if (!readyI) continue

            val bi = firI.output
            val bq = firQ.output
            // z[n] * conj(z[n-1])
            val dRe = bi * prevI + bq * prevQ
            val dIm = bq * prevI - bi * prevQ
            prevI = bi; prevQ = bq
            val f = atan2(dIm.toDouble(), dRe.toDouble()) * midRate / (2 * PI)

            statPower += (bi * bi + bq * bq).toDouble()
            statDiff2 += (f - prevF) * (f - prevF)
            statFreq += f
            statN++
            prevF = f

            if (firF.push(f.toFloat())) {
                out.add((firF.output * scale).toFloat())
                produced++
            }
        }
        return produced
    }

    /** Returns signal statistics accumulated since the previous call. */
    fun takeStats(): DemodStats {
        val s = if (statN == 0) DemodStats.EMPTY else {
            // |z| of a real tone of amplitude A after mixing is A/2; report the tone amplitude
            val toneRms = 2 * sqrt(statPower / statN)
            DemodStats(
                carrierDbfs = (20 * log10(toneRms + 1e-12)).toFloat(),
                totalDbfs = (10 * log10(inputPower / inputN.coerceAtLeast(1) * 2 + 1e-24)).toFloat(),
                noiseHz = sqrt(statDiff2 / statN / 2).toFloat(),
                meanOffsetHz = (statFreq / statN).toFloat(),
            )
        }
        statPower = 0.0; statDiff2 = 0.0; statFreq = 0.0; statN = 0
        inputPower = 0.0; inputN = 0
        return s
    }

    companion object {
        const val DECIM1 = 8
        const val OUTPUT_RATE = 300
    }
}

data class DemodStats(
    /** Level of the carrier band (+-1.6 kHz around the carrier), dB relative to a full-scale sine. */
    val carrierDbfs: Float,
    /** Level of the whole input, dB relative to a full-scale sine. */
    val totalDbfs: Float,
    /** Sample-to-sample jitter of the discriminator output; small when a clean carrier is present. */
    val noiseHz: Float,
    /** Mean frequency offset from the nominal carrier. Only meaningful when [quality] is good. */
    val meanOffsetHz: Float,
) {
    val quality: SignalQuality
        get() = when {
            // digital silence demodulates to a perfectly "clean" 0 Hz, so gate on level too
            noiseHz.isNaN() || carrierDbfs < MIN_CARRIER_DBFS -> SignalQuality.NONE
            noiseHz < GOOD_NOISE_HZ -> SignalQuality.GOOD
            noiseHz < FAIR_NOISE_HZ -> SignalQuality.FAIR
            else -> SignalQuality.NONE
        }

    companion object {
        // From a synthetic SNR sweep (0.25 s windows, white noise): >=9 dB in-band SNR gives
        // <200 Hz jitter and <0.01 mV error after filtering; ~4-9 dB gives 200-400 Hz and
        // 0.05-0.15 mV; below that the FM threshold is crossed and noise alone reads ~950 Hz.
        const val MIN_CARRIER_DBFS = -90f
        const val GOOD_NOISE_HZ = 200f
        const val FAIR_NOISE_HZ = 400f
        val EMPTY = DemodStats(-120f, -120f, Float.NaN, 0f)
    }
}

enum class SignalQuality { NONE, FAIR, GOOD }

/** Minimal growable float buffer so the audio thread doesn't box. */
class FloatSink(initial: Int = 1024) {
    var data = FloatArray(initial)
        private set
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    fun clear() {
        size = 0
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
