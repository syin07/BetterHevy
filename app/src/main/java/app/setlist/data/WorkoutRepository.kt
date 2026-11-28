package app.setlist.data

import androidx.room.withTransaction
import app.setlist.core.Clock
import app.setlist.core.FieldType
import app.setlist.core.defaultWorkoutName
import app.setlist.data.db.SetEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.db.WorkoutEntity
import app.setlist.data.db.WorkoutExerciseEntity
import app.setlist.data.model.FinishResult
import app.setlist.data.model.Workout
import app.setlist.data.model.WorkoutDetail
import app.setlist.data.model.WorkoutSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId

/**
 * Workouts, their exercises and their sets. Every write goes straight to the
 * database (PRD 2.3): nothing is held in memory until "finish".
 */
class WorkoutRepository(
    private val db: SetlistDatabase,
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val dao = db.workoutDao()

    /** The workout in progress, or null. At most one exists. */
    val activeWorkout: Flow<Workout?> =
        dao.observeActive().map { it?.toModel() }.distinctUntilChanged()

    /** Finished workouts, newest first. */
    val finishedWorkouts: Flow<List<WorkoutSummary>> =
        dao.observeFinished().map { rows -> rows.map { it.toModel() } }

    /** A workout with its exercises and sets; emits null once it is deleted. */
    fun observeWorkout(workoutId: Long): Flow<WorkoutDetail?> =
        dao.observeWorkout(workoutId).map { it?.toModel() }.distinctUntilChanged()

    /** The same content as [observeWorkout], read once. */
    suspend fun getWorkout(workoutId: Long): WorkoutDetail? =
        dao.getWorkoutWithExercises(workoutId)?.toModel()

    /**
     * Emits once at start and again whenever any table a workout's detail is built
     * from changes. Pair it with [getWorkout] through `WriteQueue.versioned` when a
     * screen needs to know which of its own writes a snapshot already includes.
     */
    val workoutTablesChanged: Flow<Unit> = db.invalidationTracker
        .createFlow("workouts", "workout_exercises", "sets", "exercises", "exercise_columns")
        .map { }

    suspend fun getActiveWorkout(): Workout? = dao.getActive()?.toModel()

    /**
     * Starts a workout and returns its id. If one is already active, returns that
     * one instead: only one workout can be active at a time (PRD 4.2).
     *
     * [name] defaults to Morning, Afternoon or Evening workout by start time.
     */
    suspend fun startWorkout(name: String? = null, routineId: Long? = null): Long =
        db.withTransaction {
            dao.getActive()?.let { return@withTransaction it.id }
            val now = clock.nowMillis()
            val hour = Instant.ofEpochMilli(now).atZone(zone()).hour
            dao.insertWorkout(
                WorkoutEntity(
                    name = name?.trim()?.takeIf { it.isNotEmpty() } ?: defaultWorkoutName(hour),
                    startedAt = now,
                    routineId = routineId,
                ),
            )
        }

    suspend fun renameWorkout(workoutId: Long, name: String) = dao.setWorkoutName(workoutId, name)

    /** Appends an exercise card with one empty set row. Returns the card's id. */
    suspend fun addExercise(workoutId: Long, exerciseId: Long, emptySets: Int = 1): Long =
        db.withTransaction {
            val workoutExerciseId = dao.insertWorkoutExercise(
                WorkoutExerciseEntity(
                    workoutId = workoutId,
                    exerciseId = exerciseId,
                    position = dao.nextExercisePosition(workoutId),
                ),
            )
            repeat(emptySets) { index ->
                dao.insertSet(SetEntity(workoutExerciseId = workoutExerciseId, position = index))
            }
            workoutExerciseId
        }

    /** Appends an empty set row. Returns its id. */
    suspend fun addSet(workoutExerciseId: Long): Long = db.withTransaction {
        dao.insertSet(
            SetEntity(
                workoutExerciseId = workoutExerciseId,
                position = dao.nextSetPosition(workoutExerciseId),
            ),
        )
    }

    /**
     * Writes one field of one set, in SI units, or clears it with null. One column is
     * updated, so quick edits to different fields of a row cannot overwrite each other.
     */
    suspend fun setField(setId: Long, field: FieldType, value: Double?) {
        when (field) {
            FieldType.WEIGHT -> dao.setWeightKg(setId, value)
            FieldType.REPS -> dao.setReps(setId, value?.toInt())
            FieldType.DISTANCE -> dao.setDistanceM(setId, value)
            FieldType.DURATION -> dao.setDurationS(setId, value)
            FieldType.SPEED, FieldType.PACE -> dao.setSpeedMps(setId, value)
            FieldType.INCLINE -> dao.setInclinePct(setId, value)
            FieldType.RPE -> dao.setRpe(setId, value)
        }
    }

    /** Ticks or unticks a set. */
    suspend fun setDone(setId: Long, done: Boolean) =
        dao.setDone(setId, done, if (done) clock.nowMillis() else null)

    /** How many unticked rows finishing would discard. */
    suspend fun countOpenSets(workoutId: Long): Int = dao.countOpenSets(workoutId)

    suspend fun countDoneSets(workoutId: Long): Int = dao.countDoneSets(workoutId)

    /**
     * Finishes a workout (PRD 4.3): unticked rows are discarded, exercise cards left
     * without any set are removed, and the end time is stamped. A workout with no
     * ticked set is not finished.
     */
    suspend fun finishWorkout(workoutId: Long): FinishResult = db.withTransaction {
        if (dao.countDoneSets(workoutId) == 0) return@withTransaction FinishResult.NoCompletedSets
        val discarded = dao.countOpenSets(workoutId)
        dao.deleteOpenSets(workoutId)
        dao.deleteExercisesWithoutSets(workoutId)
        dao.setFinishedAt(workoutId, clock.nowMillis())
        FinishResult.Finished(workoutId, discarded)
    }

    /** Deletes a workout entirely, with its exercises and sets. */
    suspend fun deleteWorkout(workoutId: Long) = dao.deleteWorkout(workoutId)
}
