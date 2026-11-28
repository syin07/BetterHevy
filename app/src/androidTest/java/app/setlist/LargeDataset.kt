package app.setlist

import androidx.sqlite.db.SupportSQLiteStatement
import app.setlist.core.FieldType
import app.setlist.data.ExerciseRepository
import app.setlist.data.db.ExerciseWithColumns
import app.setlist.data.db.SetlistDatabase
import kotlinx.coroutines.flow.first
import java.util.Random

/**
 * A big, deterministic history for performance tests: finished workouts spread over about
 * two years, each with [EXERCISES_PER_WORKOUT] exercises of [setsPerExercise] completed sets.
 * Written with raw statements in one transaction, not through the repositories.
 */
object LargeDataset {
    const val EXERCISES_PER_WORKOUT = 5
    private const val DAY_MS = 86_400_000L
    private const val SPAN_DAYS = 730L

    /** The end of the generated history; the newest workout starts a little before it. */
    const val END_MS = 1_750_000_000_000L

    class Result(
        /** The roughly 25 exercises used, most likely to be drawn first. */
        val exerciseIds: List<Long>,
        val workoutCount: Int,
        val setCount: Int,
    )

    /**
     * Seeds the built-in library if needed and inserts the history. [workouts] workouts times
     * 5 exercises times [setsPerWorkout] / 5 sets: the default 500 and 40 give 20,000 sets.
     */
    suspend fun generate(
        db: SetlistDatabase,
        workouts: Int = 500,
        setsPerWorkout: Int = 40,
        seed: Long = 1,
    ): Result {
        ExerciseRepository(db, FakeClock()).seedBuiltInsIfNeeded()
        val all = db.exerciseDao().observeAll().first().sortedBy { it.exercise.name }
        val strength = all.filter { it.has(FieldType.WEIGHT) && it.has(FieldType.REPS) }.take(20)
        val cardio = all.filter { it.has(FieldType.DISTANCE) && it.has(FieldType.DURATION) }.take(5)
        val pool = strength + cardio
        check(pool.size >= EXERCISES_PER_WORKOUT) { "not enough seeded exercises" }
        val setsPerCard = (setsPerWorkout / EXERCISES_PER_WORKOUT).coerceAtLeast(1)
        val rnd = Random(seed)
        // A personal base weight per strength exercise.
        val baseKg = pool.associate { it.exercise.id to 20.0 + rnd.nextInt(33) * 2.5 }
        var sets = 0

        val sql = db.openHelper.writableDatabase
        db.runInTransaction {
            val insWorkout = sql.compileStatement(
                "INSERT INTO workouts (name, startedAt, finishedAt, note) VALUES (?, ?, ?, '')",
            )
            val insCard = sql.compileStatement(
                "INSERT INTO workout_exercises (workoutId, exerciseId, position, note) VALUES (?, ?, ?, '')",
            )
            val insSet = sql.compileStatement(
                "INSERT INTO sets (workoutExerciseId, position, done, completedAt, weightKg, reps, " +
                    "distanceM, durationS, speedMps, autoMask) VALUES (?, ?, 1, ?, ?, ?, ?, ?, ?, 0)",
            )
            for (i in 0 until workouts) {
                val startedAt = END_MS - SPAN_DAYS * DAY_MS +
                    (SPAN_DAYS * DAY_MS - DAY_MS) * i / maxOf(workouts - 1, 1) +
                    rnd.nextInt(3 * 3600) * 1000L
                val durationMs = (40 + rnd.nextInt(45)) * 60_000L
                insWorkout.bindString(1, "Workout $i")
                insWorkout.bindLong(2, startedAt)
                insWorkout.bindLong(3, startedAt + durationMs)
                val workoutId = insWorkout.executeInsert()

                val chosen = LinkedHashSet<ExerciseWithColumns>()
                while (chosen.size < EXERCISES_PER_WORKOUT) {
                    // Squared draw: low indexes (the first strength exercises) are used most.
                    val r = rnd.nextDouble()
                    chosen += pool[(r * r * pool.size).toInt().coerceAtMost(pool.size - 1)]
                }
                chosen.forEachIndexed { cardPos, ex ->
                    insCard.bindLong(1, workoutId)
                    insCard.bindLong(2, ex.exercise.id)
                    insCard.bindLong(3, cardPos.toLong())
                    val cardId = insCard.executeInsert()
                    val progress = 1.0 + 0.3 * i / workouts
                    for (s in 0 until setsPerCard) {
                        insSet.bindLong(1, cardId)
                        insSet.bindLong(2, s.toLong())
                        insSet.bindLong(3, startedAt + (cardPos * setsPerCard + s) * 120_000L)
                        if (ex.has(FieldType.WEIGHT)) {
                            val kg = Math.round(baseKg.getValue(ex.exercise.id) * progress / 2.5) * 2.5
                            insSet.bindDouble(4, kg)
                            insSet.bindLong(5, (5 + rnd.nextInt(8)).toLong())
                            insSet.bindNull(6)
                            insSet.bindNull(7)
                            insSet.bindNull(8)
                        } else {
                            val distance = 2000.0 + rnd.nextInt(60) * 100.0
                            val speed = 2.5 + rnd.nextInt(15) / 10.0
                            insSet.bindNull(4)
                            insSet.bindNull(5)
                            insSet.bindDouble(6, distance)
                            insSet.bindDouble(7, Math.round(distance / speed).toDouble())
                            if (ex.has(FieldType.SPEED)) insSet.bindDouble(8, speed) else insSet.bindNull(8)
                        }
                        insSet.executeInsert()
                        sets++
                    }
                }
            }
            listOf<SupportSQLiteStatement>(insWorkout, insCard, insSet).forEach { it.close() }
        }
        return Result(pool.map { it.exercise.id }, workouts, sets)
    }

    private fun ExerciseWithColumns.has(field: FieldType) = columns.any { it.field == field }
}
