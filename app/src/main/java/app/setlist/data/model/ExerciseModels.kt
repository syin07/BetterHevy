package app.setlist.data.model

import app.setlist.core.Category
import app.setlist.core.FieldType

// What the repositories hand to the UI. Screens never see Room entities.

data class Exercise(
    val id: Long,
    val name: String,
    val category: Category,
    val archived: Boolean,
    /** See ExerciseEntity.restSeconds: null follows the default, 0 is Off. */
    val restSeconds: Int?,
    /** Set columns in display order. */
    val columns: List<FieldType>,
)
