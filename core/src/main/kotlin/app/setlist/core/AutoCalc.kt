package app.setlist.core

import kotlin.math.roundToLong

/**
 * Auto-calculation of the third of distance, duration and speed (PRD 4.5). Pure logic.
 * A typed value always wins over a calculated one; calculated values are tracked in a
 * per-set bit mask indexed by [FieldType.ordinal] (PACE shares the SPEED bit).
 */
object AutoCalc {
    data class Result(val values: SetValues, val autoMask: Int)

    private val trio = listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED)

    private fun inTrio(field: FieldType): Boolean = field in trio || field == FieldType.PACE

    private fun bit(field: FieldType): Int {
        val f = if (field == FieldType.PACE) FieldType.SPEED else field
        return 1 shl f.ordinal
    }

    private val trioMask: Int = trio.fold(0) { acc, f -> acc or bit(f) }

    /** A value that may take part in a calculation: present, finite and not negative. */
    private fun usable(x: Double?): Boolean = x != null && x.isFinite() && x >= 0.0

    /** True if the quantity behind [field] is marked auto-calculated in [autoMask]. PACE answers for SPEED. */
    fun isAuto(autoMask: Int, field: FieldType): Boolean =
        inTrio(field) && (autoMask and bit(field)) != 0

    /** True if [columns] show the quantity behind [field]. A Pace column shows the speed. */
    private fun shown(field: FieldType, columns: List<FieldType>): Boolean = when (field) {
        FieldType.SPEED, FieldType.PACE -> FieldType.SPEED in columns || FieldType.PACE in columns
        else -> field in columns
    }

    /** One of each stored quantity: every field except PACE, which is a view of SPEED. */
    private val stored = FieldType.entries.filter { it != FieldType.PACE }

    /**
     * The part of a row that [columns] show: values of fields outside them are left out,
     * then the calculated third value is re-derived from what is left. For planned values
     * (PRD 4.10), where a removed column's values stay in storage but are not shown or used.
     */
    fun restrictTo(values: SetValues, autoMask: Int, columns: List<FieldType>): Result {
        var v = SetValues.EMPTY
        var mask = 0
        for (field in stored) {
            if (!shown(field, columns)) continue
            v = v.with(field, values[field])
            if (isAuto(autoMask, field)) mask = mask or bit(field)
        }
        return recalculate(v, mask, columns)
    }

    /**
     * [edited] for the fields that [columns] show and [kept] for every other field. For
     * saving a row that was edited through its columns without losing what it holds for
     * columns that were removed. [restrictTo] of the result gives [edited] back.
     */
    fun withHidden(edited: Result, kept: Result, columns: List<FieldType>): Result {
        var v = edited.values
        var mask = edited.autoMask and trioMask
        for (field in stored) {
            if (shown(field, columns)) continue
            v = v.with(field, kept.values[field])
            mask = if (isAuto(kept.autoMask, field)) mask or bit(field) else mask and bit(field).inv()
        }
        return Result(v, mask)
    }

    /** Applies one typed edit and returns the row's new values and mask. */
    fun applyEdit(
        values: SetValues,
        autoMask: Int,
        columns: List<FieldType>,
        edited: FieldType,
        newValue: Double?,
    ): Result {
        val written = values.with(edited, newValue)
        if (!inTrio(edited)) return Result(written, autoMask and trioMask)
        return recalculate(written, autoMask and bit(edited).inv(), columns)
    }

    /** Re-derives calculated values without an edit (for example after the visible columns changed). */
    fun recalculate(values: SetValues, autoMask: Int, columns: List<FieldType>): Result {
        var v = values
        var mask = autoMask and trioMask
        val speedVisible = FieldType.SPEED in columns || FieldType.PACE in columns
        // Typed negative or non-finite values count as absent. Accepted, because
        // FieldCodec.parse never produces such values.
        val typed = trio.filter { usable(v[it]) && (mask and bit(it)) == 0 }

        if (typed.size == 2) {
            val target = trio.first { it !in typed }
            val visible = when (target) {
                FieldType.DISTANCE -> FieldType.DISTANCE in columns
                FieldType.DURATION -> FieldType.DURATION in columns
                else -> speedVisible
            }
            if (visible) {
                val d = v.distanceM
                val t = v.durationS
                val s = v.speedMps
                val calc: Double? = when (target) {
                    FieldType.DISTANCE -> s!! * t!!
                    FieldType.DURATION -> if (s!! > 0.0) {
                        val q = d!! / s
                        if (q.isFinite() && q < Long.MAX_VALUE.toDouble()) q.roundToLong().toDouble() else null
                    } else {
                        null
                    }
                    else -> if (t!! > 0.0) d!! / t else null
                }
                val ok = calc != null && calc.isFinite() && calc >= 0.0
                v = v.with(target, if (ok) calc else null)
                mask = if (ok) mask or bit(target) else mask and bit(target).inv()
                return Result(v, mask)
            }
        }
        for (q in trio) {
            if ((mask and bit(q)) != 0) {
                v = v.with(q, null)
                mask = mask and bit(q).inv()
            }
        }
        return Result(v, mask)
    }
}
