package app.setlist.data

import android.util.Log
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.LargeDataset
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.Metric
import app.setlist.core.weeklyTotals
import app.setlist.data.db.Migrations
import app.setlist.data.db.SetEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.NameResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class ProgressRepositoryTest {
    private val utc = ZoneId.of("UTC")
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var progress: ProgressRepository
    private var bench = 0L
    private var squat = 0L
    private var row = 0L
    private val dao get() = db.workoutDao()

    /** Sunday 2025-06-15, 12:00 UTC. Weeks start on Mondays: 2025-06-09 is this week's. */
    private val today = at(LocalDate.of(2025, 6, 15), 12)

    private fun at(date: LocalDate, hour: Int): Long =
        date.atTime(hour, 0).atZone(utc).toInstant().toEpochMilli()

    @Before
    fun setUp() = runBlocking {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock(today)
        workouts = WorkoutRepository(db, clock) { utc }
        exercises = ExerciseRepository(db, clock)
        progress = ProgressRepository(db, clock) { utc }
        bench = exercises.create("Bench Press", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        squat = exercises.create("Squat", Category.LEGS, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        row = exercises.create("Row", Category.BACK, listOf(FieldType.REPS))!!
    }

    @After
    fun tearDown() = db.close()

    /** A set: weight (kg) and reps; either may be missing. */
    private fun s(kg: Double?, reps: Int?) = kg to reps

    /**
     * A finished workout started at [start] lasting [minutes], with one card per entry of
     * [cards] (exercise id and ticked sets). The clock goes back to today afterwards.
     */
    private suspend fun finishedWorkout(
        start: Long,
        minutes: Int,
        vararg cards: Pair<Long, List<Pair<Double?, Int?>>>,
    ): Long {
        clock.now = start
        val w = workouts.startWorkout()
        for ((exerciseId, sets) in cards) {
            val card = workouts.addExercise(w, exerciseId, emptySets = 0)
            sets.forEachIndexed { i, (kg, reps) ->
                dao.insertSet(
                    SetEntity(workoutExerciseId = card, position = i, done = true, weightKg = kg, reps = reps),
                )
            }
        }
        clock.now = start + minutes * 60_000L
        workouts.finishWorkout(w)
        clock.now = today
        return w
    }

    private var w1 = 0L
    private var w2 = 0L
    private var w3 = 0L
    private var w4 = 0L

    /**
     * W1 May 27: bench 60x8, 50x10; row 10 and 12 reps (45 min).
     * W2 Jun 10: bench 62.5x5 (60 min), plus an unticked set stored after finishing.
     * W3 Jun 11: squat 100x3 (30 min).
     * W4 Jun 12: bench on one card 60x8 and again on a second card 70x4 (60 min).
     */
    private suspend fun buildHistory() {
        w1 = finishedWorkout(
            at(LocalDate.of(2025, 5, 27), 10), 45,
            bench to listOf(s(60.0, 8), s(50.0, 10)),
            row to listOf(s(null, 10), s(null, 12)),
        )
        w2 = finishedWorkout(at(LocalDate.of(2025, 6, 10), 10), 60, bench to listOf(s(62.5, 5)))
        val card = workouts.getWorkout(w2)!!.exercises.first().id
        dao.insertSet(SetEntity(workoutExerciseId = card, position = 5, done = false, weightKg = 100.0, reps = 1))
        w3 = finishedWorkout(at(LocalDate.of(2025, 6, 11), 10), 30, squat to listOf(s(100.0, 3)))
        w4 = finishedWorkout(
            at(LocalDate.of(2025, 6, 12), 10), 60,
            bench to listOf(s(60.0, 8)),
            bench to listOf(s(70.0, 4)),
        )
    }

    @Test
    fun weeklyTotalsAcrossTwoWeeksWithAnEmptyWeek() = runBlocking {
        buildHistory()
        val weeks = progress.weeklyTotals(3).first()
        assertEquals(
            listOf(LocalDate.of(2025, 5, 26), LocalDate.of(2025, 6, 2), LocalDate.of(2025, 6, 9)),
            weeks.map { it.weekStart },
        )
        assertEquals(listOf(1, 0, 3), weeks.map { it.workouts })
        assertEquals(listOf(2700L, 0L, 9000L), weeks.map { it.totalSeconds })
        assertEquals(12, progress.weeklyTotals().first().size)
    }

    @Test
    fun loggedExercisesHaveOrderDefaultMetricAndTrend() = runBlocking {
        buildHistory()
        // The workout in progress never counts.
        clock.now = today
        val active = workouts.startWorkout()
        val card = workouts.addExercise(active, bench, emptySets = 0)
        dao.insertSet(SetEntity(workoutExerciseId = card, position = 0, done = true, weightKg = 200.0, reps = 1))

        val list = progress.loggedExercises.first()
        assertEquals(listOf("Bench Press", "Squat", "Row"), list.map { it.name })
        val benchRow = list[0]
        assertEquals(Metric.ESTIMATED_1RM, benchRow.defaultMetric)
        assertEquals(at(LocalDate.of(2025, 6, 12), 10), benchRow.lastLoggedAt)
        // 60 x 8 -> 76; 62.5 x 5 -> 72.9167; W4 best of 60 x 8 (76) and 70 x 4 (79.3333).
        assertEquals(listOf(76.0, 62.5 * (1 + 5 / 30.0), 70 * (1 + 4 / 30.0)), benchRow.trend)
        assertEquals(listOf(100 * (1 + 3 / 30.0)), list[1].trend)
        assertEquals(Metric.MOST_REPS, list[2].defaultMetric)
        assertEquals(listOf(12.0), list[2].trend)
    }

    @Test
    fun anExerciseOnTwoCardsGivesOnePoint() = runBlocking {
        buildHistory()
        val history = progress.exerciseHistory(bench).first()!!
        assertEquals("Bench Press", history.name)
        assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), history.columns)
        assertEquals(listOf(w1, w2, w4), history.points.map { it.workoutId })
        val w4Sets = history.points.last().sets
        assertEquals(listOf(60.0 to 8, 70.0 to 4), w4Sets.map { it.weightKg to it.reps })
        // The unticked set of W2 and the other exercises are not in the points.
        assertEquals(listOf(62.5 to 5), history.points[1].sets.map { it.weightKg to it.reps })
        assertEquals(listOf(60.0 to 8, 50.0 to 10), history.points[0].sets.map { it.weightKg to it.reps })
    }

    @Test
    fun unknownExerciseIsNullAndUnusedExerciseHasNoPoints() = runBlocking {
        buildHistory()
        assertNull(progress.exerciseHistory(9999).first())
        val unused = exercises.create("Curl", Category.ARMS, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        assertEquals(emptyList<Any>(), progress.exerciseHistory(unused).first()!!.points)
        assertTrue(progress.loggedExercises.first().none { it.exerciseId == unused })
    }

    @Test
    fun archivedExerciseStillAppears() = runBlocking {
        buildHistory()
        exercises.setArchived(row, true)
        assertTrue(progress.loggedExercises.first().any { it.exerciseId == row })
        assertEquals(2, progress.exerciseHistory(row).first()!!.points.single().sets.size)
    }

    /** Collects a flow into a list so a test can wait for the next emission. */
    private class Collector<T>(scope: CoroutineScope, flow: Flow<T>) {
        val values = CopyOnWriteArrayList<T>()
        init {
            scope.launch { flow.collect { values += it } }
        }

        suspend fun first(): T = awaitCount(1)

        suspend fun awaitCount(n: Int): T {
            withTimeout(5_000) { while (values.size < n) delay(10) }
            return values.last()
        }

        /** Runs [action] and returns the next emission; fails if none arrives. */
        suspend fun after(action: suspend () -> Unit): T {
            val n = values.size
            action()
            return awaitCount(n + 1)
        }

    }

    @Test
    fun flowsUpdateWhenWorkoutsChange() = runBlocking {
        buildHistory()
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val weekly = Collector(scope, progress.weeklyTotals(12))
            val logged = Collector(scope, progress.loggedExercises)
            val history = Collector(scope, progress.exerciseHistory(bench))
            weekly.first(); logged.first(); history.first()
            assertEquals(3, weekly.values.last().last().workouts)

            // Finishing a workout.
            val lc = logged.values.size
            val hc = history.values.size
            val newWeekly = weekly.after {
                finishedWorkout(at(LocalDate.of(2025, 6, 15), 9), 30, bench to listOf(s(80.0, 5)))
            }
            assertEquals(4, newWeekly.last().workouts)
            val newLogged = logged.awaitCount(lc + 1)
            val newHistory = history.awaitCount(hc + 1)!!
            assertEquals(4, newHistory.points.size)
            assertEquals(80.0 * (1 + 5 / 30.0), newLogged[0].trend.last(), 1e-9)

            // Editing a value of a finished workout's set (weight 60 -> 90 in W1).
            val w1Sets = workouts.getWorkout(w1)!!.exercises.first { it.exerciseId == bench }.sets
            val lc2 = logged.values.size
            val edited = history.after { workouts.setField(w1Sets[0].id, FieldType.WEIGHT, 90.0) }
            assertEquals(90.0, edited!!.points.first().sets.first().weightKg!!, 0.0)
            assertEquals(90 * (1 + 8 / 30.0), logged.awaitCount(lc2 + 1)[0].trend.first(), 1e-9)

            // Deleting a set (the second set of W1's bench card).
            val afterDelete = history.after { workouts.deleteSet(w1Sets[1].id) }
            assertEquals(1, afterDelete!!.points.first().sets.size)

            // Moving a workout to another week (W1 from week of May 26 to week of Jun 2).
            val moved = weekly.after {
                val ok = workouts.setWorkoutTimes(
                    w1, at(LocalDate.of(2025, 6, 3), 10), at(LocalDate.of(2025, 6, 3), 10) + 45 * 60_000L,
                )
                assertTrue(ok)
            }
            assertEquals(listOf(0, 1, 4), moved.takeLast(3).map { it.workouts })

            // Deleting a workout (W4).
            val hc3 = history.values.size
            val afterWorkoutDelete = weekly.after { workouts.deleteWorkout(w4) }
            assertEquals(3, afterWorkoutDelete.last().workouts)
            val h = history.awaitCount(hc3 + 1)!!
            assertTrue(h.points.none { it.workoutId == w4 })
            assertEquals(3, h.points.size)
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    @Test
    fun flowsUpdateOnRenameColumnsUntickAndLastWorkoutDelete() = runBlocking {
        buildHistory()
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val logged = Collector(scope, progress.loggedExercises)
            val history = Collector(scope, progress.exerciseHistory(bench))
            logged.first(); history.first()

            // Renaming an exercise changes its name in both flows.
            val lc = logged.values.size
            val renamed = history.after { assertEquals(NameResult.Ok, exercises.rename(bench, "Flat Bench")) }
            assertEquals("Flat Bench", renamed!!.name)
            assertTrue(logged.awaitCount(lc + 1).any { it.exerciseId == bench && it.name == "Flat Bench" })

            // Changing its columns shows in the history.
            val withRpe = listOf(FieldType.WEIGHT, FieldType.REPS, FieldType.RPE)
            val columns = history.after { exercises.setColumns(bench, withRpe) }
            assertEquals(withRpe, columns!!.columns)

            // Unticking a set of a finished workout removes it (W2 has just that one).
            val w2Set = workouts.getWorkout(w2)!!.exercises.first().sets.first()
            val lc2 = logged.values.size
            val unticked = history.after { assertTrue(workouts.setDone(w2Set.id, false)) }
            assertEquals(listOf(w1, w4), unticked!!.points.map { it.workoutId })
            assertEquals(2, logged.awaitCount(lc2 + 1).first { it.exerciseId == bench }.trend.size)

            // Deleting the only workout that has an exercise removes it from the list (Row is only in W1).
            assertTrue(logged.values.last().any { it.exerciseId == row })
            val afterDelete = logged.after { workouts.deleteWorkout(w1) }
            assertTrue(afterDelete.none { it.exerciseId == row })
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    @Test
    fun trendKeepsTheLatest20WorkoutsWithAValueOldestFirst() = runBlocking {
        // 22 finished workouts, one per day. The 10th (index 9) has only 15-rep sets, which give
        // no estimated one-rep max, so it is left out; that leaves 21 values, of which the latest 20 stay.
        val day = 86_400_000L
        val start = at(LocalDate.of(2025, 4, 1), 10)
        for (i in 0 until 22) {
            val sets = if (i == 9) listOf(s(40.0, 15)) else listOf(s(50.0 + i, 5))
            finishedWorkout(start + i * day, 30, bench to sets)
        }
        val trend = progress.loggedExercises.first().single { it.exerciseId == bench }.trend
        // 21 values (workouts 0..21 except 9), of which the latest 20 stay: workouts 1..21 except 9.
        val expected = (0 until 22).filter { it != 9 }.takeLast(20).map { (50.0 + it) * (1 + 5 / 30.0) }
        assertEquals(20, trend.size)
        assertEquals(expected, trend)
    }

    /** The app's database on a file, built like SetlistDatabase.build (same journal mode). */
    private fun openFileDatabase(name: String): SetlistDatabase =
        Room.databaseBuilder(TestSupport.app, SetlistDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

    private suspend fun <T> timed(block: suspend () -> T): Pair<T, Long> {
        val start = System.nanoTime()
        val r = block()
        return r to (System.nanoTime() - start) / 1_000_000
    }

    @Test
    fun largeDataset() = runBlocking {
        val name = "progress-perf-test.db"
        TestSupport.app.deleteDatabase(name)
        var fileDb = openFileDatabase(name)
        try {
            clock.now = LargeDataset.END_MS
            val data = LargeDataset.generate(fileDb, workouts = 500, setsPerWorkout = 40, seed = 1)
            assertEquals(20_000, data.setCount)
            val counts = HashMap<Long, Int>()
            fileDb.openHelper.readableDatabase.query(
                "SELECT exerciseId, COUNT(*) FROM workout_exercises GROUP BY exerciseId",
            ).use { c -> while (c.moveToNext()) counts[c.getLong(0)] = c.getInt(1) }
            val mostUsed = counts.maxByOrNull { it.value }!!.key

            class Repos(val db: SetlistDatabase) {
                val progress = ProgressRepository(db, clock) { utc }
                val workouts = WorkoutRepository(db, clock) { utc }
            }

            // Cold: a freshly opened database for each flow, first call only.
            suspend fun <T> cold(call: suspend (Repos) -> T): Pair<T, Long> {
                fileDb.close()
                fileDb = openFileDatabase(name)
                val repos = Repos(fileDb)
                return timed { call(repos) }
            }
            val (_, loggedCold) = cold { it.progress.loggedExercises.first() }
            val (_, historyCold) = cold { it.progress.exerciseHistory(mostUsed).first() }
            val (_, weeklyCold) = cold { it.progress.weeklyTotals().first() }
            val (_, finishedCold) = cold { it.workouts.finishedWorkouts.first() }

            // Warm: the call after one earlier call on the same open database.
            val repos = Repos(fileDb)
            repos.progress.loggedExercises.first()
            repos.progress.exerciseHistory(mostUsed).first()
            repos.progress.weeklyTotals().first()
            repos.workouts.finishedWorkouts.first()
            val (logged, loggedMs) = timed { repos.progress.loggedExercises.first() }
            val (history, historyMs) = timed { repos.progress.exerciseHistory(mostUsed).first() }
            val (weekly, weeklyMs) = timed { repos.progress.weeklyTotals().first() }
            val (finished, finishedMs) = timed { repos.workouts.finishedWorkouts.first() }

            val report = "loggedExercises cold=${loggedCold}ms warm=${loggedMs}ms; " +
                "exerciseHistory cold=${historyCold}ms warm=${historyMs}ms; " +
                "weeklyTotals cold=${weeklyCold}ms warm=${weeklyMs}ms; " +
                "finishedWorkouts cold=${finishedCold}ms warm=${finishedMs}ms"
            Log.i("Perf", report)

            // The workout in progress (and its unticked rows) appears nowhere.
            assertEquals(500, finished.size)
            assertTrue(finished.none { it.id == data.activeWorkoutId })
            assertEquals(data.exerciseIds.toSet(), logged.map { it.exerciseId }.toSet())
            assertTrue(logged.none { it.exerciseId == data.activeOnlyExerciseId })
            assertTrue(logged.all { l -> l.trend.all { it < LargeDataset.ACTIVE_WEIGHT_KG } })
            assertTrue(history!!.points.size > 100)
            assertTrue(history.points.none { it.workoutId == data.activeWorkoutId })
            assertTrue(history.points.all { p -> p.sets.none { it.weightKg == LargeDataset.ACTIVE_WEIGHT_KG } })
            val finishedTimes = ArrayList<Pair<Long, Long>>()
            fileDb.openHelper.readableDatabase.query(
                "SELECT startedAt, finishedAt FROM workouts WHERE finishedAt IS NOT NULL",
            ).use { c -> while (c.moveToNext()) finishedTimes += c.getLong(0) to c.getLong(1) }
            assertEquals(weeklyTotals(finishedTimes, LocalDate.of(2025, 6, 15), utc, 12), weekly)

            assertTrue("loggedExercises too slow: $report", loggedMs < 500)
            assertTrue("exerciseHistory too slow: $report", historyMs < 250)
            assertTrue("weeklyTotals too slow: $report", weeklyMs < 150)
            assertTrue("finishedWorkouts too slow: $report", finishedMs < 250)
        } finally {
            fileDb.close()
            TestSupport.app.deleteDatabase(name)
        }
    }
}
