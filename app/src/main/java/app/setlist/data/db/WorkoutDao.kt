package app.setlist.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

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

    @Transaction
    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun getWorkoutWithExercises(id: Long): WorkoutWithExercises?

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

    // Editing a workout in progress

    @Query("UPDATE workouts SET note = :note WHERE id = :id")
    suspend fun setWorkoutNote(id: Long, note: String)

    @Query("UPDATE workout_exercises SET note = :note WHERE id = :id")
    suspend fun setExerciseNote(id: Long, note: String)

    @Query("SELECT * FROM workout_exercises WHERE id = :id")
    suspend fun getWorkoutExercise(id: Long): WorkoutExerciseEntity?

    @Query("SELECT * FROM workout_exercises WHERE workoutId = :workoutId ORDER BY position, id")
    suspend fun getWorkoutExercises(workoutId: Long): List<WorkoutExerciseEntity>

    @Query("DELETE FROM workout_exercises WHERE id = :id")
    suspend fun deleteWorkoutExercise(id: Long)

    @Query("UPDATE workout_exercises SET position = :position WHERE id = :id")
    suspend fun setExercisePosition(id: Long, position: Int)

    @Query("SELECT * FROM sets WHERE workoutExerciseId = :workoutExerciseId ORDER BY position, id")
    suspend fun getSetsOfCard(workoutExerciseId: Long): List<SetEntity>

    @Query("DELETE FROM sets WHERE id = :id")
    suspend fun deleteSet(id: Long)

    @Query("UPDATE sets SET position = :position WHERE id = :id")
    suspend fun setSetPosition(id: Long, position: Int)

    @Update
    suspend fun updateSet(set: SetEntity)

    @Query("SELECT * FROM exercise_columns WHERE exerciseId = :exerciseId ORDER BY position")
    suspend fun getColumns(exerciseId: Long): List<ExerciseColumnEntity>

    /**
     * The sets, in position order, of the exercise's card in the most recent finished
     * workout other than [excludeWorkoutId] that contains it (lowest position when it
     * has several cards there). Empty when there is none.
     */
    @Query(
        """
        SELECT * FROM sets
        WHERE workoutExerciseId = (
            SELECT we.id FROM workout_exercises we
            JOIN workouts w ON w.id = we.workoutId
            WHERE we.exerciseId = :exerciseId
              AND w.finishedAt IS NOT NULL
              AND w.id != :excludeWorkoutId
            ORDER BY w.startedAt DESC, w.id DESC, we.position ASC, we.id ASC
            LIMIT 1
        )
        ORDER BY position, id
        """,
    )
    suspend fun getPreviousSets(exerciseId: Long, excludeWorkoutId: Long): List<SetEntity>
}
