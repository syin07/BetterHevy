package app.setlist.data

import androidx.room.withTransaction
import app.setlist.core.AutoCalc
import app.setlist.core.BuiltInExercises
import app.setlist.core.Category
import app.setlist.core.Clock
import app.setlist.core.FieldType
import app.setlist.data.db.ExerciseColumnEntity
import app.setlist.data.db.ExerciseEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.db.SettingEntity
import app.setlist.data.model.Exercise
import app.setlist.data.model.ExerciseListItem
import app.setlist.data.model.NameResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class ExerciseRepository(
    private val db: SetlistDatabase,
    private val clock: Clock,
) {
    private val dao = db.exerciseDao()

    /** Every exercise, archived ones included, ordered by name. */
    val exercises: Flow<List<Exercise>> =
        dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun get(id: Long): Exercise? = dao.getWithColumns(id)?.toModel()

    /** Finds an exercise by name, ignoring case. */
    suspend fun findByName(name: String): Exercise? =
        dao.findByName(name.trim())?.let { dao.getWithColumns(it.id)?.toModel() }

    /**
     * Creates an exercise. [columns] must hold 1 to 5 distinct fields.
     * Returns null if the name is blank or already taken (ignoring case).
     */
    suspend fun create(name: String, category: Category, columns: List<FieldType>): Long? {
        val trimmed = name.trim()
        require(columns.size in FieldType.MIN_COLUMNS..FieldType.MAX_COLUMNS) { "1 to 5 columns" }
        require(columns.toSet().size == columns.size) { "columns must be distinct" }
        if (trimmed.isEmpty()) return null
        return db.withTransaction {
            if (nameTaken(trimmed, exceptId = null)) return@withTransaction null
            insert(trimmed, category, columns)
        }
    }

    /** Used exercises first (latest lastUsedAt first), then never-used ones by name, ignoring case. */
    fun observeLibrary(includeArchived: Boolean = false): Flow<List<ExerciseListItem>> =
        combine(dao.observeAll(), dao.observeUsage()) { all, usage ->
            val lastUsed = usage.associate { it.exerciseId to it.lastUsedAt }
            all.asSequence()
                .map { it.toModel() }
                .filter { includeArchived || !it.archived }
                .map { ExerciseListItem(it, lastUsed[it.id], hasHistory = it.id in lastUsed) }
                .sortedWith(
                    compareBy<ExerciseListItem> { it.lastUsedAt == null }
                        .thenByDescending { it.lastUsedAt ?: 0L }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.exercise.name },
                )
                .toList()
        }

    /**
     * Uniqueness ignoring case for every letter, not just ASCII (the NOCASE index only
     * folds ASCII), so the names are compared here as well.
     */
    private suspend fun nameTaken(name: String, exceptId: Long?): Boolean =
        dao.allNames().any { it.id != exceptId && it.name.equals(name, ignoreCase = true) }

    /**
     * Renames; trims. Renaming to the same name in a different case is Ok. Does nothing
     * (and returns Ok) if the exercise does not exist.
     */
    suspend fun rename(id: Long, newName: String): NameResult {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return NameResult.Blank
        return db.withTransaction {
            if (nameTaken(trimmed, exceptId = id)) return@withTransaction NameResult.Taken
            dao.setName(id, trimmed)
            NameResult.Ok
        }
    }

    /** Does nothing if the exercise does not exist. */
    suspend fun setCategory(id: Long, category: Category) = dao.setCategory(id, category)

    /** Does nothing if the exercise does not exist. */
    suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived)

    /** False, and nothing changes, if the exercise has history or does not exist. */
    suspend fun delete(id: Long): Boolean = db.withTransaction {
        if (dao.countExercises(id) == 0 || dao.countWorkoutUses(id) > 0) return@withTransaction false
        dao.deleteById(id)
        true
    }

    /** null = follow the default, 0 = Off, otherwise seconds. Does nothing if the exercise does not exist. */
    suspend fun setRestSeconds(id: Long, seconds: Int?) {
        require(seconds == null || seconds >= 0) { "rest seconds must not be negative" }
        dao.setRestSeconds(id, seconds)
    }

    /**
     * Replaces the columns in one transaction. Calculated values (distance, duration,
     * speed) of this exercise's sets in the workout in progress are re-derived for the new
     * columns; typed values and finished workouts are never changed. Does nothing if the
     * exercise does not exist.
     */
    suspend fun setColumns(id: Long, columns: List<FieldType>) {
        require(columns.size in FieldType.MIN_COLUMNS..FieldType.MAX_COLUMNS) { "1 to 5 columns" }
        require(columns.toSet().size == columns.size) { "columns must be distinct" }
        db.withTransaction {
            if (dao.countExercises(id) == 0) return@withTransaction
            dao.deleteColumns(id)
            dao.insertColumns(
                columns.mapIndexed { index, field -> ExerciseColumnEntity(id, field, index) },
            )
            // Calculated values follow the new columns, in the workout in progress only.
            val workoutDao = db.workoutDao()
            for (set in workoutDao.getSetsOfExerciseInActiveWorkout(id)) {
                val r = AutoCalc.recalculate(set.values(), set.autoMask, columns)
                workoutDao.updateSet(
                    set.copy(
                        distanceM = r.values.distanceM,
                        durationS = r.values.durationS,
                        speedMps = r.values.speedMps,
                        autoMask = r.autoMask,
                    ),
                )
            }
            RecordsUpdater(db).recompute(id)
        }
    }

    /**
     * Inserts the built-in library once (PRD 4.4). Safe to call on every start: it
     * does nothing after the first successful run, so exercises the user renamed,
     * archived or deleted are never brought back.
     */
    suspend fun seedBuiltInsIfNeeded() {
        val settings = db.settingsDao()
        if (settings.get(SettingsKeys.LIBRARY_SEEDED) != null) return
        db.withTransaction {
            if (settings.get(SettingsKeys.LIBRARY_SEEDED) != null) return@withTransaction
            for (builtIn in BuiltInExercises.ALL) {
                if (dao.findByName(builtIn.name) == null) {
                    insert(builtIn.name, builtIn.category, builtIn.columns)
                }
            }
            settings.put(SettingEntity(SettingsKeys.LIBRARY_SEEDED, "1"))
        }
    }

    private suspend fun insert(name: String, category: Category, columns: List<FieldType>): Long {
        val id = dao.insert(
            ExerciseEntity(name = name, category = category, createdAt = clock.nowMillis()),
        )
        dao.insertColumns(
            columns.mapIndexed { index, field -> ExerciseColumnEntity(id, field, index) },
        )
        return id
    }
}
