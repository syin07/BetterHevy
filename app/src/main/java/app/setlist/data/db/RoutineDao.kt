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
    abstract suspend fun insertEntries(entries: List<RoutineExerciseEntity>)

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

    @Query("DELETE FROM routine_exercises WHERE routineId = :id")
    abstract suspend fun deleteEntries(id: Long)

    @Query("DELETE FROM routines WHERE id = :id")
    abstract suspend fun deleteRoutine(id: Long)
}
