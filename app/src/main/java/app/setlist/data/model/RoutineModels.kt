package app.setlist.data.model

import app.setlist.core.Category
import app.setlist.core.FieldType

// What the routine repository hands to the UI. Screens never see Room entities.

data class RoutineExercise(
    val exerciseId: Long,
    val name: String,
    val category: Category,
    val columns: List<FieldType>,
    val setCount: Int,
)

data class Routine(val id: Long, val name: String, val exercises: List<RoutineExercise>)

/** One exercise of a routine being saved: which exercise and how many empty set rows. */
data class RoutineEntry(val exerciseId: Long, val setCount: Int)
