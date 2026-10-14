package org.openekg.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class RhythmClassifierTest {
    private val fs = 300

    /** Build R-peaks from a list of RR intervals (seconds). */
    private fun peaks(rr: List<Double>): IntArray {
        val out = ArrayList<Int>(); var t = fs            // first beat at 1 s
        out.add(t)
        rr.forEach { t += (it * fs).toInt(); out.add(t) }
        return out.toIntArray()
    }

    private fun regular(bpm: Double, n: Int) = List(n) { 60.0 / bpm }

    @Test fun normalRegularRhythm() {
        val r = RhythmClassifier.classify(peaks(regular(75.0, 20)), fs, null, reliable = true)
        assertEquals(RhythmClassifier.Rhythm.NORMAL, r.rhythm)
        assertEquals(75.0, r.hr!!, 2.0)
    }

    @Test fun bradycardiaAndTachycardia() {
        assertEquals(RhythmClassifier.Rhythm.BRADYCARDIA,
            RhythmClassifier.classify(peaks(regular(44.0, 20)), fs, null, true).rhythm)
        assertEquals(RhythmClassifier.Rhythm.TACHYCARDIA,
            RhythmClassifier.classify(peaks(regular(120.0, 20)), fs, null, true).rhythm)
    }

    @Test fun irregularFlagsPossibleAfib() {
        val rnd = Random(7)
        // irregularly irregular: RR jumping widely beat-to-beat around ~0.75 s
        val rr = List(40) { 0.45 + rnd.nextDouble() * 0.7 }
        val r = RhythmClassifier.classify(peaks(rr), fs, null, true)
        assertEquals(RhythmClassifier.Rhythm.POSSIBLE_AFIB, r.rhythm)
        assertTrue(r.rhythm.experimental)
    }

    @Test fun sinusArrhythmiaStaysNormal() {
        // smooth respiratory variation (gradual, not beat-to-beat chaos) should not read as AFib
        val rr = (0 until 30).map { 0.8 + 0.08 * kotlin.math.sin(it * 0.6) }
        assertEquals(RhythmClassifier.Rhythm.NORMAL,
            RhythmClassifier.classify(peaks(rr), fs, null, true).rhythm)
    }

    @Test fun ectopicBeatsDoNotTriggerAfib() {
        // regular 75 bpm with two premature beats (short RR then compensatory long RR) -> not AFib
        val rr = regular(75.0, 30).toMutableList()
        rr[8] = 0.45; rr[9] = 1.15      // one PAC/PVC pair
        rr[20] = 0.45; rr[21] = 1.15    // another
        val r = RhythmClassifier.classify(peaks(rr), fs, null, true)
        assertEquals(RhythmClassifier.Rhythm.NORMAL, r.rhythm)
    }

    @Test fun unreliableOrTooFewIsUnclassified() {
        assertEquals(RhythmClassifier.Rhythm.UNCLASSIFIED,
            RhythmClassifier.classify(peaks(regular(75.0, 20)), fs, null, reliable = false).rhythm)
        assertEquals(RhythmClassifier.Rhythm.UNCLASSIFIED,
            RhythmClassifier.classify(peaks(regular(75.0, 3)), fs, null, true).rhythm)
    }
}
