package app.setlist.data

import androidx.room.withTransaction
import app.setlist.core.Clock
import app.setlist.core.Metrics
import app.setlist.core.SetValues
import app.setlist.core.WeekTotal
import app.setlist.core.weeklyTotals
import app.setlist.data.db.ProgressSetRow
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.ExerciseHistory
import app.setlist.data.model.ExercisePoint
import app.setlist.data.model.LoggedExercise
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId

/**
 * The data behind the Progress tab. Every flow re-emits by itself when workouts,
 * cards, sets or exercises change (so after a past workout is edited, moved or
 * deleted, and after a workout is finished) and only when the result differs.
 * Only finished workouts and completed sets count.
 *
 * "Today" (for the weekly totals) is read from the clock only when the data changes,
 * so a flow left collecting across midnight on a Monday keeps showing the old week.
 * The Progress screen must therefore collect these flows only while it is visible and
 * collect again on resume, which also picks up a new week.
 */
class ProgressRepository(
    private val db: SetlistDatabase,
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val dao = db.progressDao()

    private fun changes(): Flow<Unit> = db.invalidationTracker
        .createFlow("workouts", "workout_exercises", "sets", "exercises", "exercise_columns")
        .map { }

    /**
     * The last [weeks] weeks, oldest first (see core weeklyTotals). Re-emits when workouts change.
     * Today comes from the clock at that moment, not continuously: collect only while the
     * screen is visible and re-collect on resume so a new week shows up.
     */
    fun weeklyTotals(weeks: Int = 12): Flow<List<WeekTotal>> = changes()
        .map {
            val times = dao.finishedTimes()
            val z = zone()
            val today = Instant.ofEpochMilli(clock.nowMillis()).atZone(z).toLocalDate()
            weeklyTotals(times.map { it.startedAt to it.finishedAt }, today, z, weeks)
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    /** Every exercise with at least one completed set in a finished workout, most recently logged first. */
    val loggedExercises: Flow<List<LoggedExercise>> = changes()
        .map {
            val (rows, names) = db.withTransaction { dao.allCompletedSets() to dao.exerciseNames() }
            buildLogged(rows, names.associate { it.id to it.name })
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    /** Null when the exercise does not exist. An exercise with no finished workouts has no points. */
    fun exerciseHistory(exerciseId: Long): Flow<ExerciseHistory?> = changes()
        .map {
            val loaded = db.withTransaction {
                val exercise = dao.exercise(exerciseId) ?: return@withTransaction null
                Triple(exercise, dao.columnsOf(exerciseId), dao.completedSetsOf(exerciseId))
            }
            loaded?.let { (exercise, columns, rows) ->
                ExerciseHistory(
                    exerciseId = exerciseId,
                    name = exercise.name,
                    columns = columns.sortedBy { it.position }.map { it.field },
                    points = toPoints(rows),
                )
            }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    private fun ProgressSetRow.values() = SetValues(
        weightKg = weightKg,
        reps = reps,
        distanceM = distanceM,
        durationS = durationS,
        speedMps = speedMps,
        inclinePct = inclinePct,
        rpe = rpe,
    )

    /** [rows] hold one exercise, ordered by workout then card then set. */
    private fun toPoints(rows: List<ProgressSetRow>): List<ExercisePoint> {
        val byWorkout = LinkedHashMap<Long, MutableList<ProgressSetRow>>()
        for (r in rows) byWorkout.getOrPut(r.workoutId) { ArrayList() }.add(r)
        return byWorkout.values.map { list ->
            ExercisePoint(list[0].workoutId, list[0].startedAt, list.map { it.values() })
        }
    }

    private fun buildLogged(rows: List<ProgressSetRow>, names: Map<Long, String>): List<LoggedExercise> {
        val byExercise = HashMap<Long, MutableList<ProgressSetRow>>()
        for (r in rows) byExercise.getOrPut(r.exerciseId) { ArrayList() }.add(r)
        return byExercise.map { (exerciseId, exRows) ->
            val points = toPoints(exRows)
            val metric = Metrics.available(exRows.map { it.values() }).firstOrNull()
            val trend = if (metric == null) {
                emptyList()
            } else {
                points.mapNotNull { Metrics.value(metric, it.sets) }.takeLast(TREND_POINTS)
            }
            LoggedExercise(
                exerciseId = exerciseId,
                name = names[exerciseId].orEmpty(),
                lastLoggedAt = points.last().startedAt,
                defaultMetric = metric,
                trend = trend,
            )
        }.sortedWith(compareByDescending<LoggedExercise> { it.lastLoggedAt }.thenBy { it.name.lowercase() })
    }

    private companion object {
        const val TREND_POINTS = 20
    }
}
