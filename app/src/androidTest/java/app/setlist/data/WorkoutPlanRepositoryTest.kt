package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.AutoCalc
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.FieldType.DISTANCE
import app.setlist.core.FieldType.DURATION
import app.setlist.core.FieldType.INCLINE
import app.setlist.core.FieldType.PACE
import app.setlist.core.FieldType.REPS
import app.setlist.core.FieldType.SPEED
import app.setlist.core.FieldType.WEIGHT
import app.setlist.core.SetValues
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.FinishResult
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
import app.setlist.data.model.WorkoutSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/** Starting a workout from a routine with planned values (PRD 4.3, 4.10): placeholders and ticks. */
@RunWith(AndroidJUnit4::class)
class WorkoutPlanRepositoryTest {
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var routines: RoutineRepository
    private var bench = 0L
    private var run = 0L

    private val speedBit = 1 shl SPEED.ordinal

    @Before
    fun setUp() = runBlocking {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock(1_000_000_000_000L)
        workouts = WorkoutRepository(db, clock) { ZoneId.of("UTC") }
        exercises = ExerciseRepository(db, clock)
        routines = RoutineRepository(db, clock)
        bench = exercises.create("Bench Press", Category.CHEST, listOf(WEIGHT, REPS))!!
        run = exercises.create("Treadmill", Category.CARDIO, listOf(DISTANCE, DURATION, SPEED, INCLINE))!!
    }

    @After
    fun tearDown() = db.close()

    private fun plan(values: SetValues) = RoutineSet(values = values)

    private fun lifts(weightKg: Double?, reps: Int?) = plan(SetValues(weightKg = weightKg, reps = reps))

    private suspend fun routineOf(exerciseId: Long, vararg sets: RoutineSet): Long =
        routines.create("R", listOf(RoutineEntry(exerciseId, sets.toList())))!!

    private suspend fun start(routineId: Long): Long = workouts.startFromRoutine(routineId)!!

    private suspend fun sets(workoutId: Long, card: Int = 0): List<WorkoutSet> =
        workouts.getWorkout(workoutId)!!.exercises[card].sets

    /** Logs and finishes a workout of [exerciseId] with the given rows, ticked. */
    private suspend fun logFinished(exerciseId: Long, vararg rows: SetValues): Long {
        clock.advanceSeconds(3600)
        val id = workouts.startWorkout("Earlier")
        workouts.addExercise(id, exerciseId, rows.size)
        val ids = sets(id).map { it.id }
        rows.forEachIndexed { i, v ->
            for (f in FieldType.entries) v[f]?.let { workouts.setField(ids[i], f, it) }
            assertTrue(workouts.setDone(ids[i], true))
        }
        workouts.finishWorkout(id)
        clock.advanceSeconds(3600)
        return id
    }

    private fun planColumns(workoutId: Long): List<List<Any?>> {
        val rows = ArrayList<List<Any?>>()
        db.openHelper.readableDatabase.query(
            "SELECT s.planWeightKg, s.planReps, s.planDistanceM, s.planDurationS, s.planSpeedMps, " +
                "s.planInclinePct, s.planRpe, s.planAutoMask FROM sets s " +
                "JOIN workout_exercises we ON we.id = s.workoutExerciseId " +
                "WHERE we.workoutId = $workoutId ORDER BY we.position, s.position",
        ).use { c ->
            while (c.moveToNext()) {
                rows.add((0 until c.columnCount).map { i ->
                    when {
                        c.isNull(i) -> null
                        c.getType(i) == android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        else -> c.getLong(i)
                    }
                })
            }
        }
        return rows
    }

    @Test
    fun planIsCopiedToEveryRowAndRowsStayEmptyAndUnticked() = runBlocking {
        val id = start(routineOf(bench, lifts(60.0, 8), lifts(70.0, 6)))
        val rows = sets(id)
        assertEquals(2, rows.size)
        rows.forEach {
            assertFalse(it.done)
            assertTrue(it.values.isEmpty)
        }
        assertEquals(SetValues(weightKg = 60.0, reps = 8), rows[0].placeholder)
        assertEquals(SetValues(weightKg = 70.0, reps = 6), rows[1].placeholder)
        assertEquals(listOf<Any?>(60.0, 8L, null, null, null, null, null, 0L), planColumns(id)[0])

        // A second repository on the same database (a restart) sees the same plan.
        val other = WorkoutRepository(db, clock) { ZoneId.of("UTC") }
        assertEquals(rows.map { it.placeholder }, other.getWorkout(id)!!.exercises[0].sets.map { it.placeholder })
    }

    @Test
    fun routineExerciseWithNoPlanGetsOneEmptyRowWithNoPlaceholder() = runBlocking {
        val id = start(routineOf(bench, plan(SetValues.EMPTY)))
        val rows = sets(id)
        assertEquals(1, rows.size)
        assertNull(rows[0].placeholder)
    }

    @Test
    fun planBeatsLastTimePerField() = runBlocking {
        logFinished(bench, SetValues(weightKg = 50.0, reps = 5), SetValues(weightKg = 55.0, reps = 5))
        val id = start(routineOf(bench, lifts(60.0, null), lifts(null, null)))
        val rows = sets(id)
        assertEquals(SetValues(weightKg = 60.0, reps = 5), rows[0].placeholder)
        // No plan for this row: last time as before.
        assertEquals(SetValues(weightKg = 55.0, reps = 5), rows[1].placeholder)
    }

    @Test
    fun onePlannedOfTheThreeKeepsLastTimesOthersOut() = runBlocking {
        logFinished(run, SetValues(distanceM = 5000.0, durationS = 1500.0, inclinePct = 1.0))
        val id = start(routineOf(run, plan(SetValues(distanceM = 1000.0))))
        assertEquals(SetValues(distanceM = 1000.0, inclinePct = 1.0), sets(id)[0].placeholder)
    }

    @Test
    fun noneOfTheThreePlannedTakesAllFromLastTime() = runBlocking {
        logFinished(run, SetValues(distanceM = 5000.0, durationS = 1500.0))
        val id = start(routineOf(run, plan(SetValues(inclinePct = 2.0))))
        val p = sets(id)[0].placeholder!!
        assertEquals(5000.0, p.distanceM!!, 1e-9)
        assertEquals(1500.0, p.durationS!!, 1e-9)
        assertEquals(5000.0 / 1500.0, p.speedMps!!, 1e-9)
        assertEquals(2.0, p.inclinePct!!, 1e-9)
    }

    @Test
    fun plannedDistanceAndDurationShowTwelveKmhAndTicksLogThem() = runBlocking {
        logFinished(run, SetValues(speedMps = 9.0))
        val id = start(routineOf(run, plan(SetValues(distanceM = 1000.0, durationS = 300.0))))
        val row = sets(id)[0]
        assertEquals(1000.0, row.placeholder!!.distanceM!!, 1e-9)
        assertEquals(300.0, row.placeholder!!.durationS!!, 1e-9)
        assertEquals(12.0 / 3.6, row.placeholder!!.speedMps!!, 1e-9)

        assertTrue(workouts.setDone(row.id, true))
        val ticked = sets(id)[0]
        assertTrue(ticked.done)
        assertEquals(1000.0, ticked.values.distanceM!!, 1e-9)
        assertEquals(300.0, ticked.values.durationS!!, 1e-9)
        assertEquals(12.0 / 3.6, ticked.values.speedMps!!, 1e-9)
        assertTrue(AutoCalc.isAuto(ticked.autoMask, SPEED))
        assertFalse(AutoCalc.isAuto(ticked.autoMask, DISTANCE))
        assertEquals(speedBit, ticked.autoMask)
    }

    @Test
    fun plannedSpeedAndDurationShowFortyHundredthsOfAKilometre() = runBlocking {
        val id = start(routineOf(run, plan(SetValues(speedMps = 12.0 / 3.6, durationS = 120.0))))
        val p = sets(id)[0].placeholder!!
        assertEquals(400.0, p.distanceM!!, 1e-6)
        assertTrue(workouts.setDone(sets(id)[0].id, true))
        val ticked = sets(id)[0]
        assertEquals(400.0, ticked.values.distanceM!!, 1e-6)
        assertTrue(AutoCalc.isAuto(ticked.autoMask, DISTANCE))
    }

    @Test
    fun tickAfterTypingOneFieldKeepsItAndFillsTheRest() = runBlocking {
        val id = start(routineOf(bench, lifts(60.0, 8)))
        val row = sets(id)[0]
        workouts.setField(row.id, WEIGHT, 65.0)
        assertTrue(workouts.setDone(row.id, true))
        assertEquals(SetValues(weightKg = 65.0, reps = 8), sets(id)[0].values)
    }

    @Test
    fun typedDistanceWinsOverPlannedTrio() = runBlocking {
        val id = start(routineOf(run, plan(SetValues(distanceM = 1000.0, durationS = 300.0))))
        val row = sets(id)[0]
        workouts.setField(row.id, DISTANCE, 2000.0)
        assertTrue(workouts.setDone(row.id, true))
        val v = sets(id)[0].values
        assertEquals(2000.0, v.distanceM!!, 1e-9)
        assertEquals(300.0, v.durationS!!, 1e-9)
        assertEquals(2000.0 / 300.0, v.speedMps!!, 1e-9)
    }

    @Test
    fun aRowWithNoValuesNoPlanAndNoLastTimeCannotBeTicked() = runBlocking {
        val id = start(routineOf(bench, plan(SetValues.EMPTY)))
        val row = sets(id)[0]
        assertFalse(workouts.setDone(row.id, true))
        assertFalse(sets(id)[0].done)
    }

    @Test
    fun aSetAddedDuringTheWorkoutFollowsLastTime() = runBlocking {
        logFinished(bench, SetValues(weightKg = 50.0, reps = 5), SetValues(weightKg = 55.0, reps = 4))
        val id = start(routineOf(bench, lifts(60.0, 8)))
        workouts.addSet(workouts.getWorkout(id)!!.exercises[0].id)
        val rows = sets(id)
        assertEquals(SetValues(weightKg = 60.0, reps = 8), rows[0].placeholder)
        assertEquals(SetValues(weightKg = 55.0, reps = 4), rows[1].placeholder)
        assertTrue(workouts.setDone(rows[1].id, true))
        assertEquals(SetValues(weightKg = 55.0, reps = 4), sets(id)[1].values)
    }

    @Test
    fun editingTheRoutineAfterTheStartChangesNothing() = runBlocking {
        val rid = routineOf(bench, lifts(60.0, 8))
        val id = start(rid)
        val before = sets(id).map { it.placeholder }
        routines.update(rid, "R2", listOf(RoutineEntry(bench, listOf(lifts(99.0, 1), lifts(98.0, 2)))))
        assertEquals(before, sets(id).map { it.placeholder })
        assertEquals(1, sets(id).size)
        assertTrue(workouts.setDone(sets(id)[0].id, true))
        assertEquals(SetValues(weightKg = 60.0, reps = 8), sets(id)[0].values)
    }

    @Test
    fun deletingTheRoutineAfterTheStartChangesNothing() = runBlocking {
        val rid = routineOf(bench, lifts(60.0, 8))
        val id = start(rid)
        routines.delete(rid)
        val other = WorkoutRepository(db, clock) { ZoneId.of("UTC") }
        val row = other.getWorkout(id)!!.exercises[0].sets[0]
        assertEquals(SetValues(weightKg = 60.0, reps = 8), row.placeholder)
        assertTrue(other.setDone(row.id, true))
        assertEquals(SetValues(weightKg = 60.0, reps = 8), other.getWorkout(id)!!.exercises[0].sets[0].values)
    }

    @Test
    fun removingAColumnHidesItsPlanAndAddingItBackShowsItAgain() = runBlocking {
        val rid2 = routineOf(bench, lifts(61.0, 9))
        val id = start(routineOf(bench, lifts(60.0, 8)))
        exercises.setColumns(bench, listOf(REPS))
        var row = sets(id)[0]
        assertEquals(SetValues(reps = 8), row.placeholder)
        assertTrue(workouts.setDone(row.id, true))
        assertNull(sets(id)[0].values.weightKg)
        assertEquals(8, sets(id)[0].values.reps)

        // A second workout: the column comes back before ticking.
        workouts.finishWorkout(id)
        val id2 = start(rid2)
        exercises.setColumns(bench, listOf(REPS))
        assertEquals(SetValues(reps = 9), sets(id2)[0].placeholder)
        exercises.setColumns(bench, listOf(WEIGHT, REPS))
        row = sets(id2)[0]
        assertEquals(SetValues(weightKg = 61.0, reps = 9), row.placeholder)
        assertTrue(workouts.setDone(row.id, true))
        assertEquals(SetValues(weightKg = 61.0, reps = 9), sets(id2)[0].values)
    }

    @Test
    fun aPaceColumnShowsAPlannedSpeed() = runBlocking {
        val pace = exercises.create("Jog", Category.CARDIO, listOf(DISTANCE, PACE))!!
        val id = start(routineOf(pace, plan(SetValues(speedMps = 3.0))))
        assertEquals(3.0, sets(id)[0].placeholder!!.speedMps!!, 1e-9)
        assertTrue(workouts.setDone(sets(id)[0].id, true))
        assertEquals(3.0, sets(id)[0].values.speedMps!!, 1e-9)
    }

    @Test
    fun finishingDiscardsUntickedPlannedRowsAndPlansNeverReachHistoryOrRecords() = runBlocking {
        val id = start(routineOf(bench, lifts(60.0, 8), lifts(100.0, 10)))
        assertTrue(workouts.setDone(sets(id)[0].id, true))
        val result = workouts.finishWorkout(id)
        assertEquals(FinishResult.Finished(id, 1), result)

        val detail = workouts.getWorkout(id)!!
        assertEquals(1, detail.exercises[0].sets.size)
        assertEquals(SetValues(weightKg = 60.0, reps = 8), detail.exercises[0].sets[0].values)
        assertNull(detail.exercises[0].sets[0].placeholder)
        assertEquals(1, workouts.finishedWorkouts.first().size)

        val history = ProgressRepository(db, clock) { ZoneId.of("UTC") }.exerciseHistory(bench).first()!!
        assertEquals(listOf(listOf(SetValues(weightKg = 60.0, reps = 8))), history.points.map { it.sets })

        // Only the one ticked set can hold a record; the unticked plan never does.
        val prTypes = db.openHelper.readableDatabase.query("SELECT prType FROM sets WHERE prType IS NOT NULL")
            .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
        assertTrue(prTypes.size <= 1)
        val count = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM sets").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(1, count)
    }

    @Test
    fun anUntickedPlanDoesNotMakeALoggedExerciseOrWorkout() = runBlocking {
        val id = start(routineOf(bench, lifts(60.0, 8)))
        assertEquals(FinishResult.NoCompletedSets, workouts.finishWorkout(id))
        assertTrue(workouts.finishedWorkouts.first().isEmpty())
        val history = ProgressRepository(db, clock) { ZoneId.of("UTC") }.exerciseHistory(bench).first()
        assertTrue(history == null || history.points.isEmpty())
    }

    @Test
    fun repeatWorkoutAndAnEmptyWorkoutHaveNoPlan() = runBlocking {
        val rid = routineOf(bench, lifts(60.0, 8))
        val id = start(rid)
        assertTrue(workouts.setDone(sets(id)[0].id, true))
        workouts.finishWorkout(id)

        val repeated = workouts.repeatWorkout(id)!!
        assertEquals(listOf<Any?>(null, null, null, null, null, null, null, 0L), planColumns(repeated)[0])
        // The only placeholder is last time's.
        assertEquals(SetValues(weightKg = 60.0, reps = 8), sets(repeated)[0].placeholder)
        workouts.deleteWorkout(repeated)

        val empty = workouts.startWorkout()
        workouts.addExercise(empty, bench)
        assertEquals(listOf<Any?>(null, null, null, null, null, null, null, 0L), planColumns(empty)[0])
        assertEquals(SetValues(weightKg = 60.0, reps = 8), sets(empty)[0].placeholder)
        assertNotNull(workouts.getActiveWorkout())
    }

    @Test
    fun planOfAFinishedWorkoutIsNotAPlaceholderWhenEditedFromHistory() = runBlocking {
        val id = start(routineOf(bench, lifts(60.0, 8), lifts(70.0, 6)))
        assertTrue(workouts.setDone(sets(id)[0].id, true))
        workouts.finishWorkout(id)
        workouts.addSet(workouts.getWorkout(id)!!.exercises[0].id)
        val added = sets(id)[1]
        assertNull(added.placeholder)
        assertFalse(workouts.setDone(added.id, true))
    }
}
