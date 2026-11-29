package app.setlist.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class RoutineDao {
    @Insert
    abstract suspend fun insertRoutine(routine: RoutineEntity): Long

    @Insert
    abstract suspend fun insertEntry(entry: RoutineExerciseEntity): Long

    @Insert
    abstract suspend fun insertSets(sets: List<RoutineSetEntity>)

    /** Every stored set of the routine, with the exercise it belongs to. */
    @Query(
        """
        SELECT s.*, re.exerciseId AS exerciseId FROM routine_sets s
        JOIN routine_exercises re ON re.id = s.routineExerciseId
        WHERE re.routineId = :routineId
        """,
    )
    abstract suspend fun getSetsOfRoutine(routineId: Long): List<RoutineSetOfExercise>

    @Query("SELECT * FROM exercise_columns WHERE exerciseId = :exerciseId ORDER BY position")
    abstract suspend fun getColumns(exerciseId: Long): List<ExerciseColumnEntity>

    @Query("SELECT * FROM routines WHERE id = :id")
    abstract suspend fun getRoutine(id: Long): RoutineEntity?

    @Transaction
    @Query("SELECT * FROM routines WHERE id = :id")
    abstract suspend fun getWithExercises(id: Long): RoutineWithExercises?

    @Transaction
    @Query("SELECT * FROM routines ORDER BY position, id")
    abstract fun observeAll(): Flow<List<RoutineWithExercises>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM routines")
    abstract suspend fun nextPosition(): Int

    @Query("UPDATE routines SET name = :name WHERE id = :id")
    abstract suspend fun setName(id: Long, name: String)

    /** Removes the routine's exercises; their sets go with them (CASCADE). */
    @Query("DELETE FROM routine_exercises WHERE routineId = :id")
    abstract suspend fun deleteEntries(id: Long)

    @Query("DELETE FROM routines WHERE id = :id")
    abstract suspend fun deleteRoutine(id: Long)
}
