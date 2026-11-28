package app.setlist.core

import java.math.BigDecimal
import java.math.RoundingMode

/** Outcome of parsing what was typed into a set field. */
sealed interface ParseResult {
    /** A valid entry, converted to the stored SI value. */
    data class Value(val si: Double) : ParseResult

    /** Nothing typed: the field is cleared. */
    data object Empty : ParseResult

    /** Not (yet) a valid entry: nothing is written. */
    data object Invalid : ParseResult
}

/**
 * Converts between the stored SI value of a field and the text shown and typed in
 * the user's units (PRD 4.5 field table). This is the only place display units are
 * applied.
 *
 * Status: Weight, Reps, Distance, Speed, Incline and RPE use plain decimals here.
 * Duration and Pace accept `mm:ss` and `h:mm:ss`. The exact acceptance and rounding
 * rules of the PRD are completed and tested in milestone M2.
 */
object FieldCodec {
    /** Column header for [field], for example "kg", "Reps" or "km/h". */
    fun header(field: FieldType, units: UnitPrefs): String = when (field) {
        FieldType.WEIGHT -> units.weight.symbol
        FieldType.REPS -> "Reps"
        FieldType.DISTANCE -> units.distance.symbol
        FieldType.DURATION -> "Time"
        FieldType.SPEED -> if (units.distance == DistanceUnit.KM) "km/h" else "mph"
        FieldType.PACE -> "min/${units.distance.symbol}"
        FieldType.INCLINE -> "%"
        FieldType.RPE -> "RPE"
    }

    /** True if [field] is typed as a clock value rather than a number. */
    fun isClock(field: FieldType): Boolean = field == FieldType.DURATION || field == FieldType.PACE

    /** Text for a stored SI value in the user's units. */
    fun format(field: FieldType, si: Double, units: UnitPrefs): String = when (field) {
        FieldType.WEIGHT -> decimal(si / units.weight.kgPerUnit, 2)
        FieldType.REPS -> si.toLong().toString()
        FieldType.DISTANCE -> decimal(si / units.distance.metresPerUnit, 2)
        FieldType.DURATION -> formatClock(Math.round(si))
        FieldType.SPEED -> decimal(si * 3600.0 / units.distance.metresPerUnit, 1)
        FieldType.PACE -> if (si <= 0.0) "" else formatClock(Math.round(units.distance.metresPerUnit / si))
        FieldType.INCLINE -> decimal(si, 1)
        FieldType.RPE -> decimal(si, 1)
    }

    /** Parses typed text in the user's units into the stored SI value. */
    fun parse(field: FieldType, text: String, units: UnitPrefs): ParseResult {
        val t = text.trim()
        if (t.isEmpty()) return ParseResult.Empty
        return when (field) {
            FieldType.WEIGHT -> number(t)?.let { ParseResult.Value(it * units.weight.kgPerUnit) }
            FieldType.REPS -> t.toLongOrNull()?.takeIf { it in 0..100_000 }?.let { ParseResult.Value(it.toDouble()) }
            FieldType.DISTANCE -> number(t)?.let { ParseResult.Value(it * units.distance.metresPerUnit) }
            FieldType.DURATION -> clockSeconds(t)?.let { ParseResult.Value(it.toDouble()) }
            FieldType.SPEED -> number(t)?.let { ParseResult.Value(it * units.distance.metresPerUnit / 3600.0) }
            FieldType.PACE -> clockSeconds(t)?.takeIf { it > 0 }
                ?.let { ParseResult.Value(units.distance.metresPerUnit / it) }
            FieldType.INCLINE -> number(t)?.let { ParseResult.Value(it) }
            FieldType.RPE -> number(t)?.takeIf { it in 1.0..10.0 && (it * 2) % 1.0 == 0.0 }?.let { ParseResult.Value(it) }
        } ?: ParseResult.Invalid
    }

    /** Whether two stored values would look the same to the user in [field]. */
    fun sameDisplay(field: FieldType, a: Double?, b: Double?, units: UnitPrefs): Boolean {
        if (a == null || b == null) return a == b
        return format(field, a, units) == format(field, b, units)
    }

    private fun number(text: String): Double? {
        val normalised = text.replace(',', '.')
        if (!normalised.matches(Regex("""\d{0,7}(\.\d{0,3})?""")) || normalised == ".") return null
        return normalised.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    }

    /** `ss`... is not accepted: `mm:ss` or `h:mm:ss` only, seconds and minutes parts below 60. */
    private fun clockSeconds(text: String): Long? {
        val parts = text.split(':')
        if (parts.size !in 2..3 || parts.any { it.isEmpty() || it.length > 3 || !it.all(Char::isDigit) }) return null
        val numbers = parts.map { it.toLong() }
        return if (parts.size == 2) {
            val (m, s) = numbers
            if (parts[1].length != 2 || s >= 60) null else m * 60 + s
        } else {
            val (h, m, s) = numbers
            if (parts[1].length != 2 || parts[2].length != 2 || m >= 60 || s >= 60) null else h * 3600 + m * 60 + s
        }
    }

    private fun decimal(value: Double, maxPlaces: Int): String =
        BigDecimal.valueOf(value).setScale(maxPlaces, RoundingMode.HALF_UP).stripTrailingZeros().let {
            if (it.scale() < 0) it.setScale(0) else it
        }.toPlainString()
}
