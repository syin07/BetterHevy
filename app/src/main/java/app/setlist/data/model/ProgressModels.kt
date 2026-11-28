package app.setlist.data.model

import app.setlist.core.FieldType
import app.setlist.core.Metric
import app.setlist.core.SetValues

/** One finished workout's completed sets of one exercise. */
data class ExercisePoint(val workoutId: Long, val startedAt: Long, val sets: List<SetValues>)

/** Everything the exercise graph screen needs. Points are oldest first. */
data class ExerciseHistory(
    val exerciseId: Long,
    val name: String,
    val columns: List<FieldType>,
    val points: List<ExercisePoint>,
)

/** One row of the "exercises you have logged" list. */
data class LoggedExercise(
    val exerciseId: Long,
    val name: String,
    val lastLoggedAt: Long,
    /** First of Metrics.available over all its completed sets; null when it has no usable data. */
    val defaultMetric: Metric?,
    /** The default metric's value per workout, oldest first, at most the latest 20, workouts without a value left out. */
    val trend: List<Double>,
)
