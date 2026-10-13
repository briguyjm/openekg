package org.openekg.data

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
    data class Point(val timeMs: Long, val hr: Double)

    data class Data(
        val count: Int,
        val firstMs: Long?,
        val lastMs: Long?,
        val reliableFraction: Double,
        val avgHr: Double?,
        val minHr: Double?,
        val maxHr: Double?,
        val hrTrend: List<Point>,          // reliable HRs over time, ascending
        val tagStats: List<TagStat>,       // most used first
        val questionnaireStats: List<QStat>,
    )

    fun summarize(metas: List<RecordingMeta>): Data {
        val reliable = metas.filter { it.heartRateReliable && it.heartRateBpm != null }
        val hrs = reliable.mapNotNull { it.heartRateBpm }
        val trend = reliable.map { Point(it.startedAtMillis, it.heartRateBpm!!) }.sortedBy { it.timeMs }

        val tagStats = metas.flatMap { m -> m.tags.map { it to m } }
            .groupBy({ it.first }, { it.second })
            .map { (tag, ms) ->
                val tHr = ms.filter { it.heartRateReliable }.mapNotNull { it.heartRateBpm }
                TagStat(tag, ms.size, tHr.averageOrNull())
            }
            .sortedWith(compareByDescending<TagStat> { it.count }.thenBy { it.tag })

        val metrics = metas.flatMap { it.ratings.keys }.distinct()
        val qStats = metrics.map { metric ->
            val pairs = reliable.mapNotNull { m -> m.ratings[metric]?.let { r -> r to m.heartRateBpm!! } }
            val byRating = pairs.groupBy({ it.first }, { it.second })
                .mapValues { it.value.average() }.toSortedMap()
            QStat(metric, pairs.size, pearson(pairs), byRating)
        }.sortedByDescending { it.n }

        return Data(
            count = metas.size,
            firstMs = metas.minByOrNull { it.startedAtMillis }?.startedAtMillis,
            lastMs = metas.maxByOrNull { it.startedAtMillis }?.startedAtMillis,
            reliableFraction = if (metas.isEmpty()) 0.0 else reliable.size.toDouble() / metas.size,
            avgHr = hrs.averageOrNull(),
            minHr = hrs.minOrNull(),
            maxHr = hrs.maxOrNull(),
            hrTrend = trend,
            tagStats = tagStats,
            questionnaireStats = qStats,
        )
    }

    private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

    /** Pearson correlation, or null with fewer than 3 points or no variance in either axis. */
    fun pearson(pairs: List<Pair<Int, Double>>): Double? {
        if (pairs.size < 3) return null
        val n = pairs.size
        val xs = pairs.map { it.first.toDouble() }
        val ys = pairs.map { it.second }
        val mx = xs.average(); val my = ys.average()
        var sxy = 0.0; var sxx = 0.0; var syy = 0.0
        for (i in 0 until n) {
            val dx = xs[i] - mx; val dy = ys[i] - my
            sxy += dx * dy; sxx += dx * dx; syy += dy * dy
        }
        if (sxx == 0.0 || syy == 0.0) return null
        return sxy / sqrt(sxx * syy)
    }
}
