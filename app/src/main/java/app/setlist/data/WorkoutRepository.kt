package app.setlist.data

import androidx.room.withTransaction
import app.setlist.core.AutoCalc
import app.setlist.core.Clock
import app.setlist.core.FieldType
import app.setlist.core.Records
import app.setlist.core.SetValues
import app.setlist.core.defaultWorkoutName
import app.setlist.data.db.RecordSetRow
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
        workoutTablesChanged.map { loadWorkout(workoutId) }.distinctUntilChanged()

    /** The same content as [observeWorkout], read once. */
    suspend fun getWorkout(workoutId: Long): WorkoutDetail? =
        loadWorkout(workoutId)

    /** The one loader behind [observeWorkout] and [getWorkout]; one consistent snapshot. */
    private suspend fun loadWorkout(workoutId: Long): WorkoutDetail? {
        val snap = dao.loadWorkoutSnapshot(workoutId) ?: return null
        if (snap.workout.workout.finishedAt != null) return snap.workout.toModel()
        return snap.workout.toModel(snap.previousSets.mapValues { (_, sets) -> sets.map { it.values() } })
    }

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
     * Writes one field of one set, in SI units, or clears it with null. Editing distance,
     * duration or speed also re-derives the calculated third value (PRD 4.5), in the same
     * transaction. Editing any other field changes only that field. Does nothing if the
     * set no longer exists.
     */
    suspend fun setField(setId: Long, field: FieldType, value: Double?) = db.withTransaction {
        if (field !in AUTO_FIELDS) {
            val set = dao.getSet(setId) ?: return@withTransaction
            when (field) {
                FieldType.WEIGHT -> dao.setWeightKg(setId, value)
                FieldType.REPS -> dao.setReps(setId, value?.toInt())
                FieldType.INCLINE -> dao.setInclinePct(setId, value)
                FieldType.RPE -> dao.setRpe(setId, value)
                else -> Unit
            }
            if (set.done) recomputeRecordsOfCard(set.workoutExerciseId)
            return@withTransaction
        }
        val set = dao.getSet(setId) ?: return@withTransaction
        val card = dao.getWorkoutExercise(set.workoutExerciseId) ?: return@withTransaction
        val columns = dao.getColumns(card.exerciseId).map { it.field }
        val result = AutoCalc.applyEdit(set.values(), set.autoMask, columns, field, value)
        dao.updateSet(set.withResult(result))
        if (set.done) recomputeRecords(card.exerciseId)
    }

    private fun SetEntity.withResult(r: AutoCalc.Result): SetEntity = copy(
        weightKg = r.values.weightKg,
        reps = r.values.reps,
        distanceM = r.values.distanceM,
        durationS = r.values.durationS,
        speedMps = r.values.speedMps,
        inclinePct = r.values.inclinePct,
        rpe = r.values.rpe,
        autoMask = r.autoMask,
    )

    /**
     * Ticks or unticks a set. Ticking fills every empty field among the exercise's
     * current columns from the placeholder, then marks the row done. If every column
     * field is still empty afterwards, nothing changes and false is returned.
     * Unticking keeps the values.
     */
    suspend fun setDone(setId: Long, done: Boolean): Boolean = db.withTransaction {
        val set = dao.getSet(setId) ?: return@withTransaction false
        if (!done) {
            dao.setDone(setId, false, null)
            dao.setPrType(setId, null)
            recomputeRecordsOfCard(set.workoutExerciseId)
            return@withTransaction true
        }
        if (set.done) return@withTransaction true
        val card = dao.getWorkoutExercise(set.workoutExerciseId) ?: return@withTransaction false
        val active = dao.getWorkout(card.workoutId)?.finishedAt == null
        val columns = dao.getColumns(card.exerciseId).map { it.field }
        val ordinal = dao.getSetsOfCard(card.id).indexOfFirst { it.id == setId }
        val placeholder = if (active) {
            dao.getPreviousSets(card.exerciseId, card.workoutId).getOrNull(ordinal)
        } else {
            null
        }
        var filled = set
        var mask = set.autoMask
        // Fields the previous row had calculated: derived below rather than copied.
        val derivedThere = mutableListOf<FieldType>()
        for (field in columns) {
            if (filled.values()[field] == null) {
                val calculatedThere = placeholder != null && AutoCalc.isAuto(placeholder.autoMask, field)
                if (calculatedThere) derivedThere += field
                val fill = if (calculatedThere) null else placeholder?.values()?.get(field)
                filled = filled.withField(field, fill)
                // A value filled from the placeholder counts as typed.
                if (fill != null && field in AUTO_FIELDS) mask = mask and autoBit(field).inv()
            }
        }
        val calc = AutoCalc.recalculate(filled.values(), mask, columns)
        var result = filled.withResult(calc)
        // If today's row cannot derive such a value (for example the columns changed
        // since), the greyed value he saw is still what a tick fills in (PRD 4.3).
        for (field in derivedThere) {
            if (result.values()[field] == null) {
                result = result.withField(field, placeholder?.values()?.get(field))
            }
        }
        if (columns.all { result.values()[it] == null }) return@withTransaction false
        dao.updateSet(result.copy(done = true, completedAt = clock.nowMillis()))
        recomputeRecords(card.exerciseId)
        true
    }

    private fun autoBit(field: FieldType): Int =
        1 shl (if (field == FieldType.PACE) FieldType.SPEED else field).ordinal

    private fun SetEntity.withField(field: FieldType, value: Double?): SetEntity = when (field) {
        FieldType.WEIGHT -> copy(weightKg = value)
        FieldType.REPS -> copy(reps = value?.toInt())
        FieldType.DISTANCE -> copy(distanceM = value)
        FieldType.DURATION -> copy(durationS = value)
        FieldType.SPEED, FieldType.PACE -> copy(speedMps = value)
        FieldType.INCLINE -> copy(inclinePct = value)
        FieldType.RPE -> copy(rpe = value)
    }

    suspend fun setWorkoutNote(workoutId: Long, note: String) = dao.setWorkoutNote(workoutId, note)

    suspend fun setExerciseNote(workoutExerciseId: Long, note: String) =
        dao.setExerciseNote(workoutExerciseId, note)

    /** Deletes the card and its sets; remaining cards get positions 0..n-1. */
    suspend fun removeExercise(workoutExerciseId: Long) = db.withTransaction {
        val card = dao.getWorkoutExercise(workoutExerciseId) ?: return@withTransaction
        dao.deleteWorkoutExercise(workoutExerciseId)
        renumberCards(card.workoutId)
        recomputeRecords(card.exerciseId)
    }

    /**
     * Moves the card at fromIndex to toIndex (indices into the position-ordered list);
     * positions become 0..n-1. Out-of-range indices do nothing.
     */
    suspend fun moveExercise(workoutId: Long, fromIndex: Int, toIndex: Int) = db.withTransaction {
        val cards = dao.getWorkoutExercises(workoutId).toMutableList()
        if (fromIndex !in cards.indices || toIndex !in cards.indices) return@withTransaction
        cards.add(toIndex, cards.removeAt(fromIndex))
        cards.forEachIndexed { i, c -> if (c.position != i) dao.setExercisePosition(c.id, i) }
    }

    /** Deletes the row; remaining rows of that card get positions 0..n-1. */
    suspend fun deleteSet(setId: Long) = db.withTransaction {
        val set = dao.getSet(setId) ?: return@withTransaction
        dao.deleteSet(setId)
        dao.getSetsOfCard(set.workoutExerciseId).forEachIndexed { i, s ->
            if (s.position != i) dao.setSetPosition(s.id, i)
        }
        if (set.done) recomputeRecordsOfCard(set.workoutExerciseId)
    }

    private suspend fun renumberCards(workoutId: Long) {
        dao.getWorkoutExercises(workoutId).forEachIndexed { i, c ->
            if (c.position != i) dao.setExercisePosition(c.id, i)
        }
    }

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
        val exerciseIds = dao.getWorkoutExercises(workoutId).map { it.exerciseId }.distinct()
        val discarded = dao.countOpenSets(workoutId)
        dao.deleteOpenSets(workoutId)
        dao.deleteExercisesWithoutSets(workoutId)
        dao.setFinishedAt(workoutId, clock.nowMillis())
        exerciseIds.forEach { recomputeRecords(it) }
        FinishResult.Finished(workoutId, discarded)
    }

    /** Deletes a workout entirely, with its exercises and sets. */
    suspend fun deleteWorkout(workoutId: Long) = db.withTransaction {
        val exerciseIds = dao.getWorkoutExercises(workoutId).map { it.exerciseId }.distinct()
        dao.deleteWorkout(workoutId)
        exerciseIds.forEach { recomputeRecords(it) }
    }

    /**
     * Starts a workout from a routine: named after it, routineId set, one card per
     * routine exercise in order with setCount empty rows. If a workout is already
     * active, returns its id and changes nothing. Null if the routine does not exist.
     */
    suspend fun startFromRoutine(routineId: Long): Long? = db.withTransaction {
        dao.getActive()?.let { return@withTransaction it.id }
        val routine = db.routineDao().getWithExercises(routineId)?.toModel()
            ?: return@withTransaction null
        val id = startWorkout(routine.name, routineId)
        routine.exercises.forEach { addExercise(id, it.exerciseId, it.setCount) }
        id
    }

    /**
     * Starts a new workout with the same name, exercises (in order) and set counts as
     * [workoutId]. If a workout is already active, returns its id and changes nothing.
     * Null if the source does not exist.
     */
    suspend fun repeatWorkout(workoutId: Long): Long? = db.withTransaction {
        dao.getActive()?.let { return@withTransaction it.id }
        val source = dao.getWorkout(workoutId) ?: return@withTransaction null
        val cards = dao.getCardSetCounts(workoutId)
        val id = startWorkout(source.name)
        cards.forEach { addExercise(id, it.exerciseId, it.setCount.coerceIn(1, 20)) }
        id
    }

    /**
     * Changes a finished workout's start and end time. False, and nothing changes, when
     * end is before start, when the workout does not exist, or when it is still active.
     */
    suspend fun setWorkoutTimes(workoutId: Long, startedAt: Long, finishedAt: Long): Boolean =
        db.withTransaction {
            if (finishedAt < startedAt || finishedAt > clock.nowMillis()) return@withTransaction false
            val workout = dao.getWorkout(workoutId) ?: return@withTransaction false
            if (workout.finishedAt == null) return@withTransaction false
            dao.setTimes(workoutId, startedAt, finishedAt)
            dao.getWorkoutExercises(workoutId).map { it.exerciseId }.distinct()
                .forEach { recomputeRecords(it) }
            true
        }

    /** The most recently started finished workout, or null. */
    val lastFinishedWorkout: Flow<WorkoutSummary?> =
        dao.observeLastFinished().map { it?.toModel() }.distinctUntilChanged()

    private suspend fun recomputeRecordsOfCard(workoutExerciseId: Long) {
        val card = dao.getWorkoutExercise(workoutExerciseId) ?: return
        recomputeRecords(card.exerciseId)
    }

    /**
     * Rebuilds which completed set of [exerciseId] holds which personal record (PRD 4.8)
     * from the whole history, and writes only the rows whose stored value changed.
     * Must be called inside the caller's transaction.
     */
    private suspend fun recomputeRecords(exerciseId: Long) {
        val rows = dao.getCompletedSetsOfExercise(exerciseId)
        if (rows.isEmpty()) return
        val byWorkout = rows.groupBy { it.workoutId }.values.sortedWith(
            compareBy<List<RecordSetRow>> { it[0].finishedAt == null }
                .thenBy { it[0].startedAt }
                .thenBy { it[0].workoutId },
        ).map { list ->
            list.sortedWith(
                compareBy<RecordSetRow> { it.completedAt == null }
                    .thenBy { it.completedAt ?: 0L }
                    .thenBy { it.cardPosition }
                    .thenBy { it.setPosition }
                    .thenBy { it.id },
            )
        }
        val assigned = Records.assign(
            byWorkout.map { list ->
                list.map { SetValues(it.weightKg, it.reps, it.distanceM, it.durationS, it.speedMps) }
            },
        )
        byWorkout.forEachIndexed { i, list ->
            list.forEachIndexed { j, row ->
                val want = assigned[i][j]?.name
                if (row.prType != want) dao.setPrType(row.id, want)
            }
        }
    }

    private companion object {
        /** Fields that take part in auto-calculation (PACE is a view of SPEED). */
        val AUTO_FIELDS = setOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED, FieldType.PACE)
    }
}
