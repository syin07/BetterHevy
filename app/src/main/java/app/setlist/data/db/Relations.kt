package app.setlist.data.db

import androidx.room.Embedded
import androidx.room.Relation

data class ExerciseWithColumns(
    @Embedded val exercise: ExerciseEntity,
    @Relation(parentColumn = "id", entityColumn = "exerciseId")
    val columns: List<ExerciseColumnEntity>,
)

data class WorkoutExerciseWithSets(
    @Embedded val workoutExercise: WorkoutExerciseEntity,
    @Relation(parentColumn = "exerciseId", entityColumn = "id")
    val exercise: ExerciseEntity,
    @Relation(parentColumn = "exerciseId", entityColumn = "exerciseId")
    val columns: List<ExerciseColumnEntity>,
    @Relation(parentColumn = "id", entityColumn = "workoutExerciseId")
    val sets: List<SetEntity>,
)

data class WorkoutWithExercises(
    @Embedded val workout: WorkoutEntity,
    @Relation(
        entity = WorkoutExerciseEntity::class,
        parentColumn = "id",
        entityColumn = "workoutId",
    )
    val exercises: List<WorkoutExerciseWithSets>,
)

data class ExerciseNameRow(
    val id: Long,
    val name: String,
)

/** When an exercise was last used in a workout. */
data class ExerciseUsageRow(
    val exerciseId: Long,
    val lastUsedAt: Long,
)

/** One row of the History list. */
data class WorkoutSummaryRow(
    val id: Long,
    val name: String,
    val startedAt: Long,
    val finishedAt: Long,
    val exerciseCount: Int,
    val prCount: Int,
)

/** A workout's detail plus, per exercise, the previous finished workout's sets (active workouts only). */
data class WorkoutSnapshot(
    val workout: WorkoutWithExercises,
    val previousSets: Map<Long, List<SetEntity>>,
)

data class RoutineExerciseWithExercise(
    @Embedded val entry: RoutineExerciseEntity,
    @Relation(parentColumn = "exerciseId", entityColumn = "id")
    val exercise: ExerciseEntity,
    @Relation(parentColumn = "exerciseId", entityColumn = "exerciseId")
    val columns: List<ExerciseColumnEntity>,
    @Relation(parentColumn = "id", entityColumn = "routineExerciseId")
    val sets: List<RoutineSetEntity>,
)

/** A stored routine set and the exercise it is planned for. */
data class RoutineSetOfExercise(
    @Embedded val set: RoutineSetEntity,
    val exerciseId: Long,
)

data class RoutineWithExercises(
    @Embedded val routine: RoutineEntity,
    @Relation(
        entity = RoutineExerciseEntity::class,
        parentColumn = "id",
        entityColumn = "routineId",
    )
    val exercises: List<RoutineExerciseWithExercise>,
)

/** One exercise card of a workout and how many set rows it has. */
data class CardSetCountRow(
    val exerciseId: Long,
    val setCount: Int,
)

/** A finished workout's start and end, for the weekly charts. */
data class FinishedTimesRow(
    val startedAt: Long,
    val finishedAt: Long,
)

/** One completed set of a finished workout, with what is needed to group it. */
data class ProgressSetRow(
    val workoutId: Long,
    val startedAt: Long,
    val exerciseId: Long,
    val weightKg: Double?,
    val reps: Int?,
    val distanceM: Double?,
    val durationS: Double?,
    val speedMps: Double?,
    val inclinePct: Double?,
    val rpe: Double?,
)

/** One completed set of an exercise with what is needed to order it in the exercise's history. */
data class RecordSetRow(
    val id: Long,
    val prType: String?,
    val workoutId: Long,
    val startedAt: Long,
    val finishedAt: Long?,
    val cardPosition: Int,
    val setPosition: Int,
    val completedAt: Long?,
    val weightKg: Double?,
    val reps: Int?,
    val distanceM: Double?,
    val durationS: Double?,
    val speedMps: Double?,
)
