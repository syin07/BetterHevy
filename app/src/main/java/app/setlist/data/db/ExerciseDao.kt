package app.setlist.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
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
}
