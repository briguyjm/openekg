package org.openekg.data

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import kotlin.math.sqrt

/** Aggregate statistics across recordings, for the Insights screen. Pure and unit-testable. */
object Insights {
    data class TagStat(val tag: String, val count: Int, val avgHr: Double?)
    data class QStat(
        val metric: String,
        val n: Int,
        val correlation: Double?,     // Pearson r of rating vs heart rate (null if <3 points or no spread)
        val avgHrByRating: Map<Int, Double>,
    )
    data class Point(val id: String, val timeMs: Long, val hr: Double, val rhythm: String)
    data class Bucket(val startMs: Long, val label: String, val count: Int, val avgHr: Double?)
    data class Bin(val lo: Int, val hi: Int, val count: Int)

    data class Data(
        val count: Int,
        val firstMs: Long?,
        val lastMs: Long?,
        val reliableFraction: Double,
        val avgHr: Double?,
        val medianHr: Double?,
        val stdHr: Double?,
        val minHr: Double?,
        val maxHr: Double?,
        val restingHr: Double?,           // median HR of "Resting"-tagged readings (fallback: lowest quartile)
        val hrTrend: List<Point>,         // reliable HRs over time, ascending
        val perDay: List<Bucket>,         // daily buckets ascending (count = recordings, avgHr = reliable)
        val perWeek: List<Bucket>,        // weekly buckets ascending
        val histogram: List<Bin>,         // HR distribution, 5-bpm bins
        val rhythmCounts: List<Pair<String, Int>>,   // rhythm label -> count, most common first
        val tagStats: List<TagStat>,      // most used first
        val questionnaireStats: List<QStat>,
    )

    /** All distinct tags across recordings (for the filter UI). */
    fun tags(metas: List<RecordingMeta>): List<String> = metas.flatMap { it.tags }.distinct().sorted()

    fun summarize(metas: List<RecordingMeta>, zone: ZoneId = ZoneId.systemDefault()): Data {
        val reliable = metas.filter { it.heartRateReliable && it.heartRateBpm != null }
        val hrs = reliable.mapNotNull { it.heartRateBpm }.sorted()
        val trend = reliable.map { Point(it.id, it.startedAtMillis, it.heartRateBpm!!, it.rhythm) }.sortedBy { it.timeMs }

        val tagStats = metas.flatMap { m -> m.tags.map { it to m } }
            .groupBy({ it.first }, { it.second })
            .map { (tag, ms) -> TagStat(tag, ms.size, ms.filter { it.heartRateReliable }.mapNotNull { it.heartRateBpm }.avgOrNull()) }
            .sortedWith(compareByDescending<TagStat> { it.count }.thenBy { it.tag })

        val metrics = metas.flatMap { it.ratings.keys }.distinct()
        val qStats = metrics.map { metric ->
            val pairs = reliable.mapNotNull { m -> m.ratings[metric]?.let { r -> r to m.heartRateBpm!! } }
            QStat(metric, pairs.size, pearson(pairs),
                pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.average() }.toSortedMap())
        }.sortedByDescending { it.n }

        val restingTagged = reliable.filter { m -> m.tags.any { it.equals("Resting", true) } }.mapNotNull { it.heartRateBpm }
        val resting = when {
            restingTagged.isNotEmpty() -> restingTagged.sorted().median()
            hrs.size >= 4 -> hrs.take((hrs.size + 3) / 4).average()   // lowest quartile as a proxy
            else -> hrs.minOrNull()
        }

        return Data(
            count = metas.size,
            firstMs = metas.minByOrNull { it.startedAtMillis }?.startedAtMillis,
            lastMs = metas.maxByOrNull { it.startedAtMillis }?.startedAtMillis,
            reliableFraction = if (metas.isEmpty()) 0.0 else reliable.size.toDouble() / metas.size,
            avgHr = hrs.avgOrNull(),
            medianHr = if (hrs.isEmpty()) null else hrs.median(),
            stdHr = stdDev(hrs),
            minHr = hrs.minOrNull(),
            maxHr = hrs.maxOrNull(),
            restingHr = resting,
            hrTrend = trend,
            perDay = bucketByDay(metas, zone),
            perWeek = bucketByWeek(metas, zone),
            histogram = histogram(hrs),
            rhythmCounts = metas.groupingBy { it.rhythm }.eachCount().toList().sortedByDescending { it.second },
            tagStats = tagStats,
            questionnaireStats = qStats,
        )
    }

    private fun bucketByDay(metas: List<RecordingMeta>, zone: ZoneId): List<Bucket> =
        metas.groupBy { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate() }
            .toSortedMap()
            .map { (date, ms) ->
                Bucket(
                    date.atStartOfDay(zone).toInstant().toEpochMilli(),
                    "%s %d".format(date.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }, date.dayOfMonth),
                    ms.size,
                    ms.filter { it.heartRateReliable }.mapNotNull { it.heartRateBpm }.avgOrNull(),
                )
            }

    private fun bucketByWeek(metas: List<RecordingMeta>, zone: ZoneId): List<Bucket> =
        metas.groupBy {
            val d = Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate()
            d.get(IsoFields.WEEK_BASED_YEAR) * 100 + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        }.toSortedMap().map { (_, ms) ->
            val first = ms.minByOrNull { it.startedAtMillis }!!
            val d = Instant.ofEpochMilli(first.startedAtMillis).atZone(zone).toLocalDate()
            Bucket(first.startedAtMillis,
                "wk %d".format(d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)),
                ms.size,
                ms.filter { it.heartRateReliable }.mapNotNull { it.heartRateBpm }.avgOrNull())
        }

    fun histogram(sortedHrs: List<Double>, bin: Int = 5): List<Bin> {
        if (sortedHrs.isEmpty()) return emptyList()
        val lo = (sortedHrs.first().toInt() / bin) * bin
        val hi = (sortedHrs.last().toInt() / bin) * bin + bin
        return (lo until hi step bin).map { b ->
            Bin(b, b + bin, sortedHrs.count { it >= b && it < b + bin })
        }
    }

    private fun List<Double>.avgOrNull(): Double? = if (isEmpty()) null else average()
    private fun List<Double>.median(): Double {   // assumes sorted
        val n = size
        return if (n % 2 == 1) this[n / 2] else (this[n / 2 - 1] + this[n / 2]) / 2
    }
    private fun stdDev(xs: List<Double>): Double? {
        if (xs.size < 2) return null
        val m = xs.average()
        return sqrt(xs.sumOf { (it - m) * (it - m) } / (xs.size - 1))
    }

    /** Pearson correlation, or null with fewer than 3 points or no variance in either axis. */
    fun pearson(pairs: List<Pair<Int, Double>>): Double? {
        if (pairs.size < 3) return null
        val xs = pairs.map { it.first.toDouble() }
        val ys = pairs.map { it.second }
        val mx = xs.average(); val my = ys.average()
        var sxy = 0.0; var sxx = 0.0; var syy = 0.0
        for (i in pairs.indices) {
            val dx = xs[i] - mx; val dy = ys[i] - my
            sxy += dx * dy; sxx += dx * dx; syy += dy * dy
        }
        if (sxx == 0.0 || syy == 0.0) return null
        return sxy / sqrt(sxx * syy)
    }
}
