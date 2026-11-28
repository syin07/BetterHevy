package app.setlist.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import app.setlist.core.Category
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseDao {
    @Insert
    suspend fun insert(exercise: ExerciseEntity): Long

    @Insert
    suspend fun insertColumns(columns: List<ExerciseColumnEntity>)

    /** Matches ignoring case, because the name column is NOCASE. */
    @Query("SELECT * FROM exercises WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): ExerciseEntity?

    @Transaction
    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun getWithColumns(id: Long): ExerciseWithColumns?

    @Transaction
    @Query("SELECT * FROM exercises ORDER BY name")
    fun observeAll(): Flow<List<ExerciseWithColumns>>

    /** One row per exercise that appears in any workout, finished or active. */
    @Query(
        "SELECT we.exerciseId AS exerciseId, MAX(w.startedAt) AS lastUsedAt " +
            "FROM workout_exercises we JOIN workouts w ON w.id = we.workoutId " +
            "GROUP BY we.exerciseId",
    )
    fun observeUsage(): Flow<List<ExerciseUsageRow>>

    @Query("SELECT COUNT(*) FROM workout_exercises WHERE exerciseId = :id")
    suspend fun countWorkoutUses(id: Long): Int

    @Query("SELECT COUNT(*) FROM exercises WHERE id = :id")
    suspend fun countExercises(id: Long): Int

    @Query("SELECT id, name FROM exercises")
    suspend fun allNames(): List<ExerciseNameRow>

    @Query("UPDATE exercises SET name = :name WHERE id = :id")
    suspend fun setName(id: Long, name: String)

    @Query("UPDATE exercises SET category = :category WHERE id = :id")
    suspend fun setCategory(id: Long, category: Category)

    @Query("UPDATE exercises SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE exercises SET restSeconds = :seconds WHERE id = :id")
    suspend fun setRestSeconds(id: Long, seconds: Int?)

    /** Cascades to the exercise's columns and its routine entries. */
    @Query("DELETE FROM exercises WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM exercise_columns WHERE exerciseId = :id")
    suspend fun deleteColumns(id: Long)
}
