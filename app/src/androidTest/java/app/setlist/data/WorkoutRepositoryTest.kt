package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.FinishResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class WorkoutRepositoryTest {
    private val zone = ZoneId.of("UTC")
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private var benchId = 0L

    @Before
    fun setUp() = runBlocking {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock(ZonedDateTime.of(2026, 6, 1, 9, 0, 0, 0, zone).toInstant().toEpochMilli())
        workouts = WorkoutRepository(db, clock) { zone }
        exercises = ExerciseRepository(db, clock)
        benchId = exercises.create("Bench Press", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun startNamesTheWorkoutByTimeOfDay() = runBlocking {
        val id = workouts.startWorkout()
        assertEquals("Morning workout", workouts.observeWorkout(id).first()!!.workout.name)
        workouts.deleteWorkout(id)

        clock.advanceSeconds(4 * 3600) // 13:00
        val afternoon = workouts.startWorkout()
        assertEquals("Afternoon workout", workouts.observeWorkout(afternoon).first()!!.workout.name)
        workouts.deleteWorkout(afternoon)

        clock.advanceSeconds(5 * 3600) // 18:00
        val evening = workouts.startWorkout()
        assertEquals("Evening workout", workouts.observeWorkout(evening).first()!!.workout.name)
    }

    @Test
    fun onlyOneWorkoutCanBeActive() = runBlocking {
        val first = workouts.startWorkout()
        val second = workouts.startWorkout()
        assertEquals(first, second)
        assertEquals(first, workouts.activeWorkout.first()!!.id)
    }

    @Test
    fun valuesAreStoredAsSoonAsTheyAreSet() = runBlocking {
        val workoutId = workouts.startWorkout()
        val cardId = workouts.addExercise(workoutId, benchId)
        val setId = workouts.observeWorkout(workoutId).first()!!.exercises.single().sets.single().id

        workouts.setField(setId, FieldType.WEIGHT, 62.5)
        workouts.setField(setId, FieldType.REPS, 8.0)

        // Read straight from the table: nothing waits for "finish".
        val stored = db.workoutDao().getSet(setId)!!
        assertEquals(62.5, stored.weightKg!!, 0.0)
        assertEquals(8, stored.reps)
        assertEquals(false, stored.done)
        assertEquals(cardId, stored.workoutExerciseId)

        workouts.setField(setId, FieldType.WEIGHT, null)
        assertNull(db.workoutDao().getSet(setId)!!.weightKg)
    }

    @Test
    fun finishDiscardsUntickedRowsAndStampsTheEnd() = runBlocking {
        val workoutId = workouts.startWorkout()
        val cardId = workouts.addExercise(workoutId, benchId)
        val firstSet = workouts.observeWorkout(workoutId).first()!!.exercises.single().sets.single().id
        workouts.setField(firstSet, FieldType.WEIGHT, 60.0)
        workouts.setField(firstSet, FieldType.REPS, 8.0)
        workouts.setDone(firstSet, true)
        val secondSet = workouts.addSet(cardId)
        workouts.setField(secondSet, FieldType.WEIGHT, 60.0)
        // A second exercise card that never gets a ticked set.
        workouts.addExercise(workoutId, benchId)

        assertEquals(2, workouts.countOpenSets(workoutId))
        clock.advanceSeconds(1800)
        val result = workouts.finishWorkout(workoutId)

        assertEquals(FinishResult.Finished(workoutId, discardedSets = 2), result)
        assertNull(workouts.activeWorkout.first())
        val detail = workouts.observeWorkout(workoutId).first()!!
        assertEquals(1, detail.exercises.size)
        assertEquals(listOf(firstSet), detail.exercises.single().sets.map { it.id })
        assertNotNull(detail.workout.finishedAt)

        val summary = workouts.finishedWorkouts.first().single()
        assertEquals(workoutId, summary.id)
        assertEquals(1800, summary.durationSeconds)
        assertEquals(1, summary.exerciseCount)
    }

    @Test
    fun aWorkoutWithNoTickedSetCannotBeFinished() = runBlocking {
        val workoutId = workouts.startWorkout()
        workouts.addExercise(workoutId, benchId)

        assertEquals(FinishResult.NoCompletedSets, workouts.finishWorkout(workoutId))
        assertEquals(workoutId, workouts.activeWorkout.first()!!.id)
        assertTrue(workouts.finishedWorkouts.first().isEmpty())
        // Nothing was discarded by the failed attempt.
        assertEquals(1, workouts.observeWorkout(workoutId).first()!!.exercises.single().sets.size)
    }

    @Test
    fun deletingAWorkoutRemovesItsExercisesAndSets() = runBlocking {
        val workoutId = workouts.startWorkout()
        workouts.addExercise(workoutId, benchId)
        val setId = workouts.observeWorkout(workoutId).first()!!.exercises.single().sets.single().id

        workouts.deleteWorkout(workoutId)

        assertNull(workouts.observeWorkout(workoutId).first())
        assertNull(db.workoutDao().getSet(setId))
        assertNull(workouts.activeWorkout.first())
    }
}
