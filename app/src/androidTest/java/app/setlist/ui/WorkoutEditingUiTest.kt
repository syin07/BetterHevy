package app.setlist.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.data.model.WorkoutDetail
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Editing a workout in progress: reorder, remove, swipe-delete, untick, rename, discard (SAN-185). */
@RunWith(AndroidJUnit4::class)
class WorkoutEditingUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container
    private var workoutId = 0L

    @Before
    fun setUp() {
        TestSupport.resetApp()
        runBlocking {
            workoutId = container.workouts.startWorkout()
            for (name in listOf("Bench Press", "Squat", "Deadlift")) {
                container.workouts.addExercise(workoutId, container.exercises.findByName(name)!!.id)
            }
        }
    }

    private fun detail(): WorkoutDetail = runBlocking {
        container.writes.drain()
        container.workouts.getWorkout(workoutId)!!
    }

    private fun storedNames() = detail().exercises.map { it.name }

    private fun openWorkout(waitForCards: Boolean = true) {
        compose.onNodeWithTag(TestTags.START_WORKOUT).performClick() // reads "Resume workout"
        compose.waitForTag(TestTags.WORKOUT_SCREEN)
        if (waitForCards) compose.waitForTag(TestTags.exerciseTitle(0))
    }

    private fun titleText(index: Int): String =
        compose.onNodeWithTag(TestTags.exerciseTitle(index)).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun waitForTitles(vararg names: String) {
        compose.waitUntil(5_000) {
            names.indices.all { i ->
                compose.onAllNodes(hasTestTag(TestTags.exerciseTitle(i))).fetchSemanticsNodes().isNotEmpty() &&
                    titleText(i) == names[i]
            }
        }
    }

    private fun fieldText(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun tickFirstSet(exerciseIndex: Int, weight: Double) = runBlocking {
        val setId = detail().exercises[exerciseIndex].sets.first().id
        container.writes.run {
            container.workouts.setField(setId, FieldType.WEIGHT, weight)
            container.workouts.setDone(setId, true)
        }
    }

    private fun openCardMenu(index: Int) {
        compose.onNodeWithTag(TestTags.exerciseMenu(index)).performClick()
    }

    @Test
    fun moveDownAndMoveUpChangeTheOrder() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            openCardMenu(0)
            compose.onNodeWithTag(TestTags.MENU_MOVE_UP).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.MENU_MOVE_DOWN).assertIsEnabled().performClick()
            waitForTitles("Squat", "Bench Press", "Deadlift")
            assertEquals(listOf("Squat", "Bench Press", "Deadlift"), storedNames())

            openCardMenu(2)
            compose.onNodeWithTag(TestTags.MENU_MOVE_DOWN).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.MENU_MOVE_UP).performClick()
            waitForTitles("Squat", "Deadlift", "Bench Press")
            assertEquals(listOf("Squat", "Deadlift", "Bench Press"), storedNames())
        }
    }

    @Test
    fun draggingTheHandlePastTheNextCardReordersIt() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            compose.onNodeWithTag(TestTags.dragHandle(0)).performTouchInput {
                down(center)
                repeat(16) { moveBy(Offset(0f, 45f)) }
                up()
            }
            waitForTitles("Squat", "Bench Press", "Deadlift")
            assertEquals(listOf("Squat", "Bench Press", "Deadlift"), storedNames())
            // Positions are stored as 0..n-1.
            assertEquals(listOf(0, 1, 2), detail().exercises.map { it.position })
        }
    }

    @Test
    fun removingACardWithTickedSetsAsksFirst() {
        tickFirstSet(0, 60.0)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            openCardMenu(0)
            compose.onNodeWithTag(TestTags.MENU_REMOVE_EXERCISE).performClick()
            compose.onNodeWithText("Remove Bench Press?").assertExists()
            compose.onNodeWithText("Its 1 completed set will be deleted.").assertExists()
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasText("Remove Bench Press?"))
            assertEquals(listOf("Bench Press", "Squat", "Deadlift"), storedNames())

            openCardMenu(0)
            compose.onNodeWithTag(TestTags.MENU_REMOVE_EXERCISE).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            waitForTitles("Squat", "Deadlift")
            assertEquals(listOf("Squat", "Deadlift"), storedNames())
        }
    }

    @Test
    fun removingACardWithoutTickedSetsHappensAtOnce() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            openCardMenu(1)
            compose.onNodeWithTag(TestTags.MENU_REMOVE_EXERCISE).performClick()
            waitForTitles("Bench Press", "Deadlift")
            assertEquals(listOf("Bench Press", "Deadlift"), storedNames())
        }
    }

    @Test
    fun swipingARowLeftDeletesItAndTheRowsBelowKeepTheirText() {
        runBlocking {
            val cardId = detail().exercises[0].id
            container.writes.run {
                container.workouts.addSet(cardId)
                container.workouts.addSet(cardId)
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val weight = { set: Int -> TestTags.setField(0, set, "WEIGHT") }
            compose.waitForTag(weight(2))
            compose.onNodeWithTag(weight(0)).performTextInput("10")
            compose.onNodeWithTag(weight(1)).performTextInput("20")
            compose.onNodeWithTag(weight(2)).performTextInput("30")
            compose.waitForIdle()

            compose.onNodeWithTag(TestTags.setRow(0, 1)).performTouchInput { swipeLeft() }
            compose.waitUntilGone(hasTestTag(TestTags.setRow(0, 2)))

            compose.waitUntil(5_000) { fieldText(weight(0)) == "10" && fieldText(weight(1)) == "30" }
            val stored = detail().exercises[0].sets
            assertEquals(2, stored.size)
            assertEquals(listOf(10.0, 30.0), stored.map { it.values[FieldType.WEIGHT] })
            assertEquals(listOf(0, 1), stored.map { it.position })
        }
    }

    @Test
    fun untickingKeepsTheValuesAndATickedRowCanBeEdited() {
        tickFirstSet(0, 50.0)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val weight = TestTags.setField(0, 0, "WEIGHT")
            compose.waitForTag(weight)
            compose.waitUntil(5_000) { fieldText(weight) == "50" }

            // Edit while ticked.
            compose.onNodeWithTag(weight).performTextClearance()
            compose.onNodeWithTag(weight).performTextInput("55")
            compose.waitForIdle()
            assertEquals(55.0, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)
            assertTrue(detail().exercises[0].sets[0].done)

            // Untick: done is off, the value stays.
            compose.onNodeWithTag(TestTags.setDone(0, 0)).performClick()
            compose.waitForIdle()
            val set = detail().exercises[0].sets[0]
            assertFalse(set.done)
            assertEquals(55.0, set.values[FieldType.WEIGHT]!!, 0.0)
            compose.waitUntil(5_000) { fieldText(weight) == "55" }
        }
    }

    @Test
    fun renamingTheWorkoutShowsAndStoresTheNewName() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.onNodeWithTag(TestTags.WORKOUT_TITLE).performClick()
            compose.waitForTag(TestTags.RENAME_FIELD)

            // A blank name cannot be saved.
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextClearance()
            compose.onNodeWithTag(TestTags.CONFIRM).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextInput("   ")
            compose.onNodeWithTag(TestTags.CONFIRM).assertIsNotEnabled()

            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextClearance()
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextInput("  Push day  ")
            compose.onNodeWithTag(TestTags.CONFIRM).assertIsEnabled().performClick()
            compose.waitFor(hasText("Push day"))
            assertEquals("Push day", detail().workout.name)

            // Cancel leaves the name alone.
            compose.onNodeWithTag(TestTags.WORKOUT_TITLE).performClick()
            compose.waitForTag(TestTags.RENAME_FIELD)
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextClearance()
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextInput("Other")
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.RENAME_FIELD))
            assertEquals("Push day", detail().workout.name)
        }
    }

    @Test
    fun discardingAsksAndThenDeletesTheWorkout() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.onNodeWithTag(TestTags.WORKOUT_OVERFLOW).performClick()
            compose.onNodeWithTag(TestTags.MENU_DISCARD_WORKOUT).performClick()
            compose.onNodeWithText("Discard workout?").assertExists()
            compose.onNodeWithText("Everything logged in it will be deleted.").assertExists()

            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasText("Discard workout?"))
            assertEquals(3, detail().exercises.size)

            compose.onNodeWithTag(TestTags.WORKOUT_OVERFLOW).performClick()
            compose.onNodeWithTag(TestTags.MENU_DISCARD_WORKOUT).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitFor(hasText("Start workout"))
            runBlocking {
                container.writes.drain()
                assertNull(container.workouts.getActiveWorkout())
                assertNull(container.workouts.getWorkout(workoutId))
            }
        }
    }

    @Test
    fun finishingWithNothingTickedOffersDiscard() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
            compose.onNodeWithText("Nothing to finish yet").assertExists()
            compose.onNodeWithTag(TestTags.FINISH_DISCARD).performClick()
            compose.onNodeWithText("Discard workout?").assertExists()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitFor(hasText("Start workout"))
            runBlocking {
                container.writes.drain()
                assertNull(container.workouts.getWorkout(workoutId))
            }
        }
    }
}
