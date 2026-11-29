package app.setlist.data

import app.setlist.core.AutoCalc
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

internal fun SetEntity.toModel(placeholder: SetValues? = null) = WorkoutSet(
    id = id,
    position = position,
    done = done,
    values = values(),
    autoMask = autoMask,
    prType = prType,
    placeholder = placeholder,
)

internal fun WorkoutExerciseWithSets.toModel(placeholders: List<SetValues>? = null) = WorkoutExercise(
    id = workoutExercise.id,
    exerciseId = workoutExercise.exerciseId,
    name = exercise.name,
    position = workoutExercise.position,
    note = workoutExercise.note,
    columns = columns.sortedBy { it.position }.map { it.field },
    sets = sets.sortedBy { it.position }.mapIndexed { i, s -> s.toModel(placeholders?.getOrNull(i)) },
)

/** [placeholders] maps exerciseId to the previous workout's set values in order; null for none. */
internal fun WorkoutWithExercises.toModel(placeholders: Map<Long, List<SetValues>>? = null) = WorkoutDetail(
    workout = workout.toModel(),
    exercises = exercises.sortedBy { it.workoutExercise.position }
        .map { it.toModel(placeholders?.get(it.workoutExercise.exerciseId)) },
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
