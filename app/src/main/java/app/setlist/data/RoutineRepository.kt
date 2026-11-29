package app.setlist.data

import androidx.room.withTransaction
import app.setlist.core.AutoCalc
import app.setlist.core.Clock
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.data.db.RoutineEntity
import app.setlist.data.db.RoutineExerciseEntity
import app.setlist.data.db.RoutineSetEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Routines: named, ordered lists of exercises, each with 1 to 20 sets, each set with
 * optional planned values (PRD 4.2, 4.10).
 *
 * A routine is read in its exercises' current columns: a planned value for a field that
 * is no longer a column is not returned, but it stays stored and comes back when the
 * column does.
 */
class RoutineRepository(
    private val db: SetlistDatabase,
    private val clock: Clock,
) {
    private val dao = db.routineDao()

    /** Every routine with its exercises and sets in order, in the order they were created (position). */
    val routines: Flow<List<Routine>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }

    suspend fun get(id: Long): Routine? = dao.getWithExercises(id)?.toModel()

    /**
     * Returns the new id, or null when the name is blank or an exercise does not exist.
     * An entry with no sets is stored with one empty set; sets beyond the 20th are left
     * out. An empty list of entries is allowed.
     */
    suspend fun create(name: String, entries: List<RoutineEntry>): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return db.withTransaction {
            if (!allExist(entries)) return@withTransaction null
            insert(trimmed, entries)
        }
    }

    /**
     * Replaces name, exercises and sets in one transaction. False, and nothing changes,
     * when the name is blank, the routine does not exist or an exercise does not exist.
     *
     * A set whose [RoutineSet.id] is a stored set of this routine and of the same exercise
     * keeps what that row holds for fields that are not columns of the exercise now. For
     * the columns, the given values replace the stored ones.
     */
    suspend fun update(id: Long, name: String, entries: List<RoutineEntry>): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        return db.withTransaction {
            if (dao.getRoutine(id) == null || !allExist(entries)) return@withTransaction false
            val stored = dao.getSetsOfRoutine(id).associateBy { it.set.id }
            dao.setName(id, trimmed)
            dao.deleteEntries(id)
            insertEntries(id, entries) { exerciseId, set ->
                stored[set.id]?.takeIf { it.exerciseId == exerciseId }?.set
            }
            true
        }
    }

    /**
     * Copies a routine as "<name> copy" placed last, with every set and everything each
     * set holds, planned values of removed columns included. Returns the new id, or null
     * if the routine does not exist.
     */
    suspend fun duplicate(id: Long): Long? = db.withTransaction {
        val source = dao.getWithExercises(id) ?: return@withTransaction null
        val copyId = insertRoutine("${source.routine.name} copy")
        source.exercises.sortedWith(compareBy({ it.entry.position }, { it.entry.id })).forEachIndexed { index, e ->
            val entryId = dao.insertEntry(
                RoutineExerciseEntity(routineId = copyId, exerciseId = e.entry.exerciseId, position = index),
            )
            val sets = e.sets.sortedWith(compareBy({ it.position }, { it.id })).take(Routine.MAX_SETS)
                .ifEmpty { listOf(RoutineSetEntity(routineExerciseId = entryId, position = 0)) }
            dao.insertSets(sets.mapIndexed { i, s -> s.copy(id = 0, routineExerciseId = entryId, position = i) })
        }
        copyId
    }

    suspend fun delete(id: Long) = dao.deleteRoutine(id)

    /**
     * Saves a workout's exercises (in order) and their set counts as a new routine named
     * [name] (default: the workout's name), with every planned value empty (PRD 4.10).
     * Null if the workout does not exist, is not finished or has no exercises.
     */
    suspend fun createFromWorkout(workoutId: Long, name: String? = null): Long? = db.withTransaction {
        val workoutDao = db.workoutDao()
        val workout = workoutDao.getWorkout(workoutId) ?: return@withTransaction null
        if (workout.finishedAt == null) return@withTransaction null
        val cards = workoutDao.getCardSetCounts(workoutId)
        if (cards.isEmpty()) return@withTransaction null
        val routineName = (name?.trim()?.takeIf { it.isNotEmpty() } ?: workout.name.trim())
            .ifEmpty { return@withTransaction null }
        insert(routineName, cards.map { RoutineEntry(it.exerciseId, it.setCount) })
    }

    private suspend fun allExist(entries: List<RoutineEntry>): Boolean =
        entries.map { it.exerciseId }.distinct().all { db.exerciseDao().countExercises(it) > 0 }

    private suspend fun insertRoutine(name: String): Long = dao.insertRoutine(
        RoutineEntity(name = name, position = dao.nextPosition(), createdAt = clock.nowMillis()),
    )

    /** A new routine: set ids in [entries] mean nothing here, so nothing is carried over. */
    private suspend fun insert(name: String, entries: List<RoutineEntry>): Long {
        val id = insertRoutine(name)
        insertEntries(id, entries) { _, _ -> null }
        return id
    }

    /** [storedFor] gives the stored row a set was read from, if it may keep that row's hidden values. */
    private suspend fun insertEntries(
        routineId: Long,
        entries: List<RoutineEntry>,
        storedFor: (exerciseId: Long, set: RoutineSet) -> RoutineSetEntity?,
    ) {
        val columnsOf = HashMap<Long, List<FieldType>>()
        entries.forEachIndexed { index, entry ->
            val columns = columnsOf.getOrPut(entry.exerciseId) { dao.getColumns(entry.exerciseId).map { it.field } }
            val entryId = dao.insertEntry(
                RoutineExerciseEntity(routineId = routineId, exerciseId = entry.exerciseId, position = index),
            )
            val sets = entry.sets.take(Routine.MAX_SETS).ifEmpty { listOf(RoutineSet()) }
            dao.insertSets(
                sets.mapIndexed { position, set ->
                    val result = toStore(set, columns, storedFor(entry.exerciseId, set))
                    RoutineSetEntity(
                        routineExerciseId = entryId,
                        position = position,
                        weightKg = result.values.weightKg,
                        reps = result.values.reps,
                        distanceM = result.values.distanceM,
                        durationS = result.values.durationS,
                        speedMps = result.values.speedMps,
                        inclinePct = result.values.inclinePct,
                        rpe = result.values.rpe,
                        autoMask = result.autoMask,
                    )
                },
            )
        }
    }

    /**
     * What to store for [set]: its values for the exercise's [columns] (with the
     * calculated third value in step), plus whatever [stored] holds for other fields.
     */
    private fun toStore(set: RoutineSet, columns: List<FieldType>, stored: RoutineSetEntity?): AutoCalc.Result {
        val shown = AutoCalc.restrictTo(set.values.usable(), set.autoMask, columns)
        if (stored == null) return shown
        return AutoCalc.withHidden(shown, AutoCalc.Result(stored.values(), stored.autoMask), columns)
    }

    /** A planned value that is not a finite number of zero or more is not stored. */
    private fun SetValues.usable(): SetValues {
        fun ok(x: Double?) = x?.takeIf { it.isFinite() && it >= 0.0 }
        return SetValues(
            weightKg = ok(weightKg),
            reps = reps?.takeIf { it >= 0 },
            distanceM = ok(distanceM),
            durationS = ok(durationS),
            speedMps = ok(speedMps),
            inclinePct = ok(inclinePct),
            rpe = ok(rpe),
        )
    }
}
