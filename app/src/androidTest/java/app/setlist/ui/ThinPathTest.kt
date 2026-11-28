package app.setlist.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The M0 thin path, end to end through the real app and database. */
@RunWith(AndroidJUnit4::class)
class ThinPathTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun reset() = TestSupport.resetApp()

    @Test
    fun startLogOneSetFinishAndSeeItInHistory() {
        ActivityScenario.launch(MainActivity::class.java).use {
            // Four tabs, Home first.
            compose.onNodeWithTag(TestTags.TAB_HOME).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.TAB_HISTORY).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.TAB_PROGRESS).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.TAB_SETTINGS).assertIsDisplayed()
            compose.onNodeWithText("Start workout").assertIsDisplayed()

            // Start a workout and add the hard-coded exercise.
            compose.onNodeWithTag(TestTags.START_WORKOUT).performClick()
            compose.waitForTag(TestTags.ADD_EXERCISE)
            compose.onNodeWithTag(TestTags.ADD_EXERCISE).performClick()
            compose.waitForTag(TestTags.pickerItem("Bench Press"))
            compose.onNodeWithTag(TestTags.pickerItem("Bench Press")).performClick()
            val weight = TestTags.setField(0, 0, "WEIGHT")
            val reps = TestTags.setField(0, 0, "REPS")
            val done = TestTags.setDone(0, 0)
            compose.waitForTag(weight)
            compose.onNodeWithText("Bench Press").assertIsDisplayed()

            // An empty row cannot be ticked.
            compose.onNodeWithTag(done).assertIsNotEnabled()

            // Type Weight x Reps. The values are in the database before any tick.
            compose.onNodeWithTag(weight).performTextInput("60")
            compose.onNodeWithTag(reps).performTextInput("8")
            compose.waitForIdle()
            val active = runBlocking {
                container.writes.drain()
                val id = container.workouts.getActiveWorkout()!!.id
                container.workouts.observeWorkout(id).first()!!
            }
            val typed = active.exercises.single().sets.single()
            assertEquals(60.0, typed.values.weightKg!!, 0.0)
            assertEquals(8, typed.values.reps)
            assertEquals(false, typed.done)

            // Tick it and finish.
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithTag(done).assertIsEnabled() }.isSuccess
            }
            compose.onNodeWithTag(done).performClick()
            compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()

            // The summary appears; Done leaves it, and the finished workout is listed in History.
            compose.waitForTag(TestTags.SUMMARY_DONE)
            compose.onNodeWithTag(TestTags.SUMMARY_DONE).performClick()
            compose.waitForTag(TestTags.TAB_HISTORY)
            compose.onNodeWithTag(TestTags.TAB_HISTORY).performClick()
            compose.waitForTag(TestTags.HISTORY_ITEM)
            compose.waitFor(hasText(active.workout.name))
            compose.onNodeWithText("1 exercise", substring = true).assertIsDisplayed()
        }

        runBlocking {
            assertNull(container.workouts.getActiveWorkout())
            val finished = container.workouts.finishedWorkouts.first().single()
            val set = container.workouts.observeWorkout(finished.id).first()!!.exercises.single().sets.single()
            assertEquals(60.0, set.values.weightKg!!, 0.0)
            assertEquals(8, set.values.reps)
            assertEquals(true, set.done)
        }
    }

    @Test
    fun aWorkoutWithNothingTickedCannotBeFinished() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithTag(TestTags.START_WORKOUT).performClick()
            compose.waitForTag(TestTags.WORKOUT_FINISH)
            compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
            compose.waitFor(hasText("Nothing to finish yet"))
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()

            // Closing the view keeps the workout running: Home offers to resume it.
            compose.onNodeWithTag(TestTags.WORKOUT_CLOSE).performClick()
            compose.waitForTag(TestTags.ACTIVE_WORKOUT_BAR)
            compose.onNodeWithText("Resume workout").assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ACTIVE_WORKOUT_BAR).performClick()
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
        }
    }
}
