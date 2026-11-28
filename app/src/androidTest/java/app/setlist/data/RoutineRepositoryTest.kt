package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.db.SetEntity
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.RoutineEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class RoutineRepositoryTest {
    private lateinit var db: SetlistDatabase
    private lateinit var clock: FakeClock
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var routines: RoutineRepository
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
        routines = RoutineRepository(db, clock)
        bench = exercises.create("Bench Press", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        squat = exercises.create("Squat", Category.LEGS, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        row = exercises.create("Row", Category.BACK, listOf(FieldType.REPS))!!
    }

    @After
    fun tearDown() = db.close()

    private fun e(id: Long, n: Int) = RoutineEntry(id, n)

    /** A finished workout with the given cards, each with (setCount) ticked sets. */
    private suspend fun finished(name: String, cards: List<Pair<Long, Int>>): Long {
        clock.advanceSeconds(3600)
        val w = workouts.startWorkout(name)
        for ((exerciseId, count) in cards) {
            val card = workouts.addExercise(w, exerciseId, emptySets = 0)
            repeat(count) { i ->
                dao.insertSet(
                    SetEntity(workoutExerciseId = card, position = i, done = true, weightKg = 50.0, reps = 5),
                )
            }
        }
        clock.advanceSeconds(1800)
        workouts.finishWorkout(w)
        return w
    }

    @Test
    fun createGetAndFlowOrder() = runBlocking {
        val a = routines.create("  Push  ", listOf(e(bench, 3), e(row, 2)))!!
        val b = routines.create("Legs", listOf(e(squat, 4)))!!
        val r = routines.get(a)!!
        assertEquals("Push", r.name)
        assertEquals(listOf(bench, row), r.exercises.map { it.exerciseId })
        assertEquals(listOf(3, 2), r.exercises.map { it.setCount })
        assertEquals("Bench Press", r.exercises[0].name)
        assertEquals(Category.CHEST, r.exercises[0].category)
        assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), r.exercises[0].columns)
        assertEquals(listOf(a, b), routines.routines.first().map { it.id })
        assertNull(routines.get(999))
        val empty = routines.create("Empty", emptyList())!!
        assertEquals(emptyList<Any>(), routines.get(empty)!!.exercises)
    }

    @Test
    fun blankNameRefused() = runBlocking {
        assertNull(routines.create("   ", listOf(e(bench, 1))))
        assertTrue(routines.routines.first().isEmpty())
        val id = routines.create("A", listOf(e(bench, 1)))!!
        assertFalse(routines.update(id, " ", listOf(e(squat, 2))))
        assertEquals("A", routines.get(id)!!.name)
        assertEquals(listOf(bench), routines.get(id)!!.exercises.map { it.exerciseId })
    }

    @Test
    fun setCountsClamped() = runBlocking {
        val id = routines.create("A", listOf(e(bench, 0), e(squat, -3), e(row, 99), e(bench, 20)))!!
        assertEquals(listOf(1, 1, 20, 20), routines.get(id)!!.exercises.map { it.setCount })
        routines.update(id, "A", listOf(e(bench, 0), e(row, 21)))
        assertEquals(listOf(1, 20), routines.get(id)!!.exercises.map { it.setCount })
    }

    @Test
    fun updateReplacesAndReorders() = runBlocking {
        val id = routines.create("A", listOf(e(bench, 3), e(squat, 3)))!!
        assertTrue(routines.update(id, " B ", listOf(e(row, 1), e(squat, 5), e(bench, 2))))
        val r = routines.get(id)!!
        assertEquals("B", r.name)
        assertEquals(listOf(row, squat, bench), r.exercises.map { it.exerciseId })
        assertEquals(listOf(1, 5, 2), r.exercises.map { it.setCount })
        assertEquals(listOf(0, 1, 2), db.openHelper.readableDatabase
            .query("SELECT position FROM routine_exercises WHERE routineId = $id ORDER BY position")
            .use { c -> generateSequence { if (c.moveToNext()) c.getInt(0) else null }.toList() })
        assertTrue(routines.update(id, "B", emptyList()))
        assertTrue(routines.get(id)!!.exercises.isEmpty())
    }

    @Test
    fun updateMissingRoutineReturnsFalse() = runBlocking {
        assertFalse(routines.update(42, "X", listOf(e(bench, 1))))
        assertTrue(routines.routines.first().isEmpty())
    }

    @Test
    fun duplicateCopiesAndIsIndependent() = runBlocking {
        val a = routines.create("Push", listOf(e(bench, 3), e(row, 2)))!!
        val b = routines.create("Legs", listOf(e(squat, 4)))!!
        val copy = routines.duplicate(a)!!
        assertNotEquals(a, copy)
        val c = routines.get(copy)!!
        assertEquals("Push copy", c.name)
        assertEquals(listOf(bench, row), c.exercises.map { it.exerciseId })
        assertEquals(listOf(3, 2), c.exercises.map { it.setCount })
        assertEquals(listOf(a, b, copy), routines.routines.first().map { it.id })
        routines.update(a, "Changed", listOf(e(squat, 9)))
        assertEquals("Push copy", routines.get(copy)!!.name)
        assertEquals(listOf(bench, row), routines.get(copy)!!.exercises.map { it.exerciseId })
        routines.delete(a)
        assertEquals(2, routines.get(copy)!!.exercises.size)
        assertNull(routines.duplicate(999))
    }

    @Test
    fun deleteRemovesEntries() = runBlocking {
        val a = routines.create("Push", listOf(e(bench, 3), e(row, 2)))!!
        val b = routines.create("Legs", listOf(e(squat, 4)))!!
        routines.delete(a)
        assertNull(routines.get(a))
        assertEquals(listOf(b), routines.routines.first().map { it.id })
        val count = db.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM routine_exercises").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(1, count)
        // The exercises themselves stay.
        assertNotNull(exercises.get(bench))
    }

    @Test
    fun sameExerciseTwiceAndArchivedKept() = runBlocking {
        exercises.setArchived(row, true)
        val id = routines.create("Mix", listOf(e(bench, 3), e(row, 2), e(bench, 1)))!!
        val r = routines.get(id)!!
        assertEquals(listOf(bench, row, bench), r.exercises.map { it.exerciseId })
        assertEquals(listOf(3, 2, 1), r.exercises.map { it.setCount })
    }

    @Test
    fun deletingExerciseWithoutHistoryRemovesItFromRoutines() = runBlocking {
        val id = routines.create("Mix", listOf(e(bench, 3), e(row, 2), e(squat, 1)))!!
        assertTrue(exercises.delete(row))
        val r = routines.get(id)!!
        assertEquals(listOf(bench, squat), r.exercises.map { it.exerciseId })
        assertEquals(listOf(3, 1), r.exercises.map { it.setCount })
        assertEquals(listOf(bench, squat), routines.routines.first().single().exercises.map { it.exerciseId })
    }

    @Test
    fun startFromRoutine() = runBlocking {
        val id = routines.create("Push Day", listOf(e(bench, 3), e(row, 2), e(bench, 1)))!!
        clock.advanceSeconds(10)
        val w = workouts.startFromRoutine(id)!!
        val d = workouts.getWorkout(w)!!
        assertEquals("Push Day", d.workout.name)
        assertEquals(id, d.workout.routineId)
        assertTrue(d.workout.isActive)
        assertEquals(clock.now, d.workout.startedAt)
        assertEquals(listOf(bench, row, bench), d.exercises.map { it.exerciseId })
        assertEquals(listOf(0, 1, 2), d.exercises.map { it.position })
        assertEquals(listOf(3, 2, 1), d.exercises.map { it.sets.size })
        assertTrue(d.exercises.all { card -> card.sets.all { !it.done && it.values.weightKg == null && it.values.reps == null } })
        assertEquals(listOf(0, 1, 2), d.exercises[0].sets.map { it.position })
    }

    @Test
    fun startFromMissingRoutineIsNullAndStartsNothing() = runBlocking {
        assertNull(workouts.startFromRoutine(999))
        assertNull(workouts.getActiveWorkout())
    }

    @Test
    fun startFromRoutineReturnsActiveUnchanged() = runBlocking {
        val id = routines.create("Push Day", listOf(e(bench, 3)))!!
        val active = workouts.startWorkout("Already")
        val card = workouts.addExercise(active, squat, 2)
        assertEquals(active, workouts.startFromRoutine(id))
        val d = workouts.getWorkout(active)!!
        assertEquals("Already", d.workout.name)
        assertNull(d.workout.routineId)
        assertEquals(listOf(card), d.exercises.map { it.id })
        assertEquals(2, d.exercises.single().sets.size)
        assertEquals(active, workouts.getActiveWorkout()!!.id)
    }

    @Test
    fun createFromWorkoutDefaultAndExplicitName() = runBlocking {
        val w = finished("Upper", listOf(bench to 3, squat to 5))
        val a = routines.createFromWorkout(w)!!
        val r = routines.get(a)!!
        assertEquals("Upper", r.name)
        assertEquals(listOf(bench, squat), r.exercises.map { it.exerciseId })
        assertEquals(listOf(3, 5), r.exercises.map { it.setCount })
        val b = routines.createFromWorkout(w, "  My routine ")!!
        assertEquals("My routine", routines.get(b)!!.name)
        assertEquals(listOf(a, b), routines.routines.first().map { it.id })
        assertNull(routines.createFromWorkout(999))
        val active = workouts.startWorkout("Empty")
        assertNull(routines.createFromWorkout(active))
    }

    @Test
    fun repeatWorkoutCopiesStructureNotValues() = runBlocking {
        val w = finished("Upper", listOf(bench to 3, squat to 2, bench to 1))
        clock.advanceSeconds(100)
        val n = workouts.repeatWorkout(w)!!
        assertNotEquals(w, n)
        val d = workouts.getWorkout(n)!!
        assertEquals("Upper", d.workout.name)
        assertTrue(d.workout.isActive)
        assertNull(d.workout.routineId)
        assertEquals(clock.now, d.workout.startedAt)
        assertEquals(listOf(bench, squat, bench), d.exercises.map { it.exerciseId })
        assertEquals(listOf(3, 2, 1), d.exercises.map { it.sets.size })
        assertTrue(d.exercises.all { c -> c.sets.all { !it.done && it.values.weightKg == null && it.values.reps == null } })
        // The source is untouched.
        assertEquals(6, workouts.getWorkout(w)!!.exercises.sumOf { it.sets.size })
        // Active exists now: repeating again returns it unchanged.
        assertEquals(n, workouts.repeatWorkout(w))
        assertEquals(3, workouts.getWorkout(n)!!.exercises.size)
        assertNull(workouts.getWorkout(w)!!.workout.routineId)
    }

    @Test
    fun createFromActiveWorkoutIsNull() = runBlocking {
        val active = workouts.startWorkout("Live")
        workouts.addExercise(active, bench, 2)
        assertNull(routines.createFromWorkout(active))
        assertTrue(routines.routines.first().isEmpty())
    }

    @Test
    fun createFromBlankNamedWorkout() = runBlocking {
        val w = finished("X", listOf(bench to 1))
        dao.setWorkoutName(w, "  ")
        assertNull(routines.createFromWorkout(w))
        val id = routines.createFromWorkout(w, "Named")!!
        assertEquals("Named", routines.get(id)!!.name)
        assertNull(routines.createFromWorkout(w, " "))
    }

    @Test
    fun unknownExerciseRefusedAndNothingWritten() = runBlocking {
        assertNull(routines.create("A", listOf(e(bench, 1), e(9999, 1))))
        assertTrue(routines.routines.first().isEmpty())
        val id = routines.create("A", listOf(e(bench, 2)))!!
        assertFalse(routines.update(id, "B", listOf(e(squat, 1), e(9999, 1))))
        val r = routines.get(id)!!
        assertEquals("A", r.name)
        assertEquals(listOf(bench), r.exercises.map { it.exerciseId })
    }

    @Test
    fun prCountInHistoryAndLastFinished() = runBlocking {
        val w = finished("A", listOf(bench to 2))
        val card = dao.getWorkoutExercises(w).single()
        val first = dao.getSetsOfCard(card.id).first()
        dao.updateSet(first.copy(prType = "WEIGHT"))
        assertEquals(1, workouts.finishedWorkouts.first().single().prCount)
        assertEquals(1, workouts.lastFinishedWorkout.first()!!.prCount)
    }

    @Test
    fun finishedWorkoutsOrderAfterTimesMovedEarlier() = runBlocking {
        val a = finished("A", listOf(bench to 1))
        val b = finished("B", listOf(bench to 1))
        assertEquals(listOf(b, a), workouts.finishedWorkouts.first().map { it.id })
        val aStart = workouts.getWorkout(a)!!.workout.startedAt
        assertTrue(workouts.setWorkoutTimes(b, aStart - 10_000, aStart - 5_000))
        assertEquals(listOf(a, b), workouts.finishedWorkouts.first().map { it.id })
        assertEquals(a, workouts.lastFinishedWorkout.first()!!.id)
    }

    @Test
    fun renameShowsInHistory() = runBlocking {
        val w = finished("Old", listOf(bench to 1))
        workouts.renameWorkout(w, "New")
        assertEquals("New", workouts.finishedWorkouts.first().single().name)
        assertEquals("New", workouts.lastFinishedWorkout.first()!!.name)
    }

    @Test
    fun routinesFlowKeepsEmitting() = runBlocking {
        val seen = mutableListOf<List<app.setlist.data.model.Routine>>()
        val id = routines.create("A", listOf(e(bench, 1)))!!
        val job = launch(Dispatchers.Default) { routines.routines.collect { synchronized(seen) { seen.add(it) } } }
        suspend fun await(n: Int, check: (List<app.setlist.data.model.Routine>) -> Boolean) {
            withTimeout(5000) {
                while (synchronized(seen) { seen.size < n || !check(seen.last()) }) delay(20)
            }
        }
        await(1) { it.single().name == "A" }
        routines.update(id, "B", listOf(e(bench, 1)))
        await(2) { it.single().name == "B" }
        exercises.rename(bench, "Flat Bench")
        await(3) { it.single().exercises.single().name == "Flat Bench" }
        routines.delete(id)
        await(4) { it.isEmpty() }
        job.cancel()
    }

    @Test
    fun repeatMissingWorkoutIsNull() = runBlocking {
        assertNull(workouts.repeatWorkout(999))
        assertNull(workouts.getActiveWorkout())
    }

    @Test
    fun setWorkoutTimes() = runBlocking {
        val w = finished("A", listOf(bench to 1))
        val s = workouts.getWorkout(w)!!.workout
        val newStart = s.startedAt - 600_000
        clock.advanceSeconds(7200)
        val newEnd = s.startedAt + 3_600_000
        // An end after now is refused.
        assertFalse(workouts.setWorkoutTimes(w, newStart, clock.now + 1))
        assertEquals(s.startedAt, workouts.getWorkout(w)!!.workout.startedAt)
        assertTrue(workouts.setWorkoutTimes(w, newStart, clock.now))
        assertTrue(workouts.setWorkoutTimes(w, newStart, newEnd))
        val after = workouts.getWorkout(w)!!.workout
        assertEquals(newStart, after.startedAt)
        assertEquals(newEnd, after.finishedAt)
        // Equal start and end is allowed.
        assertTrue(workouts.setWorkoutTimes(w, newStart, newStart))
        // End before start is refused and nothing changes.
        assertFalse(workouts.setWorkoutTimes(w, newEnd, newStart))
        assertEquals(newStart, workouts.getWorkout(w)!!.workout.startedAt)
        assertEquals(newStart, workouts.getWorkout(w)!!.workout.finishedAt)
        assertFalse(workouts.setWorkoutTimes(999, 1, 2))
        val active = workouts.startWorkout("Live")
        val before = workouts.getWorkout(active)!!.workout
        assertFalse(workouts.setWorkoutTimes(active, 1, 2))
        assertEquals(before, workouts.getWorkout(active)!!.workout)
    }

    @Test
    fun lastFinishedWorkoutFollowsFinishesAndDeletions() = runBlocking {
        assertNull(workouts.lastFinishedWorkout.first())
        val a = finished("A", listOf(bench to 2))
        assertEquals(a, workouts.lastFinishedWorkout.first()!!.id)
        val s = workouts.lastFinishedWorkout.first()!!
        assertEquals("A", s.name)
        assertEquals(1, s.exerciseCount)
        val b = finished("B", listOf(squat to 1, row to 1))
        val last = workouts.lastFinishedWorkout.first()!!
        assertEquals(b, last.id)
        assertEquals(2, last.exerciseCount)
        // An active workout does not count.
        workouts.startWorkout("Live")
        assertEquals(b, workouts.lastFinishedWorkout.first()!!.id)
        workouts.deleteWorkout(b)
        assertEquals(a, workouts.lastFinishedWorkout.first()!!.id)
        workouts.deleteWorkout(a)
        assertNull(workouts.lastFinishedWorkout.first())
    }

    @Test
    fun lastFinishedWorkoutIsLatestStarted() = runBlocking {
        val a = finished("A", listOf(bench to 1))
        val b = finished("B", listOf(bench to 1))
        // Move A's start after B's: A becomes the most recently started.
        val bStart = workouts.getWorkout(b)!!.workout.startedAt
        assertTrue(workouts.setWorkoutTimes(a, bStart + 1000, bStart + 2000))
        assertEquals(a, workouts.lastFinishedWorkout.first()!!.id)
    }

    @Test
    fun finishedWorkoutsDurationReflectsSetWorkoutTimes() = runBlocking {
        val w = finished("A", listOf(bench to 1))
        assertEquals(1800L, workouts.finishedWorkouts.first().single().durationSeconds)
        val start = workouts.getWorkout(w)!!.workout.startedAt
        clock.advanceSeconds(7200)
        assertTrue(workouts.setWorkoutTimes(w, start, start + 5_400_000))
        assertEquals(5400L, workouts.finishedWorkouts.first().single().durationSeconds)
        assertEquals(5400L, workouts.lastFinishedWorkout.first()!!.durationSeconds)
    }
}
