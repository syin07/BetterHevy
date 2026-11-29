package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.FieldType.DISTANCE
import app.setlist.core.FieldType.DURATION
import app.setlist.core.FieldType.INCLINE
import app.setlist.core.FieldType.PACE
import app.setlist.core.FieldType.REPS
import app.setlist.core.FieldType.RPE
import app.setlist.core.FieldType.SPEED
import app.setlist.core.FieldType.WEIGHT
import app.setlist.core.SetValues
import app.setlist.data.db.SetEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/** Planned values in routines (PRD 4.10): what a routine stores for each set and gives back. */
@RunWith(AndroidJUnit4::class)
class RoutinePlanRepositoryTest {
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var routines: RoutineRepository
    private var bench = 0L
    private var run = 0L
    private var plank = 0L

    private val speedBit = 1 shl SPEED.ordinal
    private val distanceBit = 1 shl DISTANCE.ordinal

    @Before
    fun setUp() = runBlocking {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock(1_000_000_000_000L)
        workouts = WorkoutRepository(db, clock) { ZoneId.of("UTC") }
        exercises = ExerciseRepository(db, clock)
        routines = RoutineRepository(db, clock)
        bench = exercises.create("Bench Press", Category.CHEST, listOf(WEIGHT, REPS))!!
        run = exercises.create("Treadmill", Category.CARDIO, listOf(DISTANCE, DURATION, SPEED))!!
        plank = exercises.create("Plank", Category.CORE, listOf(DURATION))!!
    }

    @After
    fun tearDown() = db.close()

    private fun planned(values: SetValues, autoMask: Int = 0) = RoutineSet(values = values, autoMask = autoMask)

    private fun lifts(weightKg: Double?, reps: Int?) = planned(SetValues(weightKg = weightKg, reps = reps))

    /** The stored rows of a routine as (exerciseId, position, values, autoMask), in order. */
    private fun storedSets(routineId: Long): List<List<Any?>> {
        val rows = ArrayList<List<Any?>>()
        db.openHelper.readableDatabase.query(
            "SELECT re.exerciseId, s.position, s.weightKg, s.reps, s.distanceM, s.durationS, s.speedMps, " +
                "s.inclinePct, s.rpe, s.autoMask FROM routine_sets s " +
                "JOIN routine_exercises re ON re.id = s.routineExerciseId " +
                "WHERE re.routineId = $routineId ORDER BY re.position, s.position",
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

    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun plannedValuesAreStoredAndReadBack() = runBlocking {
        val id = routines.create(
            "Mixed",
            listOf(
                RoutineEntry(bench, listOf(lifts(60.0, 8), lifts(62.5, 6), lifts(null, null))),
                RoutineEntry(run, listOf(planned(SetValues(distanceM = 1000.0, durationS = 300.0, speedMps = 1000.0 / 300.0), speedBit))),
                RoutineEntry(plank, listOf(planned(SetValues(durationS = 90.0)))),
            ),
        )!!
        val r = routines.get(id)!!
        assertEquals(listOf(3, 1, 1), r.exercises.map { it.setCount })
        assertEquals(
            listOf(SetValues(weightKg = 60.0, reps = 8), SetValues(weightKg = 62.5, reps = 6), SetValues.EMPTY),
            r.exercises[0].sets.map { it.values },
        )
        val interval = r.exercises[1].sets.single()
        assertEquals(1000.0, interval.values.distanceM!!, 0.0)
        assertEquals(300.0, interval.values.durationS!!, 0.0)
        assertEquals(12.0, interval.values.speedMps!! * 3.6, 1e-9)
        assertEquals(speedBit, interval.autoMask)
        assertEquals(SetValues(durationS = 90.0), r.exercises[2].sets.single().values)
        // Stored sets have ids; the flow gives the same routine.
        assertTrue(r.exercises.all { e -> e.sets.all { it.id > 0 } })
        assertEquals(r, routines.routines.first().single())
    }

    @Test
    fun everyFieldCanBePlanned() = runBlocking {
        val all = exercises.create("All", Category.OTHER, listOf(WEIGHT, REPS, DISTANCE, INCLINE, RPE))!!
        val values = SetValues(weightKg = 20.0, reps = 12, distanceM = 400.0, inclinePct = 2.5, rpe = 7.5)
        val id = routines.create("R", listOf(RoutineEntry(all, listOf(planned(values)))))!!
        assertEquals(values, routines.get(id)!!.exercises.single().sets.single().values)
    }

    @Test
    fun aPaceColumnShowsThePlannedSpeed() = runBlocking {
        val paced = exercises.create("Paced", Category.CARDIO, listOf(DISTANCE, PACE))!!
        val id = routines.create("R", listOf(RoutineEntry(paced, listOf(planned(SetValues(speedMps = 3.0))))))!!
        assertEquals(SetValues(speedMps = 3.0), routines.get(id)!!.exercises.single().sets.single().values)
    }

    @Test
    fun twoPlannedValuesGiveTheThirdAsCalculated() = runBlocking {
        // 12 km/h for 2:00 is 0.40 km (PRD 4.5).
        val id = routines.create(
            "R",
            listOf(RoutineEntry(run, listOf(planned(SetValues(speedMps = 12.0 / 3.6, durationS = 120.0))))),
        )!!
        val set = routines.get(id)!!.exercises.single().sets.single()
        assertEquals(400.0, set.values.distanceM!!, 1e-9)
        assertEquals(distanceBit, set.autoMask)
    }

    @Test
    fun anExerciseHasOneToTwentySets() = runBlocking {
        val id = routines.create(
            "R",
            listOf(
                RoutineEntry(bench, emptyList()),
                RoutineEntry(bench, List(25) { lifts(it.toDouble(), 5) }),
                RoutineEntry(bench, 0),
                RoutineEntry(bench, 99),
            ),
        )!!
        val r = routines.get(id)!!
        assertEquals(listOf(1, 20, 1, 20), r.exercises.map { it.setCount })
        assertEquals(SetValues.EMPTY, r.exercises[0].sets.single().values)
        // The first twenty are the ones kept, in order.
        assertEquals((0 until 20).map { it.toDouble() }, r.exercises[1].sets.map { it.values.weightKg })
        assertEquals(Routine.MAX_SETS, 20)
        assertEquals(Routine.MIN_SETS, 1)
    }

    @Test
    fun valuesThatAreNotUsableNumbersAreNotStored() = runBlocking {
        val id = routines.create(
            "R",
            listOf(RoutineEntry(bench, listOf(lifts(Double.NaN, -3), lifts(-1.0, 5), lifts(Double.POSITIVE_INFINITY, 0)))),
        )!!
        assertEquals(
            listOf(SetValues.EMPTY, SetValues(reps = 5), SetValues(reps = 0)),
            routines.get(id)!!.exercises.single().sets.map { it.values },
        )
    }

    @Test
    fun aRemovedColumnsPlannedValuesAreKeptUnseenAndComeBack() = runBlocking {
        val id = routines.create("R", listOf(RoutineEntry(bench, listOf(lifts(60.0, 8), lifts(65.0, 6)))))!!
        exercises.setColumns(bench, listOf(REPS))
        val hidden = routines.get(id)!!.exercises.single()
        assertEquals(listOf(REPS), hidden.columns)
        assertEquals(listOf(SetValues(reps = 8), SetValues(reps = 6)), hidden.sets.map { it.values })
        assertEquals(hidden, routines.routines.first().single().exercises.single())
        // Still in storage.
        assertEquals(listOf(60.0, 65.0), storedSets(id).map { it[2] })
        exercises.setColumns(bench, listOf(REPS, WEIGHT))
        assertEquals(
            listOf(SetValues(weightKg = 60.0, reps = 8), SetValues(weightKg = 65.0, reps = 6)),
            routines.get(id)!!.exercises.single().sets.map { it.values },
        )
    }

    @Test
    fun aValueCalculatedFromARemovedColumnIsNotShown() = runBlocking {
        val id = routines.create(
            "R",
            listOf(RoutineEntry(run, listOf(planned(SetValues(distanceM = 1000.0, durationS = 300.0))))),
        )!!
        assertEquals(speedBit, routines.get(id)!!.exercises.single().sets.single().autoMask)
        exercises.setColumns(run, listOf(DISTANCE, SPEED))
        val set = routines.get(id)!!.exercises.single().sets.single()
        assertEquals(SetValues(distanceM = 1000.0), set.values)
        assertEquals(0, set.autoMask)
        exercises.setColumns(run, listOf(DISTANCE, DURATION, SPEED))
        val back = routines.get(id)!!.exercises.single().sets.single()
        assertEquals(300.0, back.values.durationS!!, 0.0)
        assertEquals(12.0, back.values.speedMps!! * 3.6, 1e-9)
        assertEquals(speedBit, back.autoMask)
    }

    @Test
    fun savingAnEditedRoutineKeepsTheValuesOfRemovedColumns() = runBlocking {
        val id = routines.create(
            "R",
            listOf(
                RoutineEntry(bench, listOf(lifts(60.0, 8), lifts(65.0, 6), lifts(70.0, 4))),
                RoutineEntry(plank, listOf(planned(SetValues(durationS = 60.0)))),
            ),
        )!!
        exercises.setColumns(bench, listOf(REPS))
        val read = routines.get(id)!!
        val benchSets = read.exercises[0].sets
        // As the editor would: change a value, drop the middle row, add a new row, reorder the exercises.
        val edited = listOf(
            RoutineEntry(plank, read.exercises[1].sets),
            RoutineEntry(
                bench,
                listOf(benchSets[0].copy(values = SetValues(reps = 10)), benchSets[2], RoutineSet(values = SetValues(reps = 3))),
            ),
        )
        assertTrue(routines.update(id, "R", edited))
        assertEquals(
            listOf(SetValues(reps = 10), SetValues(reps = 4), SetValues(reps = 3)),
            routines.get(id)!!.exercises[1].sets.map { it.values },
        )
        exercises.setColumns(bench, listOf(WEIGHT, REPS))
        val after = routines.get(id)!!
        assertEquals(listOf(plank, bench), after.exercises.map { it.exerciseId })
        assertEquals(
            listOf(SetValues(weightKg = 60.0, reps = 10), SetValues(weightKg = 70.0, reps = 4), SetValues(reps = 3)),
            after.exercises[1].sets.map { it.values },
        )
        assertEquals(SetValues(durationS = 60.0), after.exercises[0].sets.single().values)
        // The old rows are gone: one row per set, no leftovers.
        assertEquals(4, count("routine_sets"))
    }

    @Test
    fun savingReplacesTheValuesOfShownColumnsEvenWithNothing() = runBlocking {
        val id = routines.create("R", listOf(RoutineEntry(bench, listOf(lifts(60.0, 8)))))!!
        val set = routines.get(id)!!.exercises.single().sets.single()
        assertTrue(routines.update(id, "R", listOf(RoutineEntry(bench, listOf(set.copy(values = SetValues(reps = 5)))))))
        assertEquals(SetValues(reps = 5), routines.get(id)!!.exercises.single().sets.single().values)
        assertNull(storedSets(id).single()[2])
    }

    @Test
    fun aSetIdOfAnotherExerciseOrRoutineCarriesNothingOver() = runBlocking {
        val squat = exercises.create("Squat", Category.LEGS, listOf(WEIGHT, REPS))!!
        val a = routines.create("A", listOf(RoutineEntry(bench, listOf(lifts(60.0, 8))), RoutineEntry(squat, listOf(lifts(100.0, 5)))))!!
        val b = routines.create("B", listOf(RoutineEntry(bench, listOf(lifts(40.0, 12)))))!!
        exercises.setColumns(bench, listOf(REPS))
        exercises.setColumns(squat, listOf(REPS))
        val ra = routines.get(a)!!
        val benchSetOfA = ra.exercises[0].sets.single()
        val squatSetOfA = ra.exercises[1].sets.single()
        // B is saved with a set id that belongs to A; A's bench is saved with its squat set's id.
        assertTrue(routines.update(b, "B", listOf(RoutineEntry(bench, listOf(benchSetOfA)))))
        assertTrue(routines.update(a, "A", listOf(RoutineEntry(bench, listOf(squatSetOfA)))))
        exercises.setColumns(bench, listOf(WEIGHT, REPS))
        assertEquals(SetValues(reps = 8), routines.get(b)!!.exercises.single().sets.single().values)
        assertEquals(SetValues(reps = 5), routines.get(a)!!.exercises.single().sets.single().values)
    }

    @Test
    fun duplicateCopiesPlannedValuesIncludingThoseOfRemovedColumns() = runBlocking {
        val id = routines.create(
            "Plan",
            listOf(
                RoutineEntry(bench, listOf(lifts(60.0, 8), lifts(null, 6))),
                RoutineEntry(run, listOf(planned(SetValues(distanceM = 1000.0, durationS = 300.0)))),
            ),
        )!!
        exercises.setColumns(bench, listOf(REPS))
        val copyId = routines.duplicate(id)!!
        assertEquals(storedSets(id), storedSets(copyId))
        val source = routines.get(id)!!
        val copy = routines.get(copyId)!!
        assertEquals("Plan copy", copy.name)
        assertEquals(
            source.exercises.map { e -> e.sets.map { it.values to it.autoMask } },
            copy.exercises.map { e -> e.sets.map { it.values to it.autoMask } },
        )
        // Independent rows.
        assertTrue(source.exercises.flatMap { e -> e.sets.map { it.id } }.intersect(copy.exercises.flatMap { e -> e.sets.map { it.id } }.toSet()).isEmpty())
        routines.delete(id)
        exercises.setColumns(bench, listOf(WEIGHT, REPS))
        assertEquals(
            listOf(SetValues(weightKg = 60.0, reps = 8), SetValues(reps = 6)),
            routines.get(copyId)!!.exercises[0].sets.map { it.values },
        )
    }

    @Test
    fun saveAsRoutineLeavesEveryPlannedValueEmpty() = runBlocking {
        val w = workouts.startWorkout("Upper")
        val card = workouts.addExercise(w, bench, emptySets = 0)
        repeat(3) { i ->
            db.workoutDao().insertSet(
                SetEntity(workoutExerciseId = card, position = i, done = true, weightKg = 80.0, reps = 5, planWeightKg = 75.0, planReps = 6),
            )
        }
        clock.advanceSeconds(600)
        workouts.finishWorkout(w)
        val id = routines.createFromWorkout(w)!!
        val r = routines.get(id)!!
        assertEquals(listOf(3), r.exercises.map { it.setCount })
        assertTrue(r.exercises.single().sets.all { it.values.isEmpty && it.autoMask == 0 })
        assertTrue(storedSets(id).all { row -> row.subList(2, 9).all { it == null } })
    }

    @Test
    fun deletingARoutineOrAnExerciseRemovesTheSets() = runBlocking {
        val solo = exercises.create("Solo", Category.OTHER, listOf(REPS))!!
        val a = routines.create("A", listOf(RoutineEntry(bench, 3), RoutineEntry(solo, 2)))!!
        val b = routines.create("B", listOf(RoutineEntry(run, 4)))!!
        assertEquals(9, count("routine_sets"))
        assertTrue(exercises.delete(solo))
        assertEquals(7, count("routine_sets"))
        routines.delete(a)
        assertEquals(4, count("routine_sets"))
        assertTrue(routines.update(b, "B", emptyList()))
        assertEquals(0, count("routine_sets"))
        assertEquals(0, count("routine_exercises"))
    }

    @Test
    fun startingARoutineStillGivesItsSetRows() = runBlocking {
        val id = routines.create("R", listOf(RoutineEntry(bench, listOf(lifts(60.0, 8), lifts(60.0, 8))), RoutineEntry(plank, 1)))!!
        val w = workouts.startFromRoutine(id)!!
        val d = workouts.getWorkout(w)!!
        assertEquals(listOf(2, 1), d.exercises.map { it.sets.size })
        assertTrue(d.exercises.all { c -> c.sets.all { !it.done && it.values.isEmpty } })
    }

    /** The storage a workout row has for the plan it was started with (the behavior comes with it). */
    @Test
    fun aWorkoutSetKeepsItsPlanThroughEveryWrite() = runBlocking {
        val dao = db.workoutDao()
        val w = workouts.startWorkout("W")
        val card = workouts.addExercise(w, run, emptySets = 0)
        val setId = dao.insertSet(
            SetEntity(
                workoutExerciseId = card, position = 0,
                planWeightKg = 1.5, planReps = 7, planDistanceM = 1000.0, planDurationS = 300.0,
                planSpeedMps = 1000.0 / 300.0, planInclinePct = 2.0, planRpe = 6.5, planAutoMask = speedBit,
            ),
        )
        fun plan(s: SetEntity) = listOf(
            s.planWeightKg, s.planReps, s.planDistanceM, s.planDurationS, s.planSpeedMps, s.planInclinePct, s.planRpe, s.planAutoMask,
        )
        val before = plan(dao.getSet(setId)!!)
        assertEquals(listOf(1.5, 7, 1000.0, 300.0, 1000.0 / 300.0, 2.0, 6.5, speedBit), before)
        // A plan is not a logged value.
        assertTrue(workouts.getWorkout(w)!!.exercises.single().sets.single().values.isEmpty)
        workouts.setField(setId, DISTANCE, 2000.0)
        workouts.setField(setId, DURATION, 600.0)
        workouts.setField(setId, FieldType.WEIGHT, 3.0)
        assertTrue(workouts.setDone(setId, true))
        exercises.setColumns(run, listOf(DISTANCE, DURATION))
        workouts.setDone(setId, false)
        workouts.setDone(setId, true)
        clock.advanceSeconds(60)
        workouts.finishWorkout(w)
        val after = dao.getSet(setId)!!
        assertEquals(before, plan(after))
        assertEquals(2000.0, after.distanceM!!, 0.0)
        // A row added in the usual way has no plan.
        val other = workouts.startWorkout("Next")
        val plain = dao.getSet(dao.getSetsOfCard(workouts.addExercise(other, bench)).single().id)!!
        assertEquals(listOf(null, null, null, null, null, null, null, 0), plan(plain))
    }

    // ---- Hidden values carried by the saved entry (SAN-199) ----

    @Test
    fun updateStoresAHiddenValueTheEntryCarriesInPlaceOfTheStoredOne() = runBlocking {
        val id = routines.create("R", listOf(RoutineEntry(bench, listOf(lifts(60.0, 8), lifts(65.0, 6)))))!!
        exercises.setColumns(bench, listOf(REPS))
        val sets = routines.get(id)!!.exercises.single().sets
        // Set 1 carries a weight typed before its column was removed; set 2 carries none.
        val carried = sets[0].copy(values = SetValues(weightKg = 99.0, reps = 8))
        assertTrue(routines.update(id, "R", listOf(RoutineEntry(bench, listOf(carried, sets[1])))))
        assertEquals(listOf(99.0, 65.0), storedSets(id).map { it[2] })
        exercises.setColumns(bench, listOf(WEIGHT, REPS))
        assertEquals(
            listOf(SetValues(weightKg = 99.0, reps = 8), SetValues(weightKg = 65.0, reps = 6)),
            routines.get(id)!!.exercises.single().sets.map { it.values },
        )
    }

    @Test
    fun anEntryWithoutAHiddenValueKeepsTheStoredRowsOne() = runBlocking {
        val id = routines.create("R", listOf(RoutineEntry(bench, listOf(lifts(60.0, 8)))))!!
        exercises.setColumns(bench, listOf(REPS))
        val set = routines.get(id)!!.exercises.single().sets.single()
        assertTrue(routines.update(id, "R", listOf(RoutineEntry(bench, listOf(set.copy(values = SetValues(reps = 5)))))))
        assertEquals(60.0, storedSets(id).single()[2])
    }

    @Test
    fun createStoresTheHiddenValuesOfANewSet() = runBlocking {
        val id = routines.create(
            "R",
            listOf(RoutineEntry(bench, listOf(lifts(60.0, 8)))),
        )!!
        exercises.setColumns(bench, listOf(REPS))
        val fresh = routines.create("N", listOf(RoutineEntry(bench, listOf(lifts(70.0, 5)))))!!
        assertEquals(70.0, storedSets(fresh).single()[2])
        assertEquals(60.0, storedSets(id).single()[2])
        // A new set added to an existing routine (id 0) stores its carried hidden value too.
        val set = routines.get(id)!!.exercises.single().sets.single()
        assertTrue(routines.update(id, "R", listOf(RoutineEntry(bench, listOf(set, lifts(80.0, 3))))))
        assertEquals(listOf(60.0, 80.0), storedSets(id).map { it[2] })
    }

    @Test
    fun aHiddenCalculatedValueKeepsItsMarkWhenCarried() = runBlocking {
        val id = routines.create(
            "R",
            listOf(RoutineEntry(run, listOf(planned(SetValues(distanceM = 1000.0, durationS = 300.0))))),
        )!!
        exercises.setColumns(run, listOf(DISTANCE, DURATION))
        val set = routines.get(id)!!.exercises.single().sets.single()
        val carried = set.copy(
            values = set.values.copy(speedMps = 1000.0 / 300.0), autoMask = set.autoMask or speedBit,
        )
        assertTrue(routines.update(id, "R", listOf(RoutineEntry(run, listOf(carried)))))
        val row = storedSets(id).single()
        assertEquals(1000.0 / 300.0, row[6] as Double, 1e-9)
        assertEquals(speedBit.toLong(), row[9])
    }

    @Test
    fun aCarriedSpeedIsAShownValueWhenAPaceColumnIsThere() = runBlocking {
        val paced = exercises.create("Paced", Category.CARDIO, listOf(DISTANCE, PACE))!!
        val id = routines.create("R", listOf(RoutineEntry(paced, listOf(planned(SetValues(speedMps = 3.0))))))!!
        val set = routines.get(id)!!.exercises.single().sets.single()
        // The entry's speed replaces the stored one: Pace shows the speed, so it is not hidden.
        assertTrue(routines.update(id, "R", listOf(RoutineEntry(paced, listOf(set.copy(values = SetValues(speedMps = 4.0)))))))
        assertEquals(4.0, storedSets(id).single()[6] as Double, 1e-9)
        // And clearing it in the editor clears it: nothing is kept from the stored row.
        val again = routines.get(id)!!.exercises.single().sets.single()
        assertTrue(routines.update(id, "R", listOf(RoutineEntry(paced, listOf(again.copy(values = SetValues.EMPTY))))))
        assertNull(storedSets(id).single()[6])
    }
}
