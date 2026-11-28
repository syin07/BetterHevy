package app.setlist.data.model

import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.SetValues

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

data class Workout(
    val id: Long,
    val name: String,
    val startedAt: Long,
    val finishedAt: Long?,
    val note: String,
    val routineId: Long?,
) {
    val isActive: Boolean get() = finishedAt == null
}

data class WorkoutSet(
    val id: Long,
    val position: Int,
    val done: Boolean,
    val values: SetValues,
    val autoMask: Int,
    val prType: String?,
)

data class WorkoutExercise(
    val id: Long,
    val exerciseId: Long,
    val name: String,
    val position: Int,
    val note: String,
    /** The exercise's current columns, in display order. */
    val columns: List<FieldType>,
    val sets: List<WorkoutSet>,
)

data class WorkoutDetail(
    val workout: Workout,
    val exercises: List<WorkoutExercise>,
)

/** One row of the History list. */
data class WorkoutSummary(
    val id: Long,
    val name: String,
    val startedAt: Long,
    val finishedAt: Long,
    val exerciseCount: Int,
    val prCount: Int,
) {
    val durationSeconds: Long get() = (finishedAt - startedAt) / 1000
}

/** Result of asking to finish a workout. */
sealed interface FinishResult {
    /** The workout is finished; [discardedSets] unticked rows were dropped. */
    data class Finished(val workoutId: Long, val discardedSets: Int) : FinishResult

    /** Nothing is ticked, so it can only be discarded (PRD 4.3). */
    data object NoCompletedSets : FinishResult
}
