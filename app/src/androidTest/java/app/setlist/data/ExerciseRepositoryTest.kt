package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.BuiltInExercises
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.NameResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExerciseRepositoryTest {
    private lateinit var db: SetlistDatabase
    private lateinit var exercises: ExerciseRepository
    private lateinit var workouts: WorkoutRepository
    private lateinit var clock: FakeClock

    @Before
    fun setUp() {
        db = TestSupport.inMemoryDatabase()
        clock = FakeClock()
        exercises = ExerciseRepository(db, clock)
        workouts = WorkoutRepository(db, clock)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun seedingInsertsTheLibraryExactlyOnce() = runBlocking {
        exercises.seedBuiltInsIfNeeded()
        exercises.seedBuiltInsIfNeeded()

        val all = exercises.exercises.first()
        assertEquals(BuiltInExercises.ALL.size, all.size)
        val running = all.single { it.name == "Running" }
        assertEquals(Category.CARDIO, running.category)
        assertEquals(listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED), running.columns)
        assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), all.single { it.name == "Bench Press" }.columns)
    }

    @Test
    fun namesAreUniqueIgnoringCase() = runBlocking {
        assertNotNull(exercises.create("Zercher Squat", Category.LEGS, listOf(FieldType.WEIGHT, FieldType.REPS)))
        assertNull(exercises.create("zercher squat", Category.LEGS, listOf(FieldType.REPS)))
        assertNull(exercises.create("  ZERCHER SQUAT ", Category.LEGS, listOf(FieldType.REPS)))
        assertNull(exercises.create("   ", Category.LEGS, listOf(FieldType.REPS)))
        assertEquals("Zercher Squat", exercises.findByName("ZERCHER squat")!!.name)
    }

    @Test
    fun columnsKeepTheirOrder() = runBlocking {
        val columns = listOf(FieldType.DURATION, FieldType.DISTANCE, FieldType.RPE)
        val id = exercises.create("Sled Push", Category.OTHER, columns)!!
        assertEquals(columns, exercises.get(id)!!.columns)
    }

    private val wr = listOf(FieldType.WEIGHT, FieldType.REPS)

    private suspend fun make(name: String, category: Category = Category.OTHER) =
        exercises.create(name, category, wr)!!

    /** Logs one ticked set of [exerciseId] in a workout that started at [startedAt]. */
    private suspend fun useIn(exerciseId: Long, startedAt: Long, finish: Boolean = true): Long {
        clock.now = startedAt
        val workoutId = workouts.startWorkout()
        workouts.addExercise(workoutId, exerciseId)
        val set = workouts.getWorkout(workoutId)!!.exercises.single().sets.single()
        workouts.setField(set.id, FieldType.REPS, 5.0)
        workouts.setDone(set.id, true)
        if (finish) workouts.finishWorkout(workoutId)
        return workoutId
    }

    private suspend fun library(includeArchived: Boolean = false) =
        exercises.observeLibrary(includeArchived).first()

    @Test
    fun libraryListsRecentlyUsedFirstThenTheRestByName() = runBlocking {
        val zebra = make("Zebra Walk")
        val apple = make("apple curl")
        val older = make("Older Lift")
        val newer = make("Newer Lift")
        val banana = make("Banana Row")
        useIn(older, 1_000)
        useIn(newer, 2_000)
        useIn(older, 500, finish = true)

        val items = library()
        assertEquals(listOf(newer, older, apple, banana, zebra), items.map { it.exercise.id })
        assertEquals(2_000L, items[0].lastUsedAt)
        assertEquals(1_000L, items[1].lastUsedAt)
        assertTrue(items[0].hasHistory)
        assertNull(items[2].lastUsedAt)
        assertFalse(items[2].hasHistory)
    }

    @Test
    fun libraryCountsTheActiveWorkoutAsUse() = runBlocking {
        val id = make("Row")
        useIn(id, 3_000, finish = false)
        val item = library().single()
        assertEquals(3_000L, item.lastUsedAt)
        assertTrue(item.hasHistory)
    }

    @Test
    fun libraryUpdatesWhenAWorkoutUsesAnExercise() = runBlocking {
        val a = make("A")
        val b = make("B")
        assertEquals(listOf(a, b), library().map { it.exercise.id })
        useIn(b, 1_000)
        assertEquals(listOf(b, a), library().map { it.exercise.id })
    }

    @Test
    fun aFlowAlreadyBeingCollectedEmitsWhenAWorkoutUsesTheExercise() = runBlocking {
        val a = make("A")
        val emissions = Channel<List<app.setlist.data.model.ExerciseListItem>>(Channel.UNLIMITED)
        val job = launch { exercises.observeLibrary().collect { emissions.send(it) } }
        try {
            withTimeout(10_000) {
                assertFalse(emissions.receive().single().hasHistory)
                useIn(a, 1_000, finish = false)
                var latest = emissions.receive()
                while (!latest.single().hasHistory) latest = emissions.receive()
                assertEquals(1_000L, latest.single().lastUsedAt)
            }
        } finally {
            job.cancel()
        }
    }

    @Test
    fun exercisesUsedInTheSameWorkoutTieBreakByNameIgnoringCase() = runBlocking {
        val zed = make("zed")
        val alpha = make("Alpha")
        val mid = make("Mid")
        clock.now = 5_000
        val workoutId = workouts.startWorkout()
        for (id in listOf(zed, alpha)) workouts.addExercise(workoutId, id)
        assertEquals(listOf(alpha, zed, mid), library().map { it.exercise.id })
        assertEquals(5_000L, library()[0].lastUsedAt)
        assertEquals(5_000L, library()[1].lastUsedAt)
    }

    @Test
    fun nonAsciiNamesAreUniqueIgnoringCase() = runBlocking {
        assertNotNull(exercises.create("Écarté", Category.CHEST, wr))
        assertNull(exercises.create("écarté", Category.CHEST, wr))
        val other = make("Fly")
        assertEquals(NameResult.Taken, exercises.rename(other, "éCARTÉ"))
        assertEquals("Fly", exercises.get(other)!!.name)
        val accented = library().first { it.exercise.name == "Écarté" }.exercise.id
        assertEquals(NameResult.Ok, exercises.rename(accented, "écarté"))
        assertEquals("écarté", exercises.get(accented)!!.name)
    }

    @Test
    fun operationsOnAMissingExerciseDoNothing() = runBlocking {
        val missing = 9_999L
        assertFalse(exercises.delete(missing))
        assertEquals(NameResult.Ok, exercises.rename(missing, "Ghost"))
        exercises.setCategory(missing, Category.BACK)
        exercises.setArchived(missing, true)
        exercises.setRestSeconds(missing, 30)
        exercises.setColumns(missing, listOf(FieldType.REPS))
        assertNull(exercises.get(missing))
        assertEquals(0, count("exercise_columns"))
        assertTrue(library(includeArchived = true).isEmpty())
    }

    @Test
    fun archivedAreLeftOutUnlessAsked() = runBlocking {
        val a = make("A")
        val b = make("B")
        exercises.setArchived(a, true)
        assertEquals(listOf(b), library().map { it.exercise.id })
        assertEquals(listOf(a, b), library(includeArchived = true).map { it.exercise.id })
    }

    @Test
    fun archivingKeepsHistoryAndUnarchivingBringsItBack() = runBlocking {
        val a = make("A")
        useIn(a, 1_000)
        exercises.setArchived(a, true)
        val archived = library(includeArchived = true).single()
        assertTrue(archived.exercise.archived)
        assertTrue(archived.hasHistory)
        assertEquals(1_000L, archived.lastUsedAt)
        assertTrue(library().isEmpty())
        exercises.setArchived(a, false)
        assertEquals(a, library().single().exercise.id)
        assertFalse(exercises.get(a)!!.archived)
    }

    @Test
    fun renameCoversBlankTakenSameNameAndNormal() = runBlocking {
        val a = make("Bench Press")
        val b = make("Squat")
        assertEquals(NameResult.Blank, exercises.rename(a, "   "))
        assertEquals(NameResult.Taken, exercises.rename(a, " squat "))
        assertEquals("Bench Press", exercises.get(a)!!.name)
        assertEquals(NameResult.Ok, exercises.rename(a, "BENCH press"))
        assertEquals("BENCH press", exercises.get(a)!!.name)
        assertEquals(NameResult.Ok, exercises.rename(a, "  Flat Bench  "))
        assertEquals("Flat Bench", exercises.get(a)!!.name)
        assertEquals("Squat", exercises.get(b)!!.name)
    }

    @Test
    fun setCategoryMovesTheExercise() = runBlocking {
        val a = make("A", Category.CHEST)
        exercises.setCategory(a, Category.BACK)
        assertEquals(Category.BACK, exercises.get(a)!!.category)
    }

    @Test
    fun deleteWithHistoryIsRefused() = runBlocking {
        val a = make("A")
        useIn(a, 1_000)
        assertFalse(exercises.delete(a))
        assertNotNull(exercises.get(a))
        assertEquals(wr, exercises.get(a)!!.columns)
    }

    @Test
    fun deleteWithOnlyTheActiveWorkoutIsRefused() = runBlocking {
        val a = make("A")
        useIn(a, 1_000, finish = false)
        assertFalse(exercises.delete(a))
        assertNotNull(exercises.get(a))
    }

    @Test
    fun deleteWithoutHistoryRemovesExerciseAndColumns() = runBlocking {
        val a = make("A")
        assertTrue(exercises.delete(a))
        assertNull(exercises.get(a))
        assertEquals(0, count("exercise_columns"))
    }

    @Test
    fun deleteRemovesTheExerciseFromRoutines() = runBlocking {
        val a = make("A")
        val b = make("B")
        val sql = db.openHelper.writableDatabase
        sql.execSQL("INSERT INTO routines (id, name, position, createdAt) VALUES (1, 'Push', 0, 0)")
        sql.execSQL("INSERT INTO routine_exercises (routineId, exerciseId, position, setCount) VALUES (1, $a, 0, 3)")
        sql.execSQL("INSERT INTO routine_exercises (routineId, exerciseId, position, setCount) VALUES (1, $b, 1, 3)")
        assertTrue(exercises.delete(a))
        assertEquals(1, count("routine_exercises"))
        assertEquals(1, count("routine_exercises WHERE exerciseId = $b"))
    }

    @Test
    fun restSecondsTakesNumberZeroAndNull() = runBlocking {
        val a = make("A")
        assertNull(exercises.get(a)!!.restSeconds)
        exercises.setRestSeconds(a, 90)
        assertEquals(90, exercises.get(a)!!.restSeconds)
        exercises.setRestSeconds(a, 0)
        assertEquals(0, exercises.get(a)!!.restSeconds)
        exercises.setRestSeconds(a, null)
        assertNull(exercises.get(a)!!.restSeconds)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { exercises.setRestSeconds(a, -1) }
        }
        assertNull(exercises.get(a)!!.restSeconds)
    }

    @Test
    fun setColumnsReordersAndReplaces() = runBlocking {
        val a = make("A")
        exercises.setColumns(a, listOf(FieldType.RPE, FieldType.REPS, FieldType.DISTANCE))
        assertEquals(listOf(FieldType.RPE, FieldType.REPS, FieldType.DISTANCE), exercises.get(a)!!.columns)
        exercises.setColumns(a, listOf(FieldType.REPS))
        assertEquals(listOf(FieldType.REPS), exercises.get(a)!!.columns)
    }

    @Test
    fun setColumnsRejectsBadListsAndChangesNothing() = runBlocking {
        val a = make("A")
        val six = listOf(
            FieldType.WEIGHT, FieldType.REPS, FieldType.DISTANCE,
            FieldType.DURATION, FieldType.SPEED, FieldType.RPE,
        )
        for (bad in listOf(emptyList(), six, listOf(FieldType.REPS, FieldType.REPS))) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { exercises.setColumns(a, bad) }
            }
        }
        assertEquals(wr, exercises.get(a)!!.columns)
    }

    @Test
    fun setColumnsLeavesLoggedValuesInPlace() = runBlocking {
        val a = make("A")
        val workoutId = useIn(a, 1_000)
        val setId = workouts.getWorkout(workoutId)!!.exercises.single().sets.single().id
        workouts.setField(setId, FieldType.WEIGHT, 80.0)

        exercises.setColumns(a, listOf(FieldType.RPE, FieldType.DISTANCE))

        val set = workouts.getWorkout(workoutId)!!.exercises.single().sets.single()
        assertEquals(80.0, set.values.weightKg!!, 0.0)
        assertEquals(5, set.values.reps)
        assertTrue(set.done)
    }

    private fun count(tableAndWhere: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $tableAndWhere").use {
            it.moveToFirst()
            it.getInt(0)
        }
}
