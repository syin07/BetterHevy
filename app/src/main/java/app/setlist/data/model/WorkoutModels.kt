package app.setlist.data.model

import app.setlist.core.FieldType
import app.setlist.core.SetValues

// What the repositories hand to the UI. Screens never see Room entities.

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
    /**
     * What the row shows greyed and a tick fills in; active workouts only. Per field, the
     * routine's planned value if there is one, else the same-numbered set of the last
     * finished workout with this exercise (distance, duration and speed go together).
     */
    val placeholder: SetValues? = null,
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
