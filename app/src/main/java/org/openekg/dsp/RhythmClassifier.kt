package org.openekg.dsp

import kotlin.math.sqrt

/**
 * Coarse rhythm classification from R-peak timing, in the spirit of consumer ECG labels:
 * Normal / Bradycardia / Tachycardia from heart rate, plus an EXPERIMENTAL "possible AFib"
 * flag when the beat-to-beat timing is very irregular.
 *
 * This is a screening heuristic on RR-interval variability (RMSSD, coefficient of variation,
 * pNN), not a diagnosis. It has no P-wave analysis and will miss and over-call rhythms that a
 * trained model would get right. OpenEKG is not a medical device.
 */
object RhythmClassifier {
    enum class Rhythm(val label: String, val experimental: Boolean = false) {
        UNCLASSIFIED("Unclassified"),
        NORMAL("Normal sinus rhythm"),
        BRADYCARDIA("Bradycardia"),
        TACHYCARDIA("Tachycardia"),
        POSSIBLE_AFIB("Possible AFib", experimental = true),
    }

    data class Result(
        val rhythm: Rhythm,
        val hr: Double?,
        val rmssdNorm: Double,   // RMSSD / mean RR  (beat-to-beat variability)
        val rrCv: Double,        // SD(RR) / mean RR (overall variability)
        val pnn: Double,         // fraction of successive RR differing by > 12% of the mean
        val beats: Int,
    )

    const val BRADY_BPM = 50
    const val TACHY_BPM = 100
    private const val MIN_BEATS = 6

    /** Tunable settings. Defaults are the conservative values the app ships with. */
    data class Config(
        val bradyBpm: Int = BRADY_BPM,
        val tachyBpm: Int = TACHY_BPM,
        val afibEnabled: Boolean = true,
        val afibRmssdNorm: Double = 0.15,
        val afibPnn: Double = 0.40,
        val afibCv: Double = 0.15,
    )

    /** Named AFib sensitivity presets; "Conservative" is the default/current behaviour. */
    fun afibPreset(name: String): Triple<Double, Double, Double>? = when (name) {
        "Off" -> null
        "Balanced" -> Triple(0.12, 0.33, 0.12)
        "Sensitive" -> Triple(0.10, 0.25, 0.10)
        else -> Triple(0.15, 0.40, 0.15)   // Conservative
    }

    fun config(bradyBpm: Int, tachyBpm: Int, afibSensitivity: String): Config {
        val t = afibPreset(afibSensitivity)
        return Config(bradyBpm, tachyBpm, t != null, t?.first ?: 0.15, t?.second ?: 0.40, t?.third ?: 0.15)
    }

    /**
     * @param peaks R-peak sample indices
     * @param keep  per-sample usable mask (from signal quality); null means all usable
     * @param reliable whether the recording's heart rate was deemed reliable
     */
    fun classify(peaks: IntArray, fs: Int, keep: BooleanArray?, reliable: Boolean, config: Config = Config()): Result {
        if (!reliable) return Result(Rhythm.UNCLASSIFIED, null, 0.0, 0.0, 0.0, 0)
        val rr = goodRr(peaks, fs, keep)
        if (rr.size < MIN_BEATS - 1) return Result(Rhythm.UNCLASSIFIED, null, 0.0, 0.0, 0.0, rr.size + 1)

        val mean = rr.average()
        val hr = 60.0 / rr.sorted().let { it[it.size / 2] }        // from median RR
        val sd = sqrt(rr.sumOf { (it - mean) * (it - mean) } / rr.size)
        val cv = sd / mean
        val diffs = (1 until rr.size).map { rr[it] - rr[it - 1] }
        val rmssd = if (diffs.isEmpty()) 0.0 else sqrt(diffs.sumOf { it * it } / diffs.size)
        val rmssdNorm = rmssd / mean
        val pnn = if (diffs.isEmpty()) 0.0 else diffs.count { kotlin.math.abs(it) > 0.12 * mean }.toDouble() / diffs.size

        // Reject a few ectopic beats (PACs/PVCs): they spike the metrics but aren't sustained.
        // Re-check after dropping the two largest transitions; AFib's irregularity survives that.
        val trimmed = diffs.sortedBy { kotlin.math.abs(it) }.dropLast(2)
        val rmssdTrim = if (trimmed.isEmpty()) 0.0 else sqrt(trimmed.sumOf { it * it } / trimmed.size) / mean
        val pnnTrim = if (trimmed.isEmpty()) 0.0 else trimmed.count { kotlin.math.abs(it) > 0.12 * mean }.toDouble() / trimmed.size
        val sustained = rmssdTrim > config.afibRmssdNorm * 0.8 && pnnTrim > config.afibPnn * 0.8

        val irregular = config.afibEnabled && sustained &&
            rmssdNorm > config.afibRmssdNorm && pnn > config.afibPnn && cv > config.afibCv
        val rhythm = when {
            irregular -> Rhythm.POSSIBLE_AFIB           // irregularity takes priority over rate
            hr < config.bradyBpm -> Rhythm.BRADYCARDIA
            hr > config.tachyBpm -> Rhythm.TACHYCARDIA
            else -> Rhythm.NORMAL
        }
        return Result(rhythm, hr, rmssdNorm, cv, pnn, rr.size + 1)
    }

    /** RR intervals (s) between consecutive usable beats, within a physiologic 0.3–2.0 s range. */
    private fun goodRr(peaks: IntArray, fs: Int, keep: BooleanArray?): List<Double> {
        val rr = ArrayList<Double>()
        for (i in 1 until peaks.size) {
            val a = peaks[i - 1]; val b = peaks[i]
            if (keep != null) {
                if (a !in keep.indices || b !in keep.indices) continue
                var clean = true; var j = a
                while (j <= b) { if (!keep[j]) { clean = false; break }; j++ }
                if (!clean) continue
            }
            val s = (b - a).toDouble() / fs
            if (s in 0.3..2.0) rr.add(s)
        }
        return rr
    }
}
