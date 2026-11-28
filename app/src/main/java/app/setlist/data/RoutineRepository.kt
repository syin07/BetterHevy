package app.setlist.data

import androidx.room.withTransaction
import app.setlist.core.Clock
import app.setlist.data.db.RoutineEntity
import app.setlist.data.db.RoutineExerciseEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Routines: named, ordered lists of exercises with a set count each (PRD 4.2). */
class RoutineRepository(
    private val db: SetlistDatabase,
    private val clock: Clock,
) {
    private val dao = db.routineDao()

    /** Every routine with its exercises in order, in the order they were created (position). */
    val routines: Flow<List<Routine>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }

    suspend fun get(id: Long): Routine? = dao.getWithExercises(id)?.toModel()

    /**
     * Returns the new id, or null when the name is blank. Entries with a setCount below 1
     * are stored as 1; above 20 as 20. An empty list is allowed.
     */
    suspend fun create(name: String, entries: List<RoutineEntry>): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return db.withTransaction {
            if (!allExist(entries)) return@withTransaction null
            insert(trimmed, entries)
        }
    }

    /** Replaces name and entries in one transaction. False when the name is blank or the routine does not exist. */
    suspend fun update(id: Long, name: String, entries: List<RoutineEntry>): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        return db.withTransaction {
            if (dao.getRoutine(id) == null || !allExist(entries)) return@withTransaction false
            dao.setName(id, trimmed)
            dao.deleteEntries(id)
            dao.insertEntries(entries.toEntities(id))
            true
        }
    }

    /** Copies a routine as "<name> copy" placed last. Returns the new id, or null if the routine does not exist. */
    suspend fun duplicate(id: Long): Long? = db.withTransaction {
        val source = dao.getWithExercises(id)?.toModel() ?: return@withTransaction null
        insert(
            "${source.name} copy",
            source.exercises.map { RoutineEntry(it.exerciseId, it.setCount) },
        )
    }

    suspend fun delete(id: Long) = dao.deleteRoutine(id)

    /**
     * Saves a workout's exercises (in order) and their set counts as a new routine named
     * [name] (default: the workout's name). Null if the workout does not exist or has no exercises.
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

    private suspend fun insert(name: String, entries: List<RoutineEntry>): Long {
        val id = dao.insertRoutine(
            RoutineEntity(name = name, position = dao.nextPosition(), createdAt = clock.nowMillis()),
        )
        dao.insertEntries(entries.toEntities(id))
        return id
    }

    private fun List<RoutineEntry>.toEntities(routineId: Long) = mapIndexed { index, e ->
        RoutineExerciseEntity(
            routineId = routineId,
            exerciseId = e.exerciseId,
            position = index,
            setCount = e.setCount.coerceIn(MIN_SETS, MAX_SETS),
        )
    }

    private companion object {
        const val MIN_SETS = 1
        const val MAX_SETS = 20
    }
}
