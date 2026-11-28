package app.setlist.data.db

import androidx.room.Dao
import androidx.room.Query

/** Read-only queries behind the Progress tab. Only finished workouts and ticked sets. */
@Dao
interface ProgressDao {
    @Query("SELECT startedAt, finishedAt FROM workouts WHERE finishedAt IS NOT NULL")
    suspend fun finishedTimes(): List<FinishedTimesRow>

    /** Every completed set of every finished workout, in workout, card and set order. */
    @Query(
        "SELECT w.id AS workoutId, w.startedAt AS startedAt, we.exerciseId AS exerciseId, " +
            "s.weightKg AS weightKg, s.reps AS reps, s.distanceM AS distanceM, " +
            "s.durationS AS durationS, s.speedMps AS speedMps, s.inclinePct AS inclinePct, s.rpe AS rpe " +
            "FROM sets s " +
            "JOIN workout_exercises we ON we.id = s.workoutExerciseId " +
            "JOIN workouts w ON w.id = we.workoutId " +
            "WHERE s.done = 1 AND w.finishedAt IS NOT NULL " +
            "ORDER BY w.startedAt, w.id, we.position, we.id, s.position, s.id",
    )
    suspend fun allCompletedSets(): List<ProgressSetRow>

    /** The same for one exercise (index on workout_exercises.exerciseId). */
    @Query(
        "SELECT w.id AS workoutId, w.startedAt AS startedAt, we.exerciseId AS exerciseId, " +
            "s.weightKg AS weightKg, s.reps AS reps, s.distanceM AS distanceM, " +
            "s.durationS AS durationS, s.speedMps AS speedMps, s.inclinePct AS inclinePct, s.rpe AS rpe " +
            "FROM workout_exercises we " +
            "JOIN sets s ON s.workoutExerciseId = we.id " +
            "JOIN workouts w ON w.id = we.workoutId " +
            "WHERE we.exerciseId = :exerciseId AND s.done = 1 AND w.finishedAt IS NOT NULL " +
            "ORDER BY w.startedAt, w.id, we.position, we.id, s.position, s.id",
    )
    suspend fun completedSetsOf(exerciseId: Long): List<ProgressSetRow>

    @Query("SELECT id, name FROM exercises")
    suspend fun exerciseNames(): List<ExerciseNameRow>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun exercise(id: Long): ExerciseEntity?

    @Query("SELECT * FROM exercise_columns WHERE exerciseId = :id ORDER BY position")
    suspend fun columnsOf(id: Long): List<ExerciseColumnEntity>
}
