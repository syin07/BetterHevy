package app.setlist.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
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

@Dao
interface WorkoutDao {
    // Workouts

    @Insert
    suspend fun insertWorkout(workout: WorkoutEntity): Long

    @Query("SELECT * FROM workouts WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun observeActive(): Flow<WorkoutEntity?>

    @Query("SELECT * FROM workouts WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun getActive(): WorkoutEntity?

    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun getWorkout(id: Long): WorkoutEntity?

    @Transaction
    @Query("SELECT * FROM workouts WHERE id = :id")
    fun observeWorkout(id: Long): Flow<WorkoutWithExercises?>

    @Query(
        """
        SELECT w.id, w.name, w.startedAt, w.finishedAt,
          (SELECT COUNT(*) FROM workout_exercises we WHERE we.workoutId = w.id) AS exerciseCount,
          (SELECT COUNT(*) FROM sets s
             JOIN workout_exercises we ON we.id = s.workoutExerciseId
            WHERE we.workoutId = w.id AND s.prType IS NOT NULL) AS prCount
        FROM workouts w
        WHERE w.finishedAt IS NOT NULL
        ORDER BY w.startedAt DESC
        """,
    )
    fun observeFinished(): Flow<List<WorkoutSummaryRow>>

    @Query("UPDATE workouts SET finishedAt = :finishedAt WHERE id = :id")
    suspend fun setFinishedAt(id: Long, finishedAt: Long?)

    @Query("UPDATE workouts SET name = :name WHERE id = :id")
    suspend fun setWorkoutName(id: Long, name: String)

    @Query("DELETE FROM workouts WHERE id = :id")
    suspend fun deleteWorkout(id: Long)

    // Exercises in a workout

    @Insert
    suspend fun insertWorkoutExercise(workoutExercise: WorkoutExerciseEntity): Long

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM workout_exercises WHERE workoutId = :workoutId")
    suspend fun nextExercisePosition(workoutId: Long): Int

    @Query(
        """
        DELETE FROM workout_exercises
        WHERE workoutId = :workoutId
          AND id NOT IN (SELECT workoutExerciseId FROM sets)
        """,
    )
    suspend fun deleteExercisesWithoutSets(workoutId: Long)

    // Sets

    @Insert
    suspend fun insertSet(set: SetEntity): Long

    @Query("SELECT * FROM sets WHERE id = :id")
    suspend fun getSet(id: Long): SetEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM sets WHERE workoutExerciseId = :workoutExerciseId")
    suspend fun nextSetPosition(workoutExerciseId: Long): Int

    @Query("UPDATE sets SET weightKg = :value WHERE id = :setId")
    suspend fun setWeightKg(setId: Long, value: Double?)

    @Query("UPDATE sets SET reps = :value WHERE id = :setId")
    suspend fun setReps(setId: Long, value: Int?)

    @Query("UPDATE sets SET distanceM = :value WHERE id = :setId")
    suspend fun setDistanceM(setId: Long, value: Double?)

    @Query("UPDATE sets SET durationS = :value WHERE id = :setId")
    suspend fun setDurationS(setId: Long, value: Double?)

    @Query("UPDATE sets SET speedMps = :value WHERE id = :setId")
    suspend fun setSpeedMps(setId: Long, value: Double?)

    @Query("UPDATE sets SET inclinePct = :value WHERE id = :setId")
    suspend fun setInclinePct(setId: Long, value: Double?)

    @Query("UPDATE sets SET rpe = :value WHERE id = :setId")
    suspend fun setRpe(setId: Long, value: Double?)

    @Query("UPDATE sets SET done = :done, completedAt = :completedAt WHERE id = :setId")
    suspend fun setDone(setId: Long, done: Boolean, completedAt: Long?)

    @Query(
        """
        SELECT COUNT(*) FROM sets
        WHERE done = 1 AND workoutExerciseId IN
          (SELECT id FROM workout_exercises WHERE workoutId = :workoutId)
        """,
    )
    suspend fun countDoneSets(workoutId: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM sets
        WHERE done = 0 AND workoutExerciseId IN
          (SELECT id FROM workout_exercises WHERE workoutId = :workoutId)
        """,
    )
    suspend fun countOpenSets(workoutId: Long): Int

    @Query(
        """
        DELETE FROM sets
        WHERE done = 0 AND workoutExerciseId IN
          (SELECT id FROM workout_exercises WHERE workoutId = :workoutId)
        """,
    )
    suspend fun deleteOpenSets(workoutId: Long)
}

@Dao
interface SettingsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: SettingEntity)

    @Query("SELECT value FROM settings WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM settings WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Query("DELETE FROM settings WHERE `key` = :key")
    suspend fun remove(key: String)
}
