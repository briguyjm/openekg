package org.openekg.dsp

/**
 * Standard ECG conditioning: 0.5 Hz high-pass (baseline wander), mains notch, and an optional
 * 40 Hz low-pass (equivalent to "enhanced filter" style monitoring bandwidth).
 */
data class EcgFilterSpec(
    val highpassHz: Double = 0.5,
    val mainsHz: Int = 60,            // 0 disables the notch
    val lowpassHz: Double = 40.0,     // 0 disables the low-pass
) {
    fun chain(fs: Double): BiquadChain {
        val stages = buildList {
            if (highpassHz > 0) add(Biquad.highpass(highpassHz, fs))
            if (mainsHz > 0 && mainsHz < fs / 2) add(Biquad.notch(mainsHz.toDouble(), fs))
            if (lowpassHz > 0 && lowpassHz < fs / 2) add(Biquad.lowpass(lowpassHz, fs))
        }
        return BiquadChain(stages)
    }

    /** Zero-phase filtering for saved recordings. */
    fun applyOffline(x: FloatArray, fs: Int): FloatArray = chain(fs.toDouble()).filtfilt(x, fs * 3)

    fun describe(): String = buildList {
        if (highpassHz > 0) add("high-pass ${highpassHz} Hz")
        if (mainsHz > 0) add("notch $mainsHz Hz")
        if (lowpassHz > 0) add("low-pass ${lowpassHz} Hz")
    }.joinToString(", ").ifEmpty { "none" }
}
