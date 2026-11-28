package app.setlist.data

import app.setlist.core.SetValues
import app.setlist.data.db.ExerciseWithColumns
import app.setlist.data.db.SetEntity
import app.setlist.data.db.WorkoutEntity
import app.setlist.data.db.WorkoutExerciseWithSets
import app.setlist.data.db.WorkoutSummaryRow
import app.setlist.data.db.WorkoutWithExercises
import app.setlist.data.model.Exercise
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

internal fun SetEntity.toModel() = WorkoutSet(
    id = id,
    position = position,
    done = done,
    values = values(),
    autoMask = autoMask,
    prType = prType,
)

internal fun WorkoutExerciseWithSets.toModel() = WorkoutExercise(
    id = workoutExercise.id,
    exerciseId = workoutExercise.exerciseId,
    name = exercise.name,
    position = workoutExercise.position,
    note = workoutExercise.note,
    columns = columns.sortedBy { it.position }.map { it.field },
    sets = sets.sortedBy { it.position }.map { it.toModel() },
)

internal fun WorkoutWithExercises.toModel() = WorkoutDetail(
    workout = workout.toModel(),
    exercises = exercises.sortedBy { it.workoutExercise.position }.map { it.toModel() },
)

internal fun WorkoutSummaryRow.toModel() = WorkoutSummary(
    id = id,
    name = name,
    startedAt = startedAt,
    finishedAt = finishedAt,
    exerciseCount = exerciseCount,
    prCount = prCount,
)
