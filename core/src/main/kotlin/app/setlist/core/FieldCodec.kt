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
 * Parsing is strict per field and runs on every keystroke. Formatting rounds half-up
 * and round-trips: formatting a parsed, formatted value gives the same text.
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
    fun format(field: FieldType, si: Double, units: UnitPrefs): String {
        if (!si.isFinite()) return ""
        return when (field) {
            FieldType.WEIGHT -> decimal(si / units.weight.kgPerUnit, 2, trim = true)
            FieldType.REPS -> Math.round(si).toString()
            FieldType.DISTANCE -> decimal(si / units.distance.metresPerUnit, 2, trim = false)
            FieldType.DURATION -> formatClock(Math.round(si))
            FieldType.SPEED -> decimal(si * 3600.0 / units.distance.metresPerUnit, 1, trim = false)
            FieldType.PACE -> if (si <= 0.0) "" else paceText(Math.round(units.distance.metresPerUnit / si))
            FieldType.INCLINE -> decimal(si, 1, trim = true)
            FieldType.RPE -> decimal(si, 1, trim = true)
        }
    }

    /** Parses typed text in the user's units into the stored SI value. */
    fun parse(field: FieldType, text: String, units: UnitPrefs): ParseResult {
        val t = text.trim()
        if (t.isEmpty()) return ParseResult.Empty
        val si: Double? = when (field) {
            // Maximums are on the stored SI value, using the larger of the two unit bounds
            // (9999.99 kg, 9999.99 mi, 999.9 mph), so a value entered in one system can
            // always be shown and re-entered in the other.
            FieldType.WEIGHT -> decimalIn(t, 2, BigDecimal("9999.99"), units.weight.kgPerUnit)?.let { it * units.weight.kgPerUnit }
            FieldType.REPS -> if (t.length <= 4 && t.all(::isAsciiDigit)) t.toDouble() else null
            FieldType.DISTANCE ->
                decimalIn(t, 2, MAX_DISTANCE_M, units.distance.metresPerUnit)?.let { it * units.distance.metresPerUnit }
            FieldType.SPEED ->
                decimalIn(t, 1, MAX_SPEED_M_PER_H, units.distance.metresPerUnit)?.let { it * units.distance.metresPerUnit / 3600.0 }
            FieldType.INCLINE -> decimalIn(t, 1, BigDecimal("100"))
            FieldType.RPE -> decimalIn(t, 1, BigDecimal("10"))?.takeIf { it >= 1.0 && (it * 2) % 1.0 == 0.0 }
            FieldType.DURATION -> durationSeconds(t)?.toDouble()
            FieldType.PACE -> paceSeconds(t)?.takeIf { paceInRange(it, units.distance) }
                ?.let { units.distance.metresPerUnit / it }
        }
        return if (si == null) ParseResult.Invalid else ParseResult.Value(si)
    }

    /** Whether two stored values would look the same to the user in [field]. */
    fun sameDisplay(field: FieldType, a: Double?, b: Double?, units: UnitPrefs): Boolean {
        if (a == null || b == null) return a == b
        return format(field, a, units) == format(field, b, units)
    }

    /** Largest pace shown or accepted: 999:59. Slower paces show as empty. */
    private const val MAX_PACE_SECONDS = 999L * 60 + 59

    /**
     * Accepted paces: 0:30 to 600:00 per km, and the same range expressed per mile
     * (0:48 to 965:36). The two ranges map onto each other when a pace is shown in
     * the other unit and rounded to a whole second, so a pace typed in one system can
     * always be shown and typed again in the other, and its speed is always within
     * the speed limits.
     */
    private const val MIN_PACE_S_PER_KM = 30L
    private const val MAX_PACE_S_PER_KM = 600L * 60

    private fun paceInRange(seconds: Long, unit: DistanceUnit): Boolean {
        val perKm = unit.metresPerUnit / DistanceUnit.KM.metresPerUnit
        return seconds >= Math.round(MIN_PACE_S_PER_KM * perKm) && seconds <= Math.round(MAX_PACE_S_PER_KM * perKm)
    }

    // Larger-unit bounds in SI-per-unit terms: 9999.99 mi in metres, 999.9 mph in metres per hour.
    private val MAX_DISTANCE_M = BigDecimal("9999.99") * BigDecimal("1609.344")
    // Plus half a km/h display step (50 m/h): 999.9 mph shows as 1609.2 km/h, which must re-enter.
    private val MAX_SPEED_M_PER_H = BigDecimal("999.9") * BigDecimal("1609.344") + BigDecimal("50")

    /** Pace as `m:ss` in total minutes with ASCII digits (never `h:mm:ss`). */
    private fun paceText(seconds: Long): String =
        if (seconds > MAX_PACE_SECONDS) "" else "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

    private fun isAsciiDigit(c: Char) = c in '0'..'9'

    private fun digits(s: String) = s.isNotEmpty() && s.all(::isAsciiDigit)

    /**
     * A non-negative decimal with at most [maxPlaces] places (`.` or `,` separator) and at
     * most [max]. A trailing separator (`62.`) reads as the whole number.
     */
    private fun decimalIn(text: String, maxPlaces: Int, max: BigDecimal, factor: Double = 1.0): Double? {
        val t = text.replace(',', '.')
        val dot = t.indexOf('.')
        val whole = if (dot < 0) t else t.substring(0, dot)
        val frac = if (dot < 0) "" else t.substring(dot + 1)
        if (!whole.all(::isAsciiDigit) || !frac.all(::isAsciiDigit)) return null
        if (whole.isEmpty() && frac.isEmpty()) return null
        if (frac.length > maxPlaces || whole.length > 6) return null
        val value = BigDecimal(whole.ifEmpty { "0" } + "." + frac.ifEmpty { "0" })
        return if (value * BigDecimal.valueOf(factor) > max) null else value.toDouble()
    }

    /** Duration: `m:ss`, `mm:ss`, `mmm:ss`, `h:mm:ss`, or 1 to 6 digits read as `hhmmss`. */
    private fun durationSeconds(text: String): Long? {
        if (':' !in text) {
            if (text.length > 6 || !digits(text)) return null
            val p = text.padStart(6, '0')
            return hms(p.substring(0, 2), p.substring(2, 4), p.substring(4, 6))
        }
        val parts = text.split(':')
        return when {
            parts.size == 2 && parts[0].length in 1..3 -> minSec(parts[0], parts[1])
            parts.size == 3 && parts[0].length in 1..2 -> hms(parts[0], parts[1], parts[2])
            else -> null
        }
    }

    /** Pace: `m:ss`, `mm:ss`, `mmm:ss`, or 1 to 5 digits read as `mmmss`. */
    private fun paceSeconds(text: String): Long? {
        if (':' !in text) {
            if (text.length > 5 || !digits(text)) return null
            val p = text.padStart(5, '0')
            return minSec(p.substring(0, 3), p.substring(3, 5))
        }
        val parts = text.split(':')
        return if (parts.size == 2 && parts[0].length in 1..3) minSec(parts[0], parts[1]) else null
    }

    /** Minutes (any size) and exactly two seconds digits below 60. */
    private fun minSec(minutes: String, seconds: String): Long? {
        if (!digits(minutes) || seconds.length != 2 || !digits(seconds)) return null
        val s = seconds.toLong()
        return if (s >= 60) null else minutes.toLong() * 60 + s
    }

    /** Hours, then minutes and seconds as exactly two digits below 60. */
    private fun hms(hours: String, minutes: String, seconds: String): Long? {
        if (!digits(hours) || minutes.length != 2 || !digits(minutes)) return null
        val m = minutes.toLong()
        if (m >= 60) return null
        return minSec(minutes, seconds)?.let { hours.toLong() * 3600 + it }
    }

    private fun decimal(value: Double, places: Int, trim: Boolean): String {
        val d = BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP)
        val out = if (trim) d.stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it } else d
        return out.toPlainString()
    }
}
