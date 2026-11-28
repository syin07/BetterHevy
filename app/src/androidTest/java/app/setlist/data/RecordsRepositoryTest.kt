package app.setlist.data

import android.util.Log
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.RecordType
import app.setlist.core.Records
import app.setlist.core.SetValues
import app.setlist.data.db.SetEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.db.WorkoutEntity
import app.setlist.data.db.WorkoutExerciseEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class RecordsRepositoryTest {
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private var bench = 0L
    private var pushUps = 0L
    private var run = 0L
    private var plank = 0L
    private val dao get() = db.workoutDao()

    private val W = RecordType.HEAVIEST_WEIGHT
    private val ORM = RecordType.BEST_1RM
    private val REPS = RecordType.MOST_REPS
    private val DIST = RecordType.LONGEST_DISTANCE
    private val SPEED = RecordType.BEST_SPEED
    private val DUR = RecordType.LONGEST_DURATION

    private data class V(
        val kg: Double? = null,
        val reps: Int? = null,
        val dist: Double? = null,
        val dur: Double? = null,
    )

    @Before
    fun setUp() = runBlocking {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock(1_000_000_000_000L)
        workouts = WorkoutRepository(db, clock) { ZoneId.of("UTC") }
        exercises = ExerciseRepository(db, clock)
        bench = exercises.create("Bench Press", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        pushUps = exercises.create("Push Up", Category.CHEST, listOf(FieldType.REPS))!!
        run = exercises.create("Run", Category.CARDIO, listOf(FieldType.DISTANCE, FieldType.DURATION))!!
        plank = exercises.create("Plank", Category.CORE, listOf(FieldType.DURATION))!!
    }

    @After
    fun tearDown() = db.close()

    private suspend fun fill(setId: Long, v: V) {
        v.kg?.let { workouts.setField(setId, FieldType.WEIGHT, it) }
        v.reps?.let { workouts.setField(setId, FieldType.REPS, it.toDouble()) }
        v.dist?.let { workouts.setField(setId, FieldType.DISTANCE, it) }
        v.dur?.let { workouts.setField(setId, FieldType.DURATION, it) }
    }

    private suspend fun tick(setId: Long, v: V) {
        fill(setId, v)
        clock.advanceSeconds(10)
        assertTrue(workouts.setDone(setId, true))
    }

    /** Logs and finishes one workout; the sets are ticked in the given order. */
    private suspend fun session(exerciseId: Long, vararg v: V): Pair<Long, List<Long>> {
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, exerciseId, v.size)
        val ids = dao.getSetsOfCard(card).map { it.id }
        v.forEachIndexed { i, x -> tick(ids[i], x) }
        clock.advanceSeconds(60)
        workouts.finishWorkout(w)
        return w to ids
    }

    private suspend fun prs(ids: List<Long>): List<RecordType?> =
        ids.map { id -> dao.getSet(id)?.prType?.let { RecordType.valueOf(it) } }

    private suspend fun totalStored(): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM sets WHERE prType IS NOT NULL").use {
            it.moveToFirst()
            it.getInt(0)
        }

    @Test
    fun heaviestWeight() = runBlocking {
        val (_, a) = session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 110.0, reps = 3))
        assertEquals(listOf<RecordType?>(null), prs(a))
        assertEquals(listOf<RecordType?>(W), prs(b))
    }

    @Test
    fun bestOneRepMaxWithLighterWeight() = runBlocking {
        val (_, a) = session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 90.0, reps = 10))
        assertEquals(listOf<RecordType?>(null), prs(a))
        assertEquals(listOf<RecordType?>(ORM), prs(b))
    }

    @Test
    fun mostReps() = runBlocking {
        val (_, a) = session(pushUps, V(reps = 10))
        val (_, b) = session(pushUps, V(reps = 12), V(reps = 11))
        assertEquals(listOf<RecordType?>(null), prs(a))
        assertEquals(listOf<RecordType?>(REPS, null), prs(b))
    }

    @Test
    fun longestDistance() = runBlocking {
        val (_, a) = session(run, V(dist = 1000.0, dur = 300.0))
        val (_, b) = session(run, V(dist = 1500.0, dur = 600.0))
        assertEquals(listOf<RecordType?>(null), prs(a))
        assertEquals(listOf<RecordType?>(DIST), prs(b))
    }

    @Test
    fun bestSpeed() = runBlocking {
        val (_, a) = session(run, V(dist = 1000.0, dur = 300.0))
        val (_, b) = session(run, V(dist = 800.0, dur = 200.0))
        assertEquals(listOf<RecordType?>(null), prs(a))
        assertEquals(listOf<RecordType?>(SPEED), prs(b))
    }

    @Test
    fun longestDuration() = runBlocking {
        val (_, a) = session(plank, V(dur = 60.0))
        val (_, b) = session(plank, V(dur = 90.0))
        assertEquals(listOf<RecordType?>(null), prs(a))
        assertEquals(listOf<RecordType?>(DUR), prs(b))
    }

    @Test
    fun onlyTheFirstBrokenRecordIsStored() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 110.0, reps = 8))
        assertEquals(listOf<RecordType?>(W), prs(b))
        session(run, V(dist = 1000.0, dur = 300.0))
        val (_, d) = session(run, V(dist = 2000.0, dur = 300.0))
        assertEquals(listOf<RecordType?>(DIST), prs(d))
    }

    @Test
    fun withinAWorkoutTickOrderDecidesWhoIsEarlier() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench, 3)
        val ids = dao.getSetsOfCard(card).map { it.id }
        tick(ids[1], V(kg = 120.0, reps = 5))
        tick(ids[0], V(kg = 115.0, reps = 5))
        tick(ids[2], V(kg = 120.0, reps = 5))
        // Row 1 was ticked first and beats history; row 0 and row 2 do not beat 120.
        assertEquals(listOf<RecordType?>(null, W, null), prs(ids))
    }

    @Test
    fun untickClearsAndLaterSetInheritsTheRecord() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench, 2)
        val ids = dao.getSetsOfCard(card).map { it.id }
        tick(ids[0], V(kg = 110.0, reps = 5))
        tick(ids[1], V(kg = 105.0, reps = 5))
        assertEquals(listOf<RecordType?>(W, null), prs(ids))
        assertTrue(workouts.setDone(ids[0], false))
        assertEquals(listOf<RecordType?>(null, W), prs(ids))
        clock.advanceSeconds(10)
        assertTrue(workouts.setDone(ids[0], true))
        // Re-ticked last: it is now the later set, and 110 beats 105.
        assertEquals(listOf<RecordType?>(W, W), prs(ids))
    }

    @Test
    fun editingATickedSetInTheActiveWorkout() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench, 1)
        val ids = dao.getSetsOfCard(card).map { it.id }
        tick(ids[0], V(kg = 90.0, reps = 5))
        assertEquals(listOf<RecordType?>(null), prs(ids))
        workouts.setField(ids[0], FieldType.WEIGHT, 110.0)
        assertEquals(listOf<RecordType?>(W), prs(ids))
        workouts.setField(ids[0], FieldType.WEIGHT, 80.0)
        assertEquals(listOf<RecordType?>(null), prs(ids))
    }

    @Test
    fun editingAnOldWorkoutMovesRecords() = runBlocking {
        val (_, a) = session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 110.0, reps = 5))
        val (_, c) = session(bench, V(kg = 120.0, reps = 5))
        assertEquals(listOf<RecordType?>(null, W, W), prs(a + b + c))
        workouts.setField(a[0], FieldType.WEIGHT, 115.0)
        assertEquals(listOf<RecordType?>(null, null, W), prs(a + b + c))
        workouts.setField(a[0], FieldType.WEIGHT, 125.0)
        assertEquals(listOf<RecordType?>(null, null, null), prs(a + b + c))
        workouts.setField(a[0], FieldType.WEIGHT, 100.0)
        assertEquals(listOf<RecordType?>(null, W, W), prs(a + b + c))
    }

    @Test
    fun deletingASetThatHeldARecord() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 110.0, reps = 5))
        val (_, c) = session(bench, V(kg = 105.0, reps = 5))
        assertEquals(listOf<RecordType?>(W, null), prs(b + c))
        workouts.deleteSet(b[0])
        assertEquals(listOf<RecordType?>(W), prs(c))
    }

    @Test
    fun removingACardThatHeldARecord() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        val (wb, _) = session(bench, V(kg = 110.0, reps = 5))
        val (_, c) = session(bench, V(kg = 105.0, reps = 5))
        assertEquals(listOf<RecordType?>(null), prs(c))
        workouts.removeExercise(dao.getWorkoutExercises(wb).single().id)
        assertEquals(listOf<RecordType?>(W), prs(c))
    }

    @Test
    fun deletingTheFirstWorkoutPromotesTheNext() = runBlocking {
        val (wa, _) = session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 110.0, reps = 5))
        val (_, c) = session(bench, V(kg = 120.0, reps = 5))
        assertEquals(listOf<RecordType?>(W, W), prs(b + c))
        workouts.deleteWorkout(wa)
        assertEquals(listOf<RecordType?>(null, W), prs(b + c))
    }

    @Test
    fun changingStartTimesReordersRecords() = runBlocking {
        val (wa, a) = session(bench, V(kg = 100.0, reps = 5))
        val (wb, b) = session(bench, V(kg = 110.0, reps = 5))
        val (wc, c) = session(bench, V(kg = 115.0, reps = 5))
        assertEquals(listOf<RecordType?>(null, W, W), prs(a + b + c))
        clock.advanceSeconds(100_000)
        val endC = dao.getWorkout(wc)!!.finishedAt!!
        // A moves to the end: B is now first (no record) and C (115) beats it.
        assertTrue(workouts.setWorkoutTimes(wa, endC + 1000, endC + 2000))
        assertEquals(listOf<RecordType?>(null, null, W), prs(a + b + c))
        val startB = dao.getWorkout(wb)!!.startedAt
        assertTrue(workouts.setWorkoutTimes(wa, startB - 5000, startB - 4000))
        assertEquals(listOf<RecordType?>(null, W, W), prs(a + b + c))
    }

    @Test
    fun historyShowsStoredRecordCounts() = runBlocking {
        val (wa, a) = session(bench, V(kg = 100.0, reps = 5))
        val (wb, b) = session(bench, V(kg = 110.0, reps = 5), V(kg = 115.0, reps = 5))
        val (wc, _) = session(bench, V(kg = 120.0, reps = 5))
        suspend fun counts() = workouts.finishedWorkouts.first().associate { it.id to it.prCount }
        assertEquals(mapOf(wa to 0, wb to 2, wc to 1), counts())
        workouts.setField(a[0], FieldType.WEIGHT, 112.0)
        assertEquals(mapOf(wa to 0, wb to 1, wc to 1), counts())
        workouts.deleteSet(b[1])
        assertEquals(mapOf(wa to 0, wb to 0, wc to 1), counts())
        workouts.deleteWorkout(wc)
        assertEquals(mapOf(wa to 0, wb to 0), counts())
    }

    @Test
    fun uncompletedRowsDiscardedAtFinishLeaveNoRecord() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench, 3)
        val ids = dao.getSetsOfCard(card).map { it.id }
        tick(ids[0], V(kg = 110.0, reps = 5))
        tick(ids[1], V(kg = 130.0, reps = 5))
        assertTrue(workouts.setDone(ids[1], false))
        workouts.setField(ids[2], FieldType.WEIGHT, 200.0)
        assertEquals(1, totalStored())
        workouts.finishWorkout(w)
        assertEquals(1, totalStored())
        assertEquals(listOf(ids[0]), dao.getSetsOfCard(card).map { it.id })
        assertEquals(listOf<RecordType?>(W), prs(listOf(ids[0])))
    }

    @Test
    fun changingColumnsRefreshesRecordsOfCalculatedValues() = runBlocking {
        val tread = exercises.create(
            "Treadmill", Category.CARDIO,
            listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED),
        )!!
        // Duration and speed are typed; distance is calculated.
        fun speedDur(s: Long, speed: Double, dur: Double) = runBlocking {
            workouts.setField(s, FieldType.DURATION, dur)
            workouts.setField(s, FieldType.SPEED, speed)
        }
        clock.advanceSeconds(3600)
        val w1 = workouts.startWorkout()
        val s1 = dao.getSetsOfCard(workouts.addExercise(w1, tread, 1)).single().id
        speedDur(s1, 3.0, 600.0)
        clock.advanceSeconds(10)
        assertTrue(workouts.setDone(s1, true))
        workouts.finishWorkout(w1)
        clock.advanceSeconds(3600)
        val w2 = workouts.startWorkout()
        val s2 = dao.getSetsOfCard(workouts.addExercise(w2, tread, 1)).single().id
        speedDur(s2, 3.5, 600.0)
        assertEquals(2100.0, dao.getSet(s2)!!.distanceM!!, 0.001)
        clock.advanceSeconds(10)
        assertTrue(workouts.setDone(s2, true))
        assertEquals(listOf<RecordType?>(DIST), prs(listOf(s2)))
        exercises.setColumns(tread, listOf(FieldType.DURATION, FieldType.SPEED))
        assertEquals(null, dao.getSet(s2)!!.distanceM)
        // The distance is gone, so the record it gave is gone; the speed still beats history.
        assertEquals(listOf<RecordType?>(SPEED), prs(listOf(s2)))
        exercises.setColumns(tread, listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED))
        assertEquals(2100.0, dao.getSet(s2)!!.distanceM!!, 0.001)
        assertEquals(listOf<RecordType?>(DIST), prs(listOf(s2)))
    }

    @Test
    fun backupImportRecomputesStoredRecords() = runBlocking {
        val (_, a) = session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 110.0, reps = 5))
        val (_, c) = session(bench, V(kg = 120.0, reps = 5))
        val backup = BackupRepository(db, clock)
        val out = ByteArrayOutputStream()
        backup.export(out)
        var text = out.toString("UTF-8")
        // Another value on the first record holder, none on the second, one on a set with none.
        text = text.replaceFirst("\"prType\":\"HEAVIEST_WEIGHT\"", "\"prType\":\"BEST_1RM\"")
        text = text.replaceFirst("\"prType\":\"HEAVIEST_WEIGHT\"", "\"prType\":null")
        text = text.replaceFirst("\"prType\":null", "\"prType\":\"MOST_REPS\"")
        val result = backup.import(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        assertTrue(result is ImportResult.Success)
        val expected = Records.assign(
            listOf(100.0, 110.0, 120.0).map { listOf(SetValues(weightKg = it, reps = 5)) },
        ).flatten()
        assertEquals(expected, prs(a + b + c))
        assertEquals(listOf<RecordType?>(null, W, W), prs(a + b + c))
    }

    @Test
    fun movingCardsRecomputesTies() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val c1 = workouts.addExercise(w, bench, 1)
        val c2 = workouts.addExercise(w, bench, 1)
        val s1 = dao.getSetsOfCard(c1).single().id
        val s2 = dao.getSetsOfCard(c2).single().id
        // Same completion time: card position decides.
        workouts.setField(s1, FieldType.WEIGHT, 110.0)
        workouts.setField(s1, FieldType.REPS, 5.0)
        workouts.setField(s2, FieldType.WEIGHT, 110.0)
        workouts.setField(s2, FieldType.REPS, 5.0)
        assertTrue(workouts.setDone(s1, true))
        assertTrue(workouts.setDone(s2, true))
        db.openHelper.writableDatabase.execSQL("UPDATE sets SET completedAt = 5000")
        workouts.setField(s1, FieldType.WEIGHT, 110.0)
        assertEquals(listOf<RecordType?>(W, null), prs(listOf(s1, s2)))
        workouts.moveExercise(w, 1, 0)
        assertEquals(listOf<RecordType?>(null, W), prs(listOf(s1, s2)))
    }

    @Test
    fun inclineAndRpeEditsDoNotChangeRecords() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val s = dao.getSetsOfCard(workouts.addExercise(w, bench, 1)).single().id
        tick(s, V(kg = 110.0, reps = 5))
        // A stale value would be fixed by a recompute; none must happen for these fields.
        dao.setPrType(s, null)
        workouts.setField(s, FieldType.RPE, 8.0)
        workouts.setField(s, FieldType.INCLINE, 2.0)
        assertEquals(listOf<RecordType?>(null), prs(listOf(s)))
        workouts.setField(s, FieldType.REPS, 5.0)
        assertEquals(listOf<RecordType?>(W), prs(listOf(s)))
    }

    @Test
    fun editingDistanceOrDurationMovesSpeedAndDistanceRecords() = runBlocking {
        session(run, V(dist = 1000.0, dur = 300.0))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val s = dao.getSetsOfCard(workouts.addExercise(w, run, 1)).single().id
        tick(s, V(dist = 800.0, dur = 400.0))
        assertEquals(listOf<RecordType?>(null), prs(listOf(s)))
        workouts.setField(s, FieldType.DURATION, 200.0)
        assertEquals(listOf<RecordType?>(SPEED), prs(listOf(s)))
        workouts.setField(s, FieldType.DISTANCE, 1500.0)
        assertEquals(listOf<RecordType?>(DIST), prs(listOf(s)))
        workouts.setField(s, FieldType.DISTANCE, 900.0)
        assertEquals(listOf<RecordType?>(SPEED), prs(listOf(s)))
        workouts.setField(s, FieldType.DURATION, 400.0)
        assertEquals(listOf<RecordType?>(null), prs(listOf(s)))
    }

    @Test
    fun finishingRecomputesWhenActiveWorkoutStartedBeforeAFinishedOne() = runBlocking {
        val (_, a) = session(bench, V(kg = 100.0, reps = 5))
        val (wb, b) = session(bench, V(kg = 110.0, reps = 5))
        clock.advanceSeconds(3600)
        val x = workouts.startWorkout()
        val startX = clock.now
        val sx = dao.getSetsOfCard(workouts.addExercise(x, bench, 1)).single().id
        tick(sx, V(kg = 105.0, reps = 5))
        // Active workouts count as last, so 105 does not beat 110.
        assertEquals(listOf<RecordType?>(null, W, null), prs(a + b + listOf(sx)))
        clock.advanceSeconds(3600)
        // Move B after the start of X (B must have ended by now).
        assertTrue(workouts.setWorkoutTimes(wb, startX + 1000, clock.now))
        assertEquals(listOf<RecordType?>(null, W, null), prs(a + b + listOf(sx)))
        workouts.finishWorkout(x)
        // Finished: A, X (105 beats 100), B (110 beats 105).
        assertEquals(listOf<RecordType?>(null, W, W), prs(a + listOf(sx) + b))
    }

    @Test
    fun sameExerciseOnTwoCardsInOneWorkout() = runBlocking {
        session(bench, V(kg = 100.0, reps = 5))
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val c1 = workouts.addExercise(w, bench, 1)
        val c2 = workouts.addExercise(w, bench, 1)
        val s1 = dao.getSetsOfCard(c1).single().id
        val s2 = dao.getSetsOfCard(c2).single().id
        tick(s2, V(kg = 120.0, reps = 5))
        tick(s1, V(kg = 110.0, reps = 5))
        assertEquals(listOf<RecordType?>(null, W), prs(listOf(s1, s2)))
        workouts.removeExercise(c2)
        assertEquals(listOf<RecordType?>(W), prs(listOf(s1)))
    }

    @Test
    fun tickingANewSetInAFinishedWorkout() = runBlocking {
        val (wa, a) = session(bench, V(kg = 100.0, reps = 5))
        val (_, b) = session(bench, V(kg = 110.0, reps = 5))
        assertEquals(listOf<RecordType?>(null, W), prs(a + b))
        val cardA = dao.getWorkoutExercises(wa).single().id
        val added = workouts.addSet(cardA)
        workouts.setField(added, FieldType.WEIGHT, 115.0)
        workouts.setField(added, FieldType.REPS, 5.0)
        clock.advanceSeconds(10)
        assertTrue(workouts.setDone(added, true))
        // A is the first workout: its sets hold no record, and B no longer beats 115.
        assertEquals(listOf<RecordType?>(null, null, null), prs(a + listOf(added) + b))
    }

    @Test
    fun tickOnLargeHistoryIsFast() = runBlocking {
        val others = listOf("Squat", "Deadlift", "Row").map {
            exercises.create(it, Category.LEGS, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        }
        var startedAt = 1_000_000_000_000L
        db.withTransaction {
            // 40 workouts of the target exercise, 20 sets each: 800 sets.
            // 960 workouts of the other exercises, 20 sets each: 19,200 sets.
            for (n in 0 until 1000) {
                val exercise = if (n % 25 == 0) bench else others[n % 3]
                startedAt += 3_600_000L
                val w = dao.insertWorkout(
                    WorkoutEntity(name = "W$n", startedAt = startedAt, finishedAt = startedAt + 1_800_000L),
                )
                val card = dao.insertWorkoutExercise(WorkoutExerciseEntity(workoutId = w, exerciseId = exercise, position = 0))
                for (s in 0 until 20) {
                    dao.insertSet(
                        SetEntity(
                            workoutExerciseId = card,
                            position = s,
                            done = true,
                            completedAt = startedAt + s * 1000L,
                            weightKg = 50.0 + (n % 50) + s,
                            reps = 5,
                        ),
                    )
                }
            }
        }
        val benchSets = db.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM sets s JOIN workout_exercises we ON we.id = s.workoutExerciseId WHERE we.exerciseId = $bench")
            .use { it.moveToFirst(); it.getInt(0) }
        assertEquals(800, benchSets)
        clock.now = startedAt + 10_000_000L
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench, 1)
        val id = dao.getSetsOfCard(card).single().id
        workouts.setField(id, FieldType.WEIGHT, 500.0)
        workouts.setField(id, FieldType.REPS, 5.0)
        val t0 = System.nanoTime()
        assertTrue(workouts.setDone(id, true))
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        Log.i("RecordsRepositoryTest", "tick on 20,000 sets / 800 for the exercise: $ms ms")
        println("tick on 20,000 sets / 800 for the exercise: $ms ms")
        assertEquals(listOf<RecordType?>(W), prs(listOf(id)))
        assertTrue("tick took $ms ms", ms < 300.0)
    }
}
