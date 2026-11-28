package app.setlist.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** What kind of quantity a metric's value is, so the UI can format it. All values are SI. */
enum class MetricKind { WEIGHT, REPS, VOLUME, DISTANCE, SPEED, DURATION }

/** The constant names may be stored; never rename one. */
enum class Metric(val label: String, val kind: MetricKind) {
    ESTIMATED_1RM("Estimated one-rep max", MetricKind.WEIGHT),
    HEAVIEST_WEIGHT("Heaviest weight", MetricKind.WEIGHT),
    VOLUME("Volume", MetricKind.VOLUME),
    MOST_REPS("Most reps in a set", MetricKind.REPS),
    TOTAL_REPS("Total reps", MetricKind.REPS),
    BEST_SPEED("Best speed", MetricKind.SPEED),
    AVERAGE_SPEED("Average speed", MetricKind.SPEED),
    TOTAL_DISTANCE("Total distance", MetricKind.DISTANCE),
    LONGEST_DISTANCE("Longest set distance", MetricKind.DISTANCE),
    TOTAL_DURATION("Total duration", MetricKind.DURATION),
    LONGEST_DURATION("Longest duration", MetricKind.DURATION),
}

object Metrics {
    private const val MAX_EPLEY_REPS = 12

    /** A finite, non-negative value, else null. */
    private fun clean(x: Double?): Double? = x?.takeIf { it.isFinite() && it >= 0.0 }

    private fun cleanReps(r: Int?): Int? = r?.takeIf { it >= 0 }

    private fun cleanSpeed(set: SetValues): Double? = clean(set.speedMps)?.takeIf { it > 0.0 }

    /** Epley estimate for one set, or null when the rule gives none (no weight, reps below 1 or above 12). */
    fun estimatedOneRepMax(weightKg: Double?, reps: Int?): Double? {
        val w = clean(weightKg) ?: return null
        return when {
            reps == null -> null
            reps == 1 -> w
            reps in 2..MAX_EPLEY_REPS -> w * (1 + reps / 30.0)
            else -> null
        }
    }

    /** A set's speed: its stored speedMps if present and positive, else distance / duration when both are present and duration is positive, else null. */
    fun speedOf(set: SetValues): Double? {
        cleanSpeed(set)?.let { return it }
        val d = clean(set.distanceM) ?: return null
        val t = clean(set.durationS)?.takeIf { it > 0.0 } ?: return null
        return (d / t).takeIf { it.isFinite() }
    }

    /**
     * The metrics to offer for an exercise, given all of its completed sets across
     * history. The first is the default. Empty when there is no usable data.
     */
    fun available(sets: List<SetValues>): List<Metric> {
        val result = LinkedHashSet<Metric>()
        val hasWeightAndReps = sets.any { clean(it.weightKg) != null && cleanReps(it.reps) != null }
        val hasReps = sets.any { cleanReps(it.reps) != null }
        if (hasWeightAndReps) {
            result += listOf(Metric.ESTIMATED_1RM, Metric.HEAVIEST_WEIGHT, Metric.VOLUME, Metric.MOST_REPS)
        } else if (hasReps) {
            result += listOf(Metric.MOST_REPS, Metric.TOTAL_REPS)
        }
        val hasDistance = sets.any { clean(it.distanceM) != null }
        val hasDistanceAndTime = sets.any {
            // A usable time is a positive duration or a positive speed: the same rule
            // speedOf uses, so the default metric of this row always has a value.
            clean(it.distanceM) != null && ((clean(it.durationS) ?: 0.0) > 0.0 || cleanSpeed(it) != null)
        }
        if (hasDistanceAndTime) {
            result += listOf(Metric.BEST_SPEED, Metric.AVERAGE_SPEED, Metric.TOTAL_DISTANCE, Metric.TOTAL_DURATION)
        } else if (hasDistance) {
            result += listOf(Metric.TOTAL_DISTANCE, Metric.LONGEST_DISTANCE)
        }
        if (!hasDistance && sets.any { clean(it.durationS) != null }) {
            result += listOf(Metric.LONGEST_DURATION, Metric.TOTAL_DURATION)
        }
        return result.toList()
    }

    /** The value of [metric] for one workout's completed sets of the exercise, or null when those sets have no data for it. */
    fun value(metric: Metric, sets: List<SetValues>): Double? {
        val v: Double? = when (metric) {
            Metric.ESTIMATED_1RM ->
                sets.mapNotNull { estimatedOneRepMax(it.weightKg, it.reps) }.maxOrNull()
            Metric.HEAVIEST_WEIGHT -> sets.mapNotNull { clean(it.weightKg) }.maxOrNull()
            Metric.VOLUME -> sets.mapNotNull { s ->
                val w = clean(s.weightKg)
                val r = cleanReps(s.reps)
                if (w != null && r != null) w * r else null
            }.sumOrNull()
            Metric.MOST_REPS -> sets.mapNotNull { cleanReps(it.reps) }.maxOrNull()?.toDouble()
            Metric.TOTAL_REPS -> sets.mapNotNull { cleanReps(it.reps) }.let { r ->
                if (r.isEmpty()) null else r.sumOf { it.toDouble() }
            }
            Metric.BEST_SPEED -> sets.mapNotNull { speedOf(it) }.maxOrNull()
            Metric.AVERAGE_SPEED -> averageSpeed(sets)
            Metric.TOTAL_DISTANCE -> sets.mapNotNull { clean(it.distanceM) }.sumOrNull()
            Metric.LONGEST_DISTANCE -> sets.mapNotNull { clean(it.distanceM) }.maxOrNull()
            Metric.TOTAL_DURATION -> sets.mapNotNull { effectiveDuration(it) }.sumOrNull()
            Metric.LONGEST_DURATION -> sets.mapNotNull { clean(it.durationS) }.maxOrNull()
        }
        return v?.takeIf { it.isFinite() }
    }

    private fun List<Double>.sumOrNull(): Double? = if (isEmpty()) null else sum()

    /** Stored duration, else distance / speed when both are present. */
    private fun effectiveDuration(s: SetValues): Double? {
        clean(s.durationS)?.let { return it }
        val d = clean(s.distanceM) ?: return null
        val sp = cleanSpeed(s) ?: return null
        return (d / sp).takeIf { it.isFinite() }
    }

    private fun averageSpeed(sets: List<SetValues>): Double? {
        var dist = 0.0
        var time = 0.0
        for (s in sets) {
            val d = clean(s.distanceM) ?: continue
            val t = effectiveDuration(s)?.takeIf { it > 0.0 } ?: continue
            dist += d
            time += t
        }
        return if (time > 0.0) dist / time else null
    }
}

/** One week of the overview charts. */
data class WeekTotal(val weekStart: LocalDate, val workouts: Int, val totalSeconds: Long)

/**
 * The last [weeks] weeks ending with the week containing [today], oldest first, weeks
 * running Monday to Sunday. Each finished workout is given as its start and end time in
 * epoch milliseconds and belongs to the week of its start time in [zone].
 */
fun weeklyTotals(
    workouts: List<Pair<Long, Long>>,
    today: LocalDate,
    zone: ZoneId,
    weeks: Int = 12,
): List<WeekTotal> {
    if (weeks <= 0) return emptyList()
    val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val starts = (weeks - 1 downTo 0).map { thisMonday.minusWeeks(it.toLong()) }
    val counts = HashMap<LocalDate, Int>()
    val seconds = HashMap<LocalDate, Long>()
    for ((start, end) in workouts) {
        val day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        val monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        if (monday < starts.first() || monday > thisMonday) continue
        counts[monday] = (counts[monday] ?: 0) + 1
        val secs = if (end > start) (end - start) / 1000 else 0L
        seconds[monday] = (seconds[monday] ?: 0L) + secs
    }
    return starts.map { WeekTotal(it, counts[it] ?: 0, seconds[it] ?: 0L) }
}
