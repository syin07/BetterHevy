package app.setlist.core

/**
 * The values of one set, in SI units (PRD 3): kilograms, metres, seconds, metres per
 * second. Display units are applied only when formatting.
 *
 * Speed and Pace are two views of the same stored quantity, [speedMps].
 */
data class SetValues(
    val weightKg: Double? = null,
    val reps: Int? = null,
    val distanceM: Double? = null,
    val durationS: Double? = null,
    val speedMps: Double? = null,
    val inclinePct: Double? = null,
    val rpe: Double? = null,
) {
    /** The stored SI value behind [field], or null if it has none. */
    operator fun get(field: FieldType): Double? = when (field) {
        FieldType.WEIGHT -> weightKg
        FieldType.REPS -> reps?.toDouble()
        FieldType.DISTANCE -> distanceM
        FieldType.DURATION -> durationS
        FieldType.SPEED, FieldType.PACE -> speedMps
        FieldType.INCLINE -> inclinePct
        FieldType.RPE -> rpe
    }

    /** A copy with the stored SI value behind [field] replaced. */
    fun with(field: FieldType, value: Double?): SetValues = when (field) {
        FieldType.WEIGHT -> copy(weightKg = value)
        FieldType.REPS -> copy(reps = value?.toInt())
        FieldType.DISTANCE -> copy(distanceM = value)
        FieldType.DURATION -> copy(durationS = value)
        FieldType.SPEED, FieldType.PACE -> copy(speedMps = value)
        FieldType.INCLINE -> copy(inclinePct = value)
        FieldType.RPE -> copy(rpe = value)
    }

    /** True when no field has a value. */
    val isEmpty: Boolean
        get() = weightKg == null && reps == null && distanceM == null && durationS == null &&
            speedMps == null && inclinePct == null && rpe == null

    companion object {
        val EMPTY = SetValues()
    }
}
