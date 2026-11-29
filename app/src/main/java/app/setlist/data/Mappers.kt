package app.setlist.data

import app.setlist.core.AutoCalc
import app.setlist.core.FieldType
import app.setlist.core.Placeholders
import app.setlist.core.SetValues
import app.setlist.data.db.ExerciseWithColumns
import app.setlist.data.db.RoutineSetEntity
import app.setlist.data.db.RoutineWithExercises
import app.setlist.data.db.SetEntity
import app.setlist.data.db.WorkoutEntity
import app.setlist.data.db.WorkoutExerciseWithSets
import app.setlist.data.db.WorkoutSummaryRow
import app.setlist.data.db.WorkoutWithExercises
import app.setlist.data.model.Exercise
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineExercise
import app.setlist.data.model.RoutineSet
import app.setlist.data.model.Workout
import app.setlist.data.model.WorkoutDetail
import app.setlist.data.model.WorkoutExercise
import app.setlist.data.model.WorkoutSet
import app.setlist.data.model.WorkoutSummary

internal fun ExerciseWithColumns.toModel() = Exercise(
    id = exercise.id,
    name = exercise.name,
    category = exercise.category,
    archived = exercise.archived,
    restSeconds = exercise.restSeconds,
    columns = columns.sortedBy { it.position }.map { it.field },
)

internal fun WorkoutEntity.toModel() = Workout(
    id = id,
    name = name,
    startedAt = startedAt,
    finishedAt = finishedAt,
    note = note,
    routineId = routineId,
)

internal fun SetEntity.values() = SetValues(
    weightKg = weightKg,
    reps = reps,
    distanceM = distanceM,
    durationS = durationS,
    speedMps = speedMps,
    inclinePct = inclinePct,
    rpe = rpe,
)

/** The row's stored plan: values and which of them were calculated. */
internal fun SetEntity.planResult() = AutoCalc.Result(
    SetValues(
        weightKg = planWeightKg,
        reps = planReps,
        distanceM = planDistanceM,
        durationS = planDurationS,
        speedMps = planSpeedMps,
        inclinePct = planInclinePct,
        rpe = planRpe,
    ),
    planAutoMask,
)

/** The row as last time's row: values and mask. */
internal fun SetEntity.result() = AutoCalc.Result(values(), autoMask)

/**
 * The placeholder of an active row: its plan merged with [last] (the same-numbered row of
 * the previous finished workout, or null). Used both to show it and to fill it on a tick.
 */
internal fun SetEntity.placeholderResult(last: SetEntity?, columns: List<FieldType>): AutoCalc.Result? =
    Placeholders.merge(planResult(), last?.result(), columns)

internal fun SetEntity.toModel(placeholder: SetValues? = null) = WorkoutSet(
    id = id,
    position = position,
    done = done,
    values = values(),
    autoMask = autoMask,
    prType = prType,
    placeholder = placeholder,
)

internal fun WorkoutExerciseWithSets.toModel(previous: List<SetEntity>? = null): WorkoutExercise {
    val fields = columns.sortedBy { it.position }.map { it.field }
    return WorkoutExercise(
        id = workoutExercise.id,
        exerciseId = workoutExercise.exerciseId,
        name = exercise.name,
        position = workoutExercise.position,
        note = workoutExercise.note,
        columns = fields,
        sets = sets.sortedWith(compareBy({ it.position }, { it.id })).mapIndexed { i, s ->
            s.toModel(if (previous == null) null else s.placeholderResult(previous.getOrNull(i), fields)?.values)
        },
    )
}

/** [previous] maps exerciseId to the previous workout's sets in order; null for a finished workout (no placeholders). */
internal fun WorkoutWithExercises.toModel(previous: Map<Long, List<SetEntity>>? = null) = WorkoutDetail(
    workout = workout.toModel(),
    exercises = exercises.sortedBy { it.workoutExercise.position }
        .map { it.toModel(previous?.let { m -> m[it.workoutExercise.exerciseId] ?: emptyList() }) },
)

internal fun WorkoutSummaryRow.toModel() = WorkoutSummary(
    id = id,
    name = name,
    startedAt = startedAt,
    finishedAt = finishedAt,
    exerciseCount = exerciseCount,
    prCount = prCount,
)

internal fun RoutineSetEntity.values() = SetValues(
    weightKg = weightKg,
    reps = reps,
    distanceM = distanceM,
    durationS = durationS,
    speedMps = speedMps,
    inclinePct = inclinePct,
    rpe = rpe,
)

/** The routine in its exercises' current columns: a removed column's planned values are left out. */
internal fun RoutineWithExercises.toModel() = Routine(
    id = routine.id,
    name = routine.name,
    exercises = exercises.sortedWith(compareBy({ it.entry.position }, { it.entry.id })).map {
        val columns = it.columns.sortedBy { c -> c.position }.map { c -> c.field }
        RoutineExercise(
            exerciseId = it.entry.exerciseId,
            name = it.exercise.name,
            category = it.exercise.category,
            columns = columns,
            sets = it.sets.sortedWith(compareBy({ s -> s.position }, { s -> s.id }))
                .take(Routine.MAX_SETS)
                .map { s ->
                    val shown = AutoCalc.restrictTo(s.values(), s.autoMask, columns)
                    RoutineSet(id = s.id, values = shown.values, autoMask = shown.autoMask)
                }
                .ifEmpty { listOf(RoutineSet()) },
        )
    },
)
