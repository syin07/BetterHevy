package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.db.SetEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.db.WorkoutEntity
import app.setlist.data.db.WorkoutExerciseEntity
import app.setlist.data.model.WorkoutDetail
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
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

@RunWith(AndroidJUnit4::class)
class WorkoutEditingTest {
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private var bench = 0L
    private var squat = 0L
    private var row = 0L
    private val dao get() = db.workoutDao()

    @Before
    fun setUp() = runBlocking {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock(1_000_000_000_000L)
        workouts = WorkoutRepository(db, clock) { ZoneId.of("UTC") }
        exercises = ExerciseRepository(db, clock)
        bench = exercises.create("Bench Press", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        squat = exercises.create("Squat", Category.LEGS, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        row = exercises.create("Row", Category.BACK, listOf(FieldType.REPS))!!
    }

    @After
    fun tearDown() = db.close()

    private suspend fun detail(id: Long): WorkoutDetail = workouts.getWorkout(id)!!

    /** A finished workout with the exercise and the given (weight, reps) sets, stored positions as given. */
    private suspend fun finished(
        exerciseId: Long,
        sets: List<Pair<Double, Int>>,
        positions: List<Int> = sets.indices.toList(),
    ): Long {
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, exerciseId, emptySets = 0)
        sets.forEachIndexed { i, (kg, reps) ->
            dao.insertSet(
                SetEntity(workoutExerciseId = card, position = positions[i], done = true, weightKg = kg, reps = reps),
            )
        }
        clock.advanceSeconds(1800)
        workouts.finishWorkout(w)
        return w
    }

    @Test
    fun removeMiddleCardRemovesSetsAndCloses() = runBlocking {
        val w = workouts.startWorkout()
        val a = workouts.addExercise(w, bench, 2)
        val b = workouts.addExercise(w, squat, 2)
        val c = workouts.addExercise(w, row, 1)
        val bSets = dao.getSetsOfCard(b).map { it.id }
        workouts.removeExercise(b)
        val d = detail(w)
        assertEquals(listOf(a, c), d.exercises.map { it.id })
        assertEquals(listOf(0, 1), d.exercises.map { it.position })
        bSets.forEach { assertNull(dao.getSet(it)) }
    }

    @Test
    fun moveExerciseCases() = runBlocking {
        val w = workouts.startWorkout()
        val a = workouts.addExercise(w, bench)
        val b = workouts.addExercise(w, squat)
        val c = workouts.addExercise(w, row)
        suspend fun order() = detail(w).exercises.map { it.id }

        workouts.moveExercise(w, 0, 2)
        assertEquals(listOf(b, c, a), order())
        workouts.moveExercise(w, 2, 0)
        assertEquals(listOf(a, b, c), order())
        workouts.moveExercise(w, 1, 1)
        assertEquals(listOf(a, b, c), order())
        workouts.moveExercise(w, 0, 3)
        workouts.moveExercise(w, -1, 1)
        workouts.moveExercise(w, 5, 0)
        assertEquals(listOf(a, b, c), order())
        assertEquals(listOf(0, 1, 2), detail(w).exercises.map { it.position })
    }

    @Test
    fun deleteMiddleSetKeepsGapFreeOrder() = runBlocking {
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench, 3)
        val ids = dao.getSetsOfCard(card).map { it.id }
        workouts.deleteSet(ids[1])
        val left = dao.getSetsOfCard(card)
        assertEquals(listOf(ids[0], ids[2]), left.map { it.id })
        assertEquals(listOf(0, 1), left.map { it.position })
    }

    @Test
    fun notesRoundTrip() = runBlocking {
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench)
        workouts.setWorkoutNote(w, "Felt good")
        workouts.setExerciseNote(card, "Pause reps")
        assertEquals("Felt good", detail(w).workout.note)
        assertEquals("Pause reps", detail(w).exercises.single().note)
        workouts.setWorkoutNote(w, "")
        workouts.setExerciseNote(card, "")
        assertEquals("", detail(w).workout.note)
        assertEquals("", detail(w).exercises.single().note)
    }

    @Test
    fun placeholdersComeFromMostRecentFinishedWorkout() = runBlocking {
        finished(bench, listOf(50.0 to 10))
        finished(bench, listOf(60.0 to 8, 62.5 to 6))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench, 3)
        val sets = detail(w).exercises.single().sets
        assertEquals(60.0, sets[0].placeholder!!.weightKg!!, 0.0)
        assertEquals(8, sets[0].placeholder!!.reps)
        assertEquals(62.5, sets[1].placeholder!!.weightKg!!, 0.0)
        assertNull(sets[2].placeholder)
    }

    @Test
    fun unfinishedWorkoutIsNotAPlaceholderSource() = runBlocking {
        finished(bench, listOf(50.0 to 10))
        // A newer workout that was started and never finished.
        clock.advanceSeconds(3600)
        val unfinished = workouts.startWorkout()
        val card = workouts.addExercise(unfinished, bench, 0)
        dao.insertSet(SetEntity(workoutExerciseId = card, position = 0, done = true, weightKg = 99.0, reps = 1))
        // The newer, unfinished workout (with heavier values) is ignored by the source query.
        assertEquals(50.0, dao.getPreviousSets(bench, -1).single().weightKg!!, 0.0)
    }

    @Test
    fun placeholdersMatchByOrdinalWhenPositionsHaveGaps() = runBlocking {
        finished(bench, listOf(40.0 to 5, 45.0 to 5, 50.0 to 5), positions = listOf(0, 2, 5))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench, 3)
        val sets = detail(w).exercises.single().sets
        assertEquals(listOf(40.0, 45.0, 50.0), sets.map { it.placeholder!!.weightKg })
    }

    @Test
    fun noPlaceholderWithoutHistoryAndNoneForFinishedWorkout() = runBlocking {
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        assertNull(detail(w).exercises.single().sets.single().placeholder)
        workouts.deleteWorkout(w)

        val old = finished(bench, listOf(50.0 to 10))
        assertNull(detail(old).exercises.single().sets.single().placeholder)
        val later = finished(bench, listOf(55.0 to 9))
        assertNull(detail(later).exercises.single().sets.single().placeholder)
    }

    @Test
    fun sameExerciseOnTwoCardsGetsSamePlaceholders() = runBlocking {
        finished(bench, listOf(60.0 to 8))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        workouts.addExercise(w, bench)
        detail(w).exercises.forEach {
            assertEquals(60.0, it.sets.single().placeholder!!.weightKg!!, 0.0)
        }
    }

    @Test
    fun tickFillsOnlyEmptyFieldsAndKeepsTypedOnes() = runBlocking {
        finished(bench, listOf(60.0 to 8))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        val id = detail(w).exercises.single().sets.single().id
        workouts.setField(id, FieldType.WEIGHT, 70.0)
        assertTrue(workouts.setDone(id, true))
        val stored = dao.getSet(id)!!
        assertEquals(70.0, stored.weightKg!!, 0.0)
        assertEquals(8, stored.reps)
        assertTrue(stored.done)
        assertNotNull(stored.completedAt)
    }

    @Test
    fun tickIgnoresPlaceholderFieldsThatAreNotColumns() = runBlocking {
        clock.advanceSeconds(3600)
        val prev = workouts.startWorkout()
        val card = workouts.addExercise(prev, row, 0)
        dao.insertSet(SetEntity(workoutExerciseId = card, position = 0, done = true, weightKg = 30.0, reps = 12))
        workouts.finishWorkout(prev)

        val w = workouts.startWorkout()
        workouts.addExercise(w, row)
        val id = detail(w).exercises.single().sets.single().id
        assertTrue(workouts.setDone(id, true))
        val stored = dao.getSet(id)!!
        assertEquals(12, stored.reps)
        assertNull(stored.weightKg)
    }

    @Test
    fun emptyRowWithoutPlaceholderCannotBeTicked() = runBlocking {
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        val id = detail(w).exercises.single().sets.single().id
        assertFalse(workouts.setDone(id, true))
        val stored = dao.getSet(id)!!
        assertFalse(stored.done)
        assertNull(stored.completedAt)
    }

    @Test
    fun speedAndPaceShareTheStoredQuantity() = runBlocking {
        val run = exercises.create("Run", Category.CARDIO, listOf(FieldType.PACE))!!
        clock.advanceSeconds(3600)
        val prev = workouts.startWorkout()
        val card = workouts.addExercise(prev, run, 0)
        dao.insertSet(SetEntity(workoutExerciseId = card, position = 0, done = true, speedMps = 3.0))
        workouts.finishWorkout(prev)
        val w = workouts.startWorkout()
        workouts.addExercise(w, run)
        val id = detail(w).exercises.single().sets.single().id
        assertTrue(workouts.setDone(id, true))
        assertEquals(3.0, dao.getSet(id)!!.speedMps!!, 0.0)
    }

    @Test
    fun untickKeepsValuesAndClearsCompletedAt() = runBlocking {
        finished(bench, listOf(60.0 to 8))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        val id = detail(w).exercises.single().sets.single().id
        assertTrue(workouts.setDone(id, true))
        assertTrue(workouts.setDone(id, false))
        val stored = dao.getSet(id)!!
        assertFalse(stored.done)
        assertNull(stored.completedAt)
        assertEquals(60.0, stored.weightKg!!, 0.0)
        assertEquals(8, stored.reps)
    }

    @Test
    fun getWorkoutAndObserveWorkoutAgree() = runBlocking {
        finished(bench, listOf(60.0 to 8))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench, 2)
        assertEquals(detail(w), workouts.observeWorkout(w).first())
        assertNotNull(detail(w).exercises.single().sets[0].placeholder)
    }

    @Test
    fun placeholderSourceIsChosenByStartedAtNotId() = runBlocking {
        finished(bench, listOf(60.0 to 8)) // lower id, later startedAt
        val earlierId = dao.insertWorkout(
            WorkoutEntity(name = "Old", startedAt = 1_000L, finishedAt = 2_000L),
        )
        val card = dao.insertWorkoutExercise(WorkoutExerciseEntity(workoutId = earlierId, exerciseId = bench, position = 0))
        dao.insertSet(SetEntity(workoutExerciseId = card, position = 0, done = true, weightKg = 10.0, reps = 1))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        assertEquals(60.0, detail(w).exercises.single().sets.single().placeholder!!.weightKg!!, 0.0)
    }

    @Test
    fun placeholderUsesLowestPositionCardOfPreviousWorkout() = runBlocking {
        val prev = dao.insertWorkout(WorkoutEntity(name = "Prev", startedAt = 1_000L, finishedAt = 2_000L))
        val highPos = dao.insertWorkoutExercise(WorkoutExerciseEntity(workoutId = prev, exerciseId = bench, position = 1))
        dao.insertSet(SetEntity(workoutExerciseId = highPos, position = 0, done = true, weightKg = 10.0, reps = 1))
        val lowPos = dao.insertWorkoutExercise(WorkoutExerciseEntity(workoutId = prev, exerciseId = bench, position = 0))
        dao.insertSet(SetEntity(workoutExerciseId = lowPos, position = 0, done = true, weightKg = 20.0, reps = 2))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        assertEquals(20.0, detail(w).exercises.single().sets.single().placeholder!!.weightKg!!, 0.0)
    }

    @Test
    fun tickFillsFromMatchingOrdinalAfterAnEarlierRowIsDeleted() = runBlocking {
        finished(bench, listOf(40.0 to 5, 45.0 to 6))
        val w = workouts.startWorkout()
        val card = workouts.addExercise(w, bench, 3)
        val ids = dao.getSetsOfCard(card).map { it.id }
        workouts.deleteSet(ids[0])
        assertTrue(workouts.setDone(ids[1], true)) // now the first row: ordinal 0
        assertEquals(40.0, dao.getSet(ids[1])!!.weightKg!!, 0.0)
        assertTrue(workouts.setDone(ids[2], true)) // second row: ordinal 1
        val stored = dao.getSet(ids[2])!!
        assertEquals(45.0, stored.weightKg!!, 0.0)
        assertEquals(6, stored.reps)
    }

    @Test
    fun observeWorkoutReemitsAfterAWrite() = runBlocking {
        finished(bench, listOf(60.0 to 8, 62.5 to 6))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        val seen = withTimeout(10_000) {
            kotlinx.coroutines.coroutineScope scope@{
                val updated = this@scope.async(kotlinx.coroutines.Dispatchers.Default) {
                    workouts.observeWorkout(w).first { it!!.exercises.single().sets.size == 2 }
                }
                workouts.addSet(detail(w).exercises.single().id)
                updated.await()
            }
        }
        assertEquals(detail(w), seen)
        assertNotNull(seen!!.exercises.single().sets[1].placeholder)
    }

    @Test
    fun tickingATickedSetKeepsItsCompletedAt() = runBlocking {
        finished(bench, listOf(60.0 to 8))
        val w = workouts.startWorkout()
        workouts.addExercise(w, bench)
        val id = detail(w).exercises.single().sets.single().id
        assertTrue(workouts.setDone(id, true))
        val stamp = dao.getSet(id)!!.completedAt
        clock.advanceSeconds(60)
        assertTrue(workouts.setDone(id, true))
        assertEquals(stamp, dao.getSet(id)!!.completedAt)
    }

    @Test
    fun tickOnFinishedWorkoutDoesNotFill() = runBlocking {
        finished(bench, listOf(50.0 to 10))
        val later = finished(bench, listOf(55.0 to 9))
        val card = dao.getWorkoutExercises(later).single().id
        val id = dao.insertSet(SetEntity(workoutExerciseId = card, position = 5, reps = 7))
        assertTrue(workouts.setDone(id, true))
        val stored = dao.getSet(id)!!
        assertTrue(stored.done)
        assertNull(stored.weightKg)
        assertEquals(7, stored.reps)
        // With no values at all it cannot be ticked, even though earlier data exists.
        val empty = dao.insertSet(SetEntity(workoutExerciseId = card, position = 6))
        assertFalse(workouts.setDone(empty, true))
    }

    @Test
    fun untickingAMissingSetReturnsFalse() = runBlocking {
        assertFalse(workouts.setDone(9_999L, false))
        assertFalse(workouts.setDone(9_999L, true))
    }
}
