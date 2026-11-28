package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.BuiltInExercises
import app.setlist.core.Category
import app.setlist.core.DistanceUnit
import app.setlist.core.FieldType
import app.setlist.core.FieldType.DISTANCE
import app.setlist.core.FieldType.DURATION
import app.setlist.core.FieldType.REPS
import app.setlist.core.FieldType.SPEED
import app.setlist.core.FieldType.WEIGHT
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import app.setlist.data.db.SetEntity
import app.setlist.data.db.SetlistDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoCalcRepositoryTest {
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var settings: SettingsRepository
    private var run = 0L
    private val dao get() = db.workoutDao()
    private val speedBit = 1 shl SPEED.ordinal
    private val distBit = 1 shl DISTANCE.ordinal

    @Before
    fun setUp() = runBlocking {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock()
        workouts = WorkoutRepository(db, clock)
        exercises = ExerciseRepository(db, clock)
        settings = SettingsRepository(db.settingsDao())
        run = exercises.create("Jog", Category.CARDIO, listOf(DISTANCE, DURATION, SPEED))!!
    }

    @After
    fun tearDown() = db.close()

    /** Starts a workout with one card of [exerciseId] and one empty set; returns the set id. */
    private suspend fun newSet(exerciseId: Long = run): Long {
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, exerciseId, emptySets = 1)
        return dao.getSetsOfCard(card).single().id
    }

    private suspend fun set(id: Long) = dao.getSet(id)!!

    @Test
    fun distanceThenDurationCalculatesSpeed() = runBlocking {
        val id = newSet()
        workouts.setField(id, DISTANCE, 1000.0)
        workouts.setField(id, DURATION, 300.0)
        val s = set(id)
        assertEquals(1000.0 / 300.0, s.speedMps!!, 1e-12)
        assertEquals(speedBit, s.autoMask)
    }

    @Test
    fun speedThenDurationCalculatesDistance() = runBlocking {
        val id = newSet()
        workouts.setField(id, SPEED, 12.0 / 3.6)
        workouts.setField(id, DURATION, 120.0)
        val s = set(id)
        assertEquals(400.0, s.distanceM!!, 1e-9)
        assertEquals(distBit, s.autoMask)
    }

    @Test
    fun typingOverCalculatedValueKeepsItWhenAnotherInputChanges() = runBlocking {
        val id = newSet()
        workouts.setField(id, DISTANCE, 1000.0)
        workouts.setField(id, DURATION, 300.0)
        workouts.setField(id, SPEED, 5.0)
        assertEquals(0, set(id).autoMask)
        workouts.setField(id, DISTANCE, 2000.0)
        val s = set(id)
        assertEquals(5.0, s.speedMps!!, 0.0)
        assertEquals(300.0, s.durationS!!, 0.0)
        assertEquals(0, s.autoMask)
    }

    @Test
    fun clearingAnInputRemovesTheCalculatedValue() = runBlocking {
        val id = newSet()
        workouts.setField(id, DISTANCE, 1000.0)
        workouts.setField(id, DURATION, 300.0)
        workouts.setField(id, DURATION, null)
        val s = set(id)
        assertNull(s.speedMps)
        assertNull(s.durationS)
        assertEquals(1000.0, s.distanceM!!, 0.0)
        assertEquals(0, s.autoMask)
    }

    @Test
    fun weightAndRepsLeaveTheTrioAlone() = runBlocking {
        val lift = exercises.create("Lift", Category.CHEST, listOf(WEIGHT, REPS))!!
        val id = newSet(lift)
        workouts.setField(id, WEIGHT, 60.0)
        workouts.setField(id, REPS, 5.0)
        val s = set(id)
        assertEquals(60.0, s.weightKg!!, 0.0)
        assertEquals(5, s.reps)
        assertNull(s.distanceM)
        assertNull(s.durationS)
        assertNull(s.speedMps)
        assertEquals(0, s.autoMask)
    }

    @Test
    fun missingSetIsIgnored() = runBlocking {
        workouts.setField(9999, DISTANCE, 1.0)
        workouts.setField(9999, WEIGHT, 1.0)
    }

    @Test
    fun oddValueDoesNotCrash() = runBlocking {
        val id = newSet()
        workouts.setField(id, DISTANCE, Double.NaN)
        workouts.setField(id, DURATION, 300.0)
        workouts.setField(id, SPEED, Double.POSITIVE_INFINITY)
        assertEquals(300.0, set(id).durationS!!, 0.0)
        assertEquals(0, set(id).autoMask)
    }

    @Test
    fun tickFillFromPlaceholderCountsAsTypedAndCalculatesSpeed() = runBlocking {
        // A finished workout whose set has distance and duration only.
        val w0 = workouts.startWorkout()
        val c0 = workouts.addExercise(w0, run, emptySets = 1)
        val s0 = dao.getSetsOfCard(c0).single().id
        workouts.setField(s0, DISTANCE, 1000.0)
        workouts.setField(s0, DURATION, 250.0)
        workouts.setDone(s0, true)
        clock.advanceSeconds(3600)
        workouts.finishWorkout(w0)
        assertEquals(speedBit, set(s0).autoMask)

        clock.advanceSeconds(3600)
        val id = newSet()
        assertEquals(true, workouts.setDone(id, true))
        val s = set(id)
        assertEquals(1000.0, s.distanceM!!, 0.0)
        assertEquals(250.0, s.durationS!!, 0.0)
        assertEquals(4.0, s.speedMps!!, 1e-12)
        assertEquals(speedBit, s.autoMask)
    }

    @Test
    fun tickFillDoesNotCopyACalculatedPlaceholderValue() = runBlocking {
        val w0 = workouts.startWorkout()
        val c0 = workouts.addExercise(w0, run, emptySets = 1)
        val s0 = dao.getSetsOfCard(c0).single().id
        workouts.setField(s0, DISTANCE, 1000.0)
        workouts.setField(s0, DURATION, 300.0)
        workouts.setDone(s0, true)
        clock.advanceSeconds(3600)
        workouts.finishWorkout(w0)

        clock.advanceSeconds(3600)
        val id = newSet()
        workouts.setField(id, DISTANCE, 2000.0)
        assertEquals(true, workouts.setDone(id, true))
        val s = set(id)
        assertEquals(2000.0, s.distanceM!!, 0.0)
        assertEquals(300.0, s.durationS!!, 0.0)
        assertEquals(2000.0 / 300.0, s.speedMps!!, 1e-12)
        assertEquals(speedBit, s.autoMask)
    }

    @Test
    fun tickFillOfEmptyRowAgainstCalculatedPlaceholder() = runBlocking {
        val w0 = workouts.startWorkout()
        val c0 = workouts.addExercise(w0, run, emptySets = 1)
        val s0 = dao.getSetsOfCard(c0).single().id
        workouts.setField(s0, DISTANCE, 1000.0)
        workouts.setField(s0, DURATION, 300.0)
        workouts.setDone(s0, true)
        clock.advanceSeconds(3600)
        workouts.finishWorkout(w0)
        val prevSpeed = set(s0).speedMps!!

        clock.advanceSeconds(3600)
        val id = newSet()
        assertEquals(true, workouts.setDone(id, true))
        val s = set(id)
        assertEquals(1000.0, s.distanceM!!, 0.0)
        assertEquals(300.0, s.durationS!!, 0.0)
        assertEquals(prevSpeed, s.speedMps!!, 1e-12)
        assertEquals(speedBit, s.autoMask)
    }

    @Test
    fun setColumnsRecalculatesActiveWorkoutOnly() = runBlocking {
        // Finished workout with a calculated speed.
        val w0 = workouts.startWorkout()
        val c0 = workouts.addExercise(w0, run, emptySets = 1)
        val finishedSet = dao.getSetsOfCard(c0).single().id
        workouts.setField(finishedSet, DISTANCE, 1000.0)
        workouts.setField(finishedSet, DURATION, 300.0)
        workouts.setDone(finishedSet, true)
        clock.advanceSeconds(3600)
        workouts.finishWorkout(w0)
        val finishedBefore: SetEntity = set(finishedSet)
        assertEquals(speedBit, finishedBefore.autoMask)

        // Active workout: one set with calculated speed, one with typed speed.
        clock.advanceSeconds(3600)
        val calculated = newSet()
        workouts.setField(calculated, DISTANCE, 1000.0)
        workouts.setField(calculated, DURATION, 300.0)
        val w1 = dao.getActive()!!.id
        val c1 = workouts.addExercise(w1, run, emptySets = 1)
        val typed = dao.getSetsOfCard(c1).single().id
        workouts.setField(typed, DISTANCE, 1000.0)
        workouts.setField(typed, SPEED, 2.0)

        val without = listOf(DISTANCE, DURATION)
        exercises.setColumns(run, without)
        assertNull(set(calculated).speedMps)
        assertEquals(0, set(calculated).autoMask)
        assertEquals(1000.0, set(calculated).distanceM!!, 0.0)
        assertEquals(2.0, set(typed).speedMps!!, 0.0)
        // Typed speed stays typed (its bit is clear); the visible duration is derived from it.
        assertEquals(0, set(typed).autoMask and speedBit)
        assertEquals(finishedBefore, set(finishedSet))

        exercises.setColumns(run, listOf(DISTANCE, DURATION, SPEED))
        assertEquals(1000.0 / 300.0, set(calculated).speedMps!!, 1e-12)
        assertEquals(speedBit, set(calculated).autoMask)
        assertEquals(2.0, set(typed).speedMps!!, 0.0)
        assertEquals(finishedBefore, set(finishedSet))
    }

    @Test
    fun unitsDefaultToMetricWhenUnset() = runBlocking {
        assertEquals(UnitPrefs.METRIC, settings.unitPrefs())
        assertEquals(UnitPrefs.METRIC, settings.unitPrefs.first())
    }

    @Test
    fun unitsFollowTheCountryOnceOnly() = runBlocking {
        settings.initialiseUnitsIfNeeded("US")
        assertEquals(UnitPrefs.IMPERIAL, settings.unitPrefs())
        settings.initialiseUnitsIfNeeded("DE")
        assertEquals(UnitPrefs.IMPERIAL, settings.unitPrefs())
    }

    @Test
    fun unitsForOtherCountriesAndNull() = runBlocking {
        settings.initialiseUnitsIfNeeded("DE")
        assertEquals(WeightUnit.KG, settings.unitPrefs().weight)
        assertEquals(DistanceUnit.KM, settings.unitPrefs().distance)
        settings.remove(SettingsKeys.WEIGHT_UNIT)
        settings.remove(SettingsKeys.DISTANCE_UNIT)
        settings.initialiseUnitsIfNeeded(null)
        assertEquals(UnitPrefs.METRIC, settings.unitPrefs())
    }

    @Test
    fun initialiseDoesNotOverwriteAChoice() = runBlocking {
        settings.setWeightUnit(WeightUnit.LB)
        settings.initialiseUnitsIfNeeded("DE")
        assertEquals(UnitPrefs(WeightUnit.LB, DistanceUnit.KM), settings.unitPrefs())
    }

    @Test
    fun unknownStoredValueMeansMetric() = runBlocking {
        settings.put(SettingsKeys.WEIGHT_UNIT, "STONE")
        settings.put(SettingsKeys.DISTANCE_UNIT, "")
        assertEquals(UnitPrefs.METRIC, settings.unitPrefs())
    }

    @Test
    fun unitsCanBeSetAndObserved() = runBlocking {
        settings.setWeightUnit(WeightUnit.LB)
        settings.setDistanceUnit(DistanceUnit.MI)
        assertEquals(UnitPrefs.IMPERIAL, settings.unitPrefs.first())
        settings.setWeightUnit(WeightUnit.KG)
        assertEquals(UnitPrefs(WeightUnit.KG, DistanceUnit.MI), settings.unitPrefs.first())
    }

    @Test
    fun changingUnitsChangesNoStoredSet() = runBlocking {
        val id = newSet()
        workouts.setField(id, DISTANCE, 1000.0)
        workouts.setField(id, DURATION, 300.0)
        workouts.setField(id, WEIGHT, 12.5)
        val before = set(id)
        settings.setWeightUnit(WeightUnit.LB)
        settings.setDistanceUnit(DistanceUnit.MI)
        settings.setWeightUnit(WeightUnit.KG)
        assertEquals(before, set(id))
    }

    @Test
    fun seededLibraryHasThePrdColumnsAndCategories() = runBlocking {
        exercises.seedBuiltInsIfNeeded()
        fun check(name: String, category: Category, columns: List<FieldType>) = runBlocking {
            val e = exercises.findByName(name) ?: error("missing $name")
            assertEquals(name, category, e.category)
            assertEquals(name, columns, e.columns)
        }
        val runCols = listOf(DISTANCE, DURATION, SPEED)
        check("Running", Category.CARDIO, runCols)
        check("Treadmill run", Category.CARDIO, runCols)
        check("Walking", Category.CARDIO, runCols)
        check("Cycling", Category.CARDIO, listOf(DISTANCE, DURATION))
        check("Rowing machine", Category.CARDIO, listOf(DISTANCE, DURATION))
        check("Plank", Category.CORE, listOf(DURATION))
        check("Pull-up", Category.BACK, listOf(REPS))
        check("Push-up", Category.CHEST, listOf(REPS))
        check("Bench Press", Category.CHEST, listOf(WEIGHT, REPS))
        check("Squat", Category.LEGS, listOf(WEIGHT, REPS))
        for (b in BuiltInExercises.ALL) {
            assertEquals(b.name, b.columns, exercises.findByName(b.name)!!.columns)
            assertTrue(
                b.name,
                b.columns in listOf(
                    BuiltInExercises.STRENGTH,
                    BuiltInExercises.BODYWEIGHT,
                    BuiltInExercises.RUN,
                    BuiltInExercises.DISTANCE_TIME,
                    BuiltInExercises.TIMED_HOLD,
                ),
            )
        }
    }

    @Test
    fun onAppStartInitialisesUnits() = runBlocking {
        val other = TestSupport.inMemoryDatabase()
        val container = app.setlist.AppContainer(TestSupport.app, database = other)
        try {
            container.onAppStart()
            container.writes.drain()
            assertTrue(container.settings.get(SettingsKeys.WEIGHT_UNIT) != null)
            assertTrue(container.settings.get(SettingsKeys.DISTANCE_UNIT) != null)
        } finally {
            // Stop the container's background readers (the notifier) before the
            // database goes away, or a late read would crash the whole test run.
            container.appScope.coroutineContext[kotlinx.coroutines.Job]?.let { job ->
                job.cancel()
                job.join()
            }
            other.close()
        }
    }

    @Test
    fun tickFillsACalculatedPlaceholderWhenTodayCannotDeriveIt() = runBlocking {
        // Last time: distance and duration typed, speed calculated.
        val runId = exercises.create("Hill sprint", app.setlist.core.Category.CARDIO, listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED))!!
        val first = workouts.startWorkout()
        workouts.addExercise(first, runId)
        val s0 = workouts.getWorkout(first)!!.exercises.single().sets.single().id
        workouts.setField(s0, FieldType.DISTANCE, 1000.0)
        workouts.setField(s0, FieldType.DURATION, 300.0)
        workouts.setDone(s0, true)
        workouts.finishWorkout(first)

        // The columns are then reduced to Speed only: nothing can be derived today.
        exercises.setColumns(runId, listOf(FieldType.SPEED))
        val second = workouts.startWorkout()
        workouts.addExercise(second, runId)
        val s1 = workouts.getWorkout(second)!!.exercises.single().sets.single()
        assertEquals(1000.0 / 300.0, s1.placeholder!!.speedMps!!, 1e-9)

        assertTrue(workouts.setDone(s1.id, true))
        val stored = db.workoutDao().getSet(s1.id)!!
        assertEquals(1000.0 / 300.0, stored.speedMps!!, 1e-9)
        assertEquals("a value filled from the placeholder is typed", 0, stored.autoMask)
        assertTrue(stored.done)
    }
}
