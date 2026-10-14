package org.openekg.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    private var t = 1_000_000L
    private fun meta(
        hr: Double?, reliable: Boolean = true,
        tags: List<String> = emptyList(), ratings: Map<String, Int> = emptyMap(),
    ) = RecordingMeta(
        id = "r${t}", startedAtMillis = t++, sampleRate = 300, sampleCount = 9000,
        heartRateBpm = hr, rPeaks = IntArray(0), carrierHz = 19000.0, carrierOffsetHz = 0.0,
        hzPerMv = 200.0, inverted = false, filters = "", micSource = "", goodSignalFraction = 1.0,
        heartRateReliable = reliable, qualityCodes = IntArray(0), qualityWindowSec = 0.25,
        hasAudio = false, audioSampleRate = 48000, decoderLatencySec = 0.0, appVersion = "t", device = "t",
        tags = tags, notes = "", ratings = ratings,
    )

    @Test fun summaryAndTrendUseReliableBeats() {
        val d = Insights.summarize(listOf(
            meta(60.0), meta(80.0), meta(500.0, reliable = false), meta(null),
        ))
        assertEquals(4, d.count)
        assertEquals(70.0, d.avgHr!!, 1e-9)     // 60 & 80 only; unreliable/null excluded
        assertEquals(60.0, d.minHr!!, 1e-9)
        assertEquals(80.0, d.maxHr!!, 1e-9)
        assertEquals(2, d.hrTrend.size)
        assertEquals(0.5, d.reliableFraction, 1e-9)
    }

    @Test fun tagStatsCountAndAverage() {
        val d = Insights.summarize(listOf(
            meta(60.0, tags = listOf("Resting")),
            meta(80.0, tags = listOf("Resting", "Morning")),
            meta(120.0, tags = listOf("Post-exercise")),
        ))
        val resting = d.tagStats.first { it.tag == "Resting" }
        assertEquals(2, resting.count)
        assertEquals(70.0, resting.avgHr!!, 1e-9)
        assertEquals("Resting", d.tagStats.first().tag)   // most used first
    }

    @Test fun questionnaireCorrelatesWithHr() {
        // Stress rising with HR -> strong positive correlation.
        val d = Insights.summarize((1..5).map { meta(50.0 + it * 10, ratings = mapOf("Stress" to it)) })
        val s = d.questionnaireStats.first { it.metric == "Stress" }
        assertEquals(5, s.n)
        assertTrue("expected strong positive r, got ${s.correlation}", s.correlation!! > 0.98)
        assertEquals(60.0, s.avgHrByRating[1]!!, 1e-9)
    }

    @Test fun pearsonNullWithoutSpread() {
        assertNull(Insights.pearson(listOf(1 to 60.0, 1 to 70.0, 1 to 80.0)))  // no x variance
        assertNull(Insights.pearson(listOf(1 to 60.0, 2 to 70.0)))              // <3 points
    }

    @Test fun medianStdHistogramAndResting() {
        val d = Insights.summarize(listOf(
            meta(60.0, tags = listOf("Resting")), meta(62.0, tags = listOf("Resting")),
            meta(70.0), meta(90.0),
        ))
        assertEquals(66.0, d.medianHr!!, 1e-9)                 // median of 60,62,70,90
        assertTrue("std should be positive", d.stdHr!! > 0)
        assertEquals(61.0, d.restingHr!!, 1e-9)                // median of the two Resting (60,62)
        assertEquals(4, d.histogram.sumOf { it.count })        // every reliable HR lands in a bin
    }

    @Test fun trendPointsCarryRecordingId() {
        val m = meta(72.0)
        val d = Insights.summarize(listOf(m))
        assertEquals(m.id, d.hrTrend.single().id)
    }
}
