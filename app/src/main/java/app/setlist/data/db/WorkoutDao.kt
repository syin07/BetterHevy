package app.setlist.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class WorkoutDao {
    // Workouts

    @Insert
    abstract suspend fun insertWorkout(workout: WorkoutEntity): Long

    @Query("SELECT * FROM workouts WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    abstract fun observeActive(): Flow<WorkoutEntity?>

    @Query("SELECT * FROM workouts WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    abstract suspend fun getActive(): WorkoutEntity?

    @Query("SELECT * FROM workouts WHERE id = :id")
    abstract suspend fun getWorkout(id: Long): WorkoutEntity?

    @Transaction
    @Query("SELECT * FROM workouts WHERE id = :id")
    abstract suspend fun getWorkoutWithExercises(id: Long): WorkoutWithExercises?

    @Query(
        """
        SELECT w.id, w.name, w.startedAt, w.finishedAt,
          (SELECT COUNT(*) FROM workout_exercises we WHERE we.workoutId = w.id) AS exerciseCount,
          (SELECT COUNT(*) FROM sets s
             JOIN workout_exercises we ON we.id = s.workoutExerciseId
            WHERE we.workoutId = w.id AND s.prType IS NOT NULL) AS prCount
        FROM workouts w
        WHERE w.finishedAt IS NOT NULL
        ORDER BY w.startedAt DESC, w.id DESC
        """,
    )
    abstract fun observeFinished(): Flow<List<WorkoutSummaryRow>>

    @Query("UPDATE workouts SET finishedAt = :finishedAt WHERE id = :id")
    abstract suspend fun setFinishedAt(id: Long, finishedAt: Long?)

    @Query("UPDATE workouts SET name = :name WHERE id = :id")
    abstract suspend fun setWorkoutName(id: Long, name: String)

    @Query("DELETE FROM workouts WHERE id = :id")
    abstract suspend fun deleteWorkout(id: Long)

    // Exercises in a workout

    @Insert
    abstract suspend fun insertWorkoutExercise(workoutExercise: WorkoutExerciseEntity): Long

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM workout_exercises WHERE workoutId = :workoutId")
    abstract suspend fun nextExercisePosition(workoutId: Long): Int

    @Query(
        """
        DELETE FROM workout_exercises
        WHERE workoutId = :workoutId
          AND id NOT IN (SELECT workoutExerciseId FROM sets)
        """,
    )
    abstract suspend fun deleteExercisesWithoutSets(workoutId: Long)

    // Sets

    @Insert
    abstract suspend fun insertSet(set: SetEntity): Long

    @Query("SELECT * FROM sets WHERE id = :id")
    abstract suspend fun getSet(id: Long): SetEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM sets WHERE workoutExerciseId = :workoutExerciseId")
    abstract suspend fun nextSetPosition(workoutExerciseId: Long): Int

    @Query("UPDATE sets SET weightKg = :value WHERE id = :setId")
    abstract suspend fun setWeightKg(setId: Long, value: Double?)

    @Query("UPDATE sets SET reps = :value WHERE id = :setId")
    abstract suspend fun setReps(setId: Long, value: Int?)

    @Query("UPDATE sets SET distanceM = :value WHERE id = :setId")
    abstract suspend fun setDistanceM(setId: Long, value: Double?)

    @Query("UPDATE sets SET durationS = :value WHERE id = :setId")
    abstract suspend fun setDurationS(setId: Long, value: Double?)

    @Query("UPDATE sets SET speedMps = :value WHERE id = :setId")
    abstract suspend fun setSpeedMps(setId: Long, value: Double?)

    @Query("UPDATE sets SET inclinePct = :value WHERE id = :setId")
    abstract suspend fun setInclinePct(setId: Long, value: Double?)

    @Query("UPDATE sets SET rpe = :value WHERE id = :setId")
    abstract suspend fun setRpe(setId: Long, value: Double?)

    @Query("UPDATE sets SET done = :done, completedAt = :completedAt WHERE id = :setId")
    abstract suspend fun setDone(setId: Long, done: Boolean, completedAt: Long?)

    @Query(
        """
        SELECT COUNT(*) FROM sets
        WHERE done = 1 AND workoutExerciseId IN
          (SELECT id FROM workout_exercises WHERE workoutId = :workoutId)
        """,
    )
    abstract suspend fun countDoneSets(workoutId: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM sets
        WHERE done = 0 AND workoutExerciseId IN
          (SELECT id FROM workout_exercises WHERE workoutId = :workoutId)
        """,
    )
    abstract suspend fun countOpenSets(workoutId: Long): Int

    @Query(
        """
        DELETE FROM sets
        WHERE done = 0 AND workoutExerciseId IN
          (SELECT id FROM workout_exercises WHERE workoutId = :workoutId)
        """,
    )
    abstract suspend fun deleteOpenSets(workoutId: Long)

    // Editing a workout in progress

    @Query("UPDATE workouts SET note = :note WHERE id = :id")
    abstract suspend fun setWorkoutNote(id: Long, note: String)

    @Query("UPDATE workout_exercises SET note = :note WHERE id = :id")
    abstract suspend fun setExerciseNote(id: Long, note: String)

    @Query("SELECT * FROM workout_exercises WHERE id = :id")
    abstract suspend fun getWorkoutExercise(id: Long): WorkoutExerciseEntity?

    @Query("SELECT * FROM workout_exercises WHERE workoutId = :workoutId ORDER BY position, id")
    abstract suspend fun getWorkoutExercises(workoutId: Long): List<WorkoutExerciseEntity>

    @Query("DELETE FROM workout_exercises WHERE id = :id")
    abstract suspend fun deleteWorkoutExercise(id: Long)

    @Query("UPDATE workout_exercises SET position = :position WHERE id = :id")
    abstract suspend fun setExercisePosition(id: Long, position: Int)

    @Query("SELECT * FROM sets WHERE workoutExerciseId = :workoutExerciseId ORDER BY position, id")
    abstract suspend fun getSetsOfCard(workoutExerciseId: Long): List<SetEntity>

    @Query("DELETE FROM sets WHERE id = :id")
    abstract suspend fun deleteSet(id: Long)

    @Query("UPDATE sets SET position = :position WHERE id = :id")
    abstract suspend fun setSetPosition(id: Long, position: Int)

    /** Every set of [exerciseId] in the workout in progress (finishedAt null). */
    @Query(
        """
        SELECT s.* FROM sets s
        JOIN workout_exercises we ON we.id = s.workoutExerciseId
        JOIN workouts w ON w.id = we.workoutId
        WHERE we.exerciseId = :exerciseId AND w.finishedAt IS NULL
        """,
    )
    abstract suspend fun getSetsOfExerciseInActiveWorkout(exerciseId: Long): List<SetEntity>

    @Update
    abstract suspend fun updateSet(set: SetEntity)

    @Query("SELECT * FROM exercise_columns WHERE exerciseId = :exerciseId ORDER BY position")
    abstract suspend fun getColumns(exerciseId: Long): List<ExerciseColumnEntity>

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
    abstract suspend fun getPreviousSets(exerciseId: Long, excludeWorkoutId: Long): List<SetEntity>

    /**
     * The whole detail of a workout in one consistent snapshot: the workout with its
     * cards and sets, plus, for an active workout, each exercise's previous sets.
     */
    @Transaction
    open suspend fun loadWorkoutSnapshot(workoutId: Long): WorkoutSnapshot? {
        val row = getWorkoutWithExercises(workoutId) ?: return null
        if (row.workout.finishedAt != null) return WorkoutSnapshot(row, emptyMap())
        val previous = row.exercises.map { it.workoutExercise.exerciseId }.distinct()
            .associateWith { getPreviousSets(it, workoutId) }
        return WorkoutSnapshot(row, previous)
    }

    // Routines, repeating and editing finished workouts

    @Query(
        """
        SELECT w.id, w.name, w.startedAt, w.finishedAt,
          (SELECT COUNT(*) FROM workout_exercises we WHERE we.workoutId = w.id) AS exerciseCount,
          (SELECT COUNT(*) FROM sets s
             JOIN workout_exercises we ON we.id = s.workoutExerciseId
            WHERE we.workoutId = w.id AND s.prType IS NOT NULL) AS prCount
        FROM workouts w
        WHERE w.finishedAt IS NOT NULL
        ORDER BY w.startedAt DESC, w.id DESC
        LIMIT 1
        """,
    )
    abstract fun observeLastFinished(): Flow<WorkoutSummaryRow?>

    /** Each card of the workout in position order with its number of set rows. */
    @Query(
        """
        SELECT we.exerciseId AS exerciseId,
          (SELECT COUNT(*) FROM sets s WHERE s.workoutExerciseId = we.id) AS setCount
        FROM workout_exercises we
        WHERE we.workoutId = :workoutId
        ORDER BY we.position, we.id
        """,
    )
    abstract suspend fun getCardSetCounts(workoutId: Long): List<CardSetCountRow>

    @Query("UPDATE workouts SET startedAt = :startedAt, finishedAt = :finishedAt WHERE id = :id")
    abstract suspend fun setTimes(id: Long, startedAt: Long, finishedAt: Long)

    // Personal records

    /** Every completed set of [exerciseId], from every workout; uses the exerciseId index. */
    @Query(
        """
        SELECT s.id AS id, s.prType AS prType, w.id AS workoutId, w.startedAt AS startedAt,
          w.finishedAt AS finishedAt, we.position AS cardPosition, s.position AS setPosition,
          s.completedAt AS completedAt, s.weightKg AS weightKg, s.reps AS reps,
          s.distanceM AS distanceM, s.durationS AS durationS, s.speedMps AS speedMps
        FROM workout_exercises we
        JOIN sets s ON s.workoutExerciseId = we.id
        JOIN workouts w ON w.id = we.workoutId
        WHERE we.exerciseId = :exerciseId AND s.done = 1
        """,
    )
    abstract suspend fun getCompletedSetsOfExercise(exerciseId: Long): List<RecordSetRow>

    @Query("UPDATE sets SET prType = :prType WHERE id = :id")
    abstract suspend fun setPrType(id: Long, prType: String?)

    /** Number of finished workouts whose finish time is in [from, until). */
    @Query("SELECT COUNT(*) FROM workouts WHERE finishedAt >= :from AND finishedAt < :until")
    abstract suspend fun countFinishedBetween(from: Long, until: Long): Int
}
