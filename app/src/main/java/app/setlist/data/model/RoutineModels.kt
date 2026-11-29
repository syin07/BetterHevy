package app.setlist.data.model

import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.SetValues

// What the routine repository hands to the UI. Screens never see Room entities.

/**
 * One set of an exercise in a routine, with its planned values (PRD 4.10).
 *
 * [values] are SI and every one is optional. A routine that is read back holds only the
 * fields among its exercise's current columns; what the set holds for a removed column
 * stays in storage, unseen, and returns when the column does.
 *
 * [autoMask] marks which of distance, duration and speed were calculated rather than
 * typed, exactly as on a workout set (`AutoCalc` in core).
 *
 * [id] is the stored row, or 0 for a set that is not stored yet. Pass it back unchanged
 * when saving an edited routine: it is what lets the values of removed columns be kept.
 */
data class RoutineSet(
    val id: Long = 0,
    val values: SetValues = SetValues.EMPTY,
    val autoMask: Int = 0,
)

data class RoutineExercise(
    val exerciseId: Long,
    val name: String,
    val category: Category,
    /** The exercise's current columns, in display order. */
    val columns: List<FieldType>,
    /** In order; never empty. */
    val sets: List<RoutineSet>,
) {
    val setCount: Int get() = sets.size
}

data class Routine(val id: Long, val name: String, val exercises: List<RoutineExercise>) {
    companion object {
        /** An exercise in a routine has this many sets (PRD 4.10). */
        const val MIN_SETS = 1
        const val MAX_SETS = 20
    }
}

/** One exercise of a routine being saved: which exercise, and its sets in order. */
data class RoutineEntry(val exerciseId: Long, val sets: List<RoutineSet>) {
    /** [setCount] sets with no planned values. */
    constructor(exerciseId: Long, setCount: Int) :
        this(exerciseId, List(setCount.coerceIn(Routine.MIN_SETS, Routine.MAX_SETS)) { RoutineSet() })
}
