package app.setlist.ui.progress

import app.setlist.core.DistanceUnit
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.Metric
import app.setlist.core.MetricKind
import app.setlist.core.Metrics
import app.setlist.core.RecordType
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import app.setlist.core.formatClock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** True when speeds of an exercise with these [columns] are shown as pace (Pace column, no Speed column). */
fun showsPace(columns: List<FieldType>): Boolean = FieldType.PACE in columns && FieldType.SPEED !in columns

/** A stored SI [value] of a [kind] as text in the user's units, with its unit. */
fun formatKind(kind: MetricKind, value: Double, columns: List<FieldType>, units: UnitPrefs): String = when (kind) {
    MetricKind.WEIGHT, MetricKind.VOLUME -> "${FieldCodec.format(FieldType.WEIGHT, value, units)} ${units.weight.symbol}"
    MetricKind.REPS -> FieldCodec.format(FieldType.REPS, value, units)
    MetricKind.DISTANCE -> "${FieldCodec.format(FieldType.DISTANCE, value, units)} ${units.distance.symbol}"
    MetricKind.SPEED ->
        if (showsPace(columns)) {
            "${FieldCodec.format(FieldType.PACE, value, units)} min/${units.distance.symbol}"
        } else {
            "${FieldCodec.format(FieldType.SPEED, value, units)} ${if (units.distance == DistanceUnit.KM) "km/h" else "mph"}"
        }
    MetricKind.DURATION -> formatClock(Math.round(value))
}

fun formatMetric(metric: Metric, value: Double, columns: List<FieldType>, units: UnitPrefs): String =
    formatKind(metric.kind, value, columns, units)

/** The metric's name, with "speed" read as "pace" for pace exercises. */
fun metricLabel(metric: Metric, columns: List<FieldType>): String =
    if (metric.kind == MetricKind.SPEED && showsPace(columns)) metric.label.replace("speed", "pace") else metric.label

fun recordKind(type: RecordType): MetricKind = when (type) {
    RecordType.HEAVIEST_WEIGHT, RecordType.BEST_1RM -> MetricKind.WEIGHT
    RecordType.MOST_REPS -> MetricKind.REPS
    RecordType.LONGEST_DISTANCE -> MetricKind.DISTANCE
    RecordType.BEST_SPEED -> MetricKind.SPEED
    RecordType.LONGEST_DURATION -> MetricKind.DURATION
}

fun recordLabel(type: RecordType, columns: List<FieldType>): String =
    if (type == RecordType.BEST_SPEED && showsPace(columns)) "Best pace" else type.label

/** One set on one line, in the exercise's column order. */
fun formatSetLine(set: SetValues, columns: List<FieldType>, units: UnitPrefs): String {
    val parts = columns.mapNotNull { field ->
        val v = set[field]
            ?: (if (field == FieldType.SPEED || field == FieldType.PACE) Metrics.speedOf(set) else null)
            ?: return@mapNotNull null
        val text = FieldCodec.format(field, v, units)
        if (text.isEmpty()) return@mapNotNull null
        when (field) {
            FieldType.WEIGHT -> "$text ${units.weight.symbol}"
            FieldType.REPS -> "$text reps"
            FieldType.DISTANCE -> "$text ${units.distance.symbol}"
            FieldType.DURATION -> text
            FieldType.SPEED, FieldType.PACE -> "$text ${FieldCodec.header(field, units)}"
            FieldType.INCLINE -> "$text%"
            FieldType.RPE -> "RPE $text"
        }
    }
    return if (parts.isEmpty()) "-" else parts.joinToString("  ·  ")
}

private val LongDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
private val ShortDate = DateTimeFormatter.ofPattern("d MMM yy", Locale.ENGLISH)
private val WeekDate = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

fun formatLongDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    LongDate.format(Instant.ofEpochMilli(millis).atZone(zone))

fun formatShortDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    ShortDate.format(Instant.ofEpochMilli(millis).atZone(zone))

fun formatWeekDate(date: java.time.LocalDate): String = WeekDate.format(date)
