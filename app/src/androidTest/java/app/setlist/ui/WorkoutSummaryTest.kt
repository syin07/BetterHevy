package app.setlist.ui

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.Comparison
import app.setlist.core.DistanceUnit
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** The summary after finishing a workout (PRD 4.8), reached through the real finish flow. */
@RunWith(AndroidJUnit4::class)
class WorkoutSummaryTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    @After
    fun resetFontScale() {
        shell("settings put system font_scale 1.0")
    }

    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    private fun exerciseId(name: String): Long = runBlocking { container.exercises.findByName(name)!!.id }

    /** Starts the active workout with one ticked set of [exercise]; [values] are SI. */
    private fun seedActive(exercise: String, vararg values: Pair<FieldType, Double>) = runBlocking {
        container.writes.run {
            val workouts = container.workouts
            val id = workouts.startWorkout()
            workouts.addExercise(id, exerciseId(exercise))
            val set = workouts.getWorkout(id)!!.exercises.single().sets.single()
            values.forEach { (field, v) -> workouts.setField(set.id, field, v) }
            workouts.setDone(set.id, true)
            id
        }
    }

    /** An earlier, already finished workout, three days back. */
    private fun seedEarlier(exercise: String, vararg values: Pair<FieldType, Double>) = runBlocking {
        val id = seedActive(exercise, *values)
        container.writes.run {
            container.workouts.finishWorkout(id)
            val start = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(3)
            assertTrue(container.workouts.setWorkoutTimes(id, start, start + TimeUnit.HOURS.toMillis(1)))
        }
    }

    private fun lifting() = seedActive("Bench Press", FieldType.WEIGHT to 60.0, FieldType.REPS to 8.0)

    private fun run5k() = seedActive("Running", FieldType.DISTANCE to 5000.0, FieldType.DURATION to 1500.0)

    private fun finishThroughUi() {
        compose.waitForTag(TestTags.ACTIVE_WORKOUT_BAR)
        compose.onNodeWithTag(TestTags.ACTIVE_WORKOUT_BAR).performClick()
        compose.waitForTag(TestTags.WORKOUT_FINISH)
        compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
        compose.waitForTag(TestTags.CONFIRM)
        compose.onNodeWithTag(TestTags.CONFIRM).performClick()
        compose.waitForTag(TestTags.SUMMARY_SCREEN)
        compose.waitForTag(TestTags.SUMMARY_DONE)
    }

    private fun finishedId(): Long = runBlocking {
        container.writes.drain()
        container.workouts.finishedWorkouts.first().first().id
    }

    private fun exists(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { block(it) }
    }

    private fun waitHome() = compose.waitForTag(TestTags.START_WORKOUT)

    private fun pressBack(scenario: ActivityScenario<MainActivity>) {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    @Test
    fun liftingSummaryShowsNameDurationSetsVolumeAndComparison() {
        lifting()
        val name = runBlocking { container.workouts.getActiveWorkout()!!.name }
        launch {
            finishThroughUi()
            compose.onNodeWithTag(TestTags.SUMMARY_NAME).assertTextContains(name)
            compose.onNodeWithText("Workout complete").assertIsDisplayed()
            // Finished a moment ago, so under a minute.
            compose.onNodeWithTag(TestTags.SUMMARY_DURATION).assertTextContains(" s", substring = true)
            // Shortened to a typical length: the shared formatter gives "45 min".
            val id = finishedId()
            runBlocking {
                container.writes.run {
                    val now = System.currentTimeMillis()
                    container.workouts.setWorkoutTimes(id, now - TimeUnit.MINUTES.toMillis(46), now - TimeUnit.MINUTES.toMillis(1))
                }
            }
            compose.waitFor(hasText("45 min", substring = true))
            compose.onNodeWithTag(TestTags.SUMMARY_SETS).assertTextContains("1")
            compose.onNodeWithTag(TestTags.SUMMARY_VOLUME).assertTextContains("480 kg", substring = true)
            assertTrue(!exists(TestTags.SUMMARY_DISTANCE))
            compose.onNodeWithTag(TestTags.SUMMARY_COMPARISON)
                .assertTextContains(Comparison.line(480.0, 0.0)!!)
            // Done is a real touch target and in view without scrolling.
            compose.onNodeWithTag(TestTags.SUMMARY_DONE).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            // The workout was stored before the summary appeared.
            assertEquals(1, runBlocking { container.workouts.finishedWorkouts.first().size })
        }
    }

    @Test
    fun aRunShowsDistanceAndNoVolume() {
        run5k()
        launch {
            finishThroughUi()
            compose.onNodeWithTag(TestTags.SUMMARY_DISTANCE).assertTextContains("5.00 km", substring = true)
            assertTrue(!exists(TestTags.SUMMARY_VOLUME))
            compose.onNodeWithTag(TestTags.SUMMARY_COMPARISON)
                .assertTextContains(Comparison.line(0.0, 5000.0)!!)
        }
    }

    @Test
    fun aBrokenRecordIsCountedAndListed() {
        seedEarlier("Bench Press", FieldType.WEIGHT to 60.0, FieldType.REPS to 5.0)
        seedActive("Bench Press", FieldType.WEIGHT to 67.5, FieldType.REPS to 5.0)
        launch {
            finishThroughUi()
            compose.waitForTag(TestTags.SUMMARY_RECORDS)
            compose.onNodeWithTag(TestTags.SUMMARY_RECORD_COUNT).assertTextContains("1", substring = true)
            compose.onNodeWithTag(TestTags.summaryRecord(0))
                .assertTextContains("Bench Press: heaviest weight, 67.5 kg")
        }
    }

    @Test
    fun noRecordsLeavesTheSectionOut() {
        lifting()
        launch {
            finishThroughUi()
            assertTrue(!exists(TestTags.SUMMARY_RECORDS))
        }
    }

    @Test
    fun poundsAndMilesAreShownWhenChosen() {
        runBlocking {
            container.writes.run {
                container.settings.setWeightUnit(WeightUnit.LB)
                container.settings.setDistanceUnit(DistanceUnit.MI)
            }
        }
        val imperial = UnitPrefs(WeightUnit.LB, DistanceUnit.MI)
        lifting()
        launch {
            finishThroughUi()
            val lb = FieldCodec.format(FieldType.WEIGHT, 480.0, imperial)
            compose.onNodeWithTag(TestTags.SUMMARY_VOLUME).assertTextContains("$lb lb", substring = true)
        }
        val firstId = finishedId()
        runBlocking { container.writes.run { container.workouts.deleteWorkout(firstId) } }
        run5k()
        launch {
            finishThroughUi()
            val mi = FieldCodec.format(FieldType.DISTANCE, 5000.0, imperial)
            compose.onNodeWithTag(TestTags.SUMMARY_DISTANCE).assertTextContains("$mi mi", substring = true)
        }
    }

    @Test
    fun doneGoesToHomeAndBackDoesNotReturn() {
        lifting()
        launch { scenario ->
            finishThroughUi()
            compose.onNodeWithTag(TestTags.SUMMARY_DONE).performClick()
            waitHome()
            compose.waitUntilGone(hasTestTag(TestTags.SUMMARY_SCREEN))
            // Back from Home leaves the app. Nothing is asked of Compose after the activity
            // has finished: the scenario's state is the only thing checked.
            pressBack(scenario)
            val deadline = System.currentTimeMillis() + 10_000
            while (scenario.state != Lifecycle.State.DESTROYED && System.currentTimeMillis() < deadline) {
                Thread.sleep(100)
            }
            assertEquals(Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    @Test
    fun systemBackOnTheSummaryGoesToHome() {
        lifting()
        launch { scenario ->
            finishThroughUi()
            pressBack(scenario)
            waitHome()
            compose.waitUntilGone(hasTestTag(TestTags.SUMMARY_SCREEN))
            assertTrue(!exists(TestTags.WORKOUT_SCREEN))
        }
    }

    @Test
    fun theSummarySurvivesRecreation() {
        lifting()
        launch { scenario ->
            finishThroughUi()
            scenario.recreate()
            compose.waitForTag(TestTags.SUMMARY_VOLUME)
            compose.onNodeWithTag(TestTags.SUMMARY_VOLUME).assertTextContains("480 kg", substring = true)
            compose.onNodeWithTag(TestTags.SUMMARY_DONE).assertIsDisplayed()
        }
    }

    @Test
    fun reopeningTheAppDoesNotShowTheSummaryAgain() {
        lifting()
        val first = ActivityScenario.launch(MainActivity::class.java)
        finishThroughUi()
        first.close()
        launch {
            waitHome()
            assertTrue(!exists(TestTags.SUMMARY_SCREEN))
        }
    }

    @Test
    fun aWorkoutThatDisappearsLeavesForHome() {
        lifting()
        launch {
            finishThroughUi()
            val id = finishedId()
            runBlocking { container.writes.run { container.workouts.deleteWorkout(id) } }
            waitHome()
            compose.waitUntilGone(hasTestTag(TestTags.SUMMARY_SCREEN))
        }
    }

    @Test
    fun nothingIsCutOffAt130PercentFontScale() {
        shell("settings put system font_scale 1.3")
        seedEarlier("Bench Press", FieldType.WEIGHT to 60.0, FieldType.REPS to 5.0)
        seedActive("Bench Press", FieldType.WEIGHT to 67.5, FieldType.REPS to 5.0)
        launch { scenario ->
            compose.waitUntil(10_000) {
                var scale = 0f
                scenario.onActivity { scale = it.resources.configuration.fontScale }
                scale > 1.29f
            }
            finishThroughUi()
            // Everything is reachable by scrolling and Done stays in view.
            compose.onNodeWithTag(TestTags.SUMMARY_COMPARISON).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag(TestTags.summaryRecord(0)).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag(TestTags.SUMMARY_DONE).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
    }
}
