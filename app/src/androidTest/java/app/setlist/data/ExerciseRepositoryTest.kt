package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.BuiltInExercises
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.db.SetlistDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExerciseRepositoryTest {
    private lateinit var db: SetlistDatabase
    private lateinit var exercises: ExerciseRepository

    @Before
    fun setUp() {
        db = TestSupport.inMemoryDatabase()
        exercises = ExerciseRepository(db, FakeClock())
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
}
