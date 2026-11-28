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
 * two years, each with [EXERCISES_PER_WORKOUT] exercises and [setsPerWorkout] completed
 * sets in total, split unevenly over its cards (6 to 10 per card). On top of that one
 * unfinished workout with ticked and unticked sets, which no Progress result may show.
 * Written with raw statements in one transaction, not through the repositories.
 */
object LargeDataset {
    const val EXERCISES_PER_WORKOUT = 5
    private const val DAY_MS = 86_400_000L
    private const val SPAN_DAYS = 730L
    private const val MIN_SETS_PER_CARD = 6
    private const val MAX_SETS_PER_CARD = 10

    /** The end of the generated history; the newest finished workout starts a little before it. */
    const val END_MS = 1_750_000_000_000L

    /** Weight of the active workout's ticked sets: far above anything in the finished history. */
    const val ACTIVE_WEIGHT_KG = 999.0

    class Result(
        /** The roughly 25 exercises used by finished workouts, most likely to be drawn first. */
        val exerciseIds: List<Long>,
        val workoutCount: Int,
        /** Completed sets in finished workouts only. */
        val setCount: Int,
        /** The unfinished workout. It also holds a built-in exercise no finished workout uses. */
        val activeWorkoutId: Long,
        val activeOnlyExerciseId: Long,
    )

    /**
     * Seeds the built-in library if needed and inserts the history: [workouts] finished
     * workouts with [setsPerWorkout] completed sets each (the defaults give 20,000 sets),
     * plus the unfinished workout.
     */
    suspend fun generate(
        db: SetlistDatabase,
        workouts: Int = 500,
        setsPerWorkout: Int = 40,
        seed: Long = 1,
    ): Result {
        require(setsPerWorkout in EXERCISES_PER_WORKOUT * MIN_SETS_PER_CARD..EXERCISES_PER_WORKOUT * MAX_SETS_PER_CARD) {
            "setsPerWorkout out of range"
        }
        ExerciseRepository(db, FakeClock()).seedBuiltInsIfNeeded()
        val all = db.exerciseDao().observeAll().first().sortedBy { it.exercise.name }
        val strength = all.filter { it.has(FieldType.WEIGHT) && it.has(FieldType.REPS) }.take(20)
        val cardio = all.filter { it.has(FieldType.DISTANCE) && it.has(FieldType.DURATION) }.take(5)
        val pool = strength + cardio
        check(pool.size >= EXERCISES_PER_WORKOUT) { "not enough seeded exercises" }
        val activeOnly = all.first { it.has(FieldType.WEIGHT) && it !in pool }
        val rnd = Random(seed)
        // A personal base weight per strength exercise.
        val baseKg = pool.associate { it.exercise.id to 20.0 + rnd.nextInt(33) * 2.5 }
        var sets = 0
        var activeId = 0L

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
                    "distanceM, durationS, speedMps, autoMask) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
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
                val perCard = splitSets(setsPerWorkout, rnd)
                chosen.forEachIndexed { cardPos, ex ->
                    insCard.bindLong(1, workoutId)
                    insCard.bindLong(2, ex.exercise.id)
                    insCard.bindLong(3, cardPos.toLong())
                    val cardId = insCard.executeInsert()
                    val progress = 1.0 + 0.3 * i / workouts
                    for (s in 0 until perCard[cardPos]) {
                        insertSet(insSet, rnd, cardId, s, true, startedAt + (cardPos * 10 + s) * 120_000L, ex, baseKg, progress)
                        sets++
                    }
                }
            }

            // The workout in progress: never part of any Progress result.
            val activeStart = END_MS - 3_600_000L
            insWorkout.bindString(1, "In progress")
            insWorkout.bindLong(2, activeStart)
            insWorkout.bindNull(3)
            activeId = insWorkout.executeInsert()
            listOf(activeOnly, pool[0], pool[1]).forEachIndexed { cardPos, ex ->
                insCard.bindLong(1, activeId)
                insCard.bindLong(2, ex.exercise.id)
                insCard.bindLong(3, cardPos.toLong())
                val cardId = insCard.executeInsert()
                for (s in 0 until 5) {
                    val done = s < 3
                    insSet.bindLong(1, cardId)
                    insSet.bindLong(2, s.toLong())
                    insSet.bindLong(3, if (done) 1 else 0)
                    if (done) insSet.bindLong(4, activeStart + s * 60_000L) else insSet.bindNull(4)
                    insSet.bindDouble(5, ACTIVE_WEIGHT_KG)
                    insSet.bindLong(6, 5)
                    insSet.bindNull(7)
                    insSet.bindNull(8)
                    insSet.bindNull(9)
                    insSet.executeInsert()
                }
            }
            listOf<SupportSQLiteStatement>(insWorkout, insCard, insSet).forEach { it.close() }
        }
        return Result(pool.map { it.exercise.id }, workouts, sets, activeId, activeOnly.exercise.id)
    }

    /** [total] sets over five cards, each 6 to 10, uneven but summing to exactly [total]. */
    private fun splitSets(total: Int, rnd: Random): IntArray {
        val n = EXERCISES_PER_WORKOUT
        val counts = IntArray(n) { total / n }
        repeat(total % n) { counts[it]++ }
        repeat(12) {
            val from = rnd.nextInt(n)
            val to = rnd.nextInt(n)
            if (from != to && counts[from] > MIN_SETS_PER_CARD && counts[to] < MAX_SETS_PER_CARD) {
                counts[from]--
                counts[to]++
            }
        }
        return counts
    }

    private fun insertSet(
        stmt: SupportSQLiteStatement,
        rnd: Random,
        cardId: Long,
        position: Int,
        done: Boolean,
        completedAt: Long,
        ex: ExerciseWithColumns,
        baseKg: Map<Long, Double>,
        progress: Double,
    ) {
        stmt.bindLong(1, cardId)
        stmt.bindLong(2, position.toLong())
        stmt.bindLong(3, if (done) 1 else 0)
        stmt.bindLong(4, completedAt)
        if (ex.has(FieldType.WEIGHT)) {
            val kg = Math.round(baseKg.getValue(ex.exercise.id) * progress / 2.5) * 2.5
            stmt.bindDouble(5, kg)
            stmt.bindLong(6, (5 + rnd.nextInt(8)).toLong())
            stmt.bindNull(7)
            stmt.bindNull(8)
            stmt.bindNull(9)
        } else {
            val distance = 2000.0 + rnd.nextInt(60) * 100.0
            val speed = 2.5 + rnd.nextInt(15) / 10.0
            stmt.bindNull(5)
            stmt.bindNull(6)
            stmt.bindDouble(7, distance)
            stmt.bindDouble(8, Math.round(distance / speed).toDouble())
            if (ex.has(FieldType.SPEED)) stmt.bindDouble(9, speed) else stmt.bindNull(9)
        }
        stmt.executeInsert()
    }

    private fun ExerciseWithColumns.has(field: FieldType) = columns.any { it.field == field }
}
