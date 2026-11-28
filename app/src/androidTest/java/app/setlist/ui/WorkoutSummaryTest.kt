package app.setlist.ui

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
    private companion object {
        const val THREE_BUTTON_OVERLAY = "com.android.internal.systemui.navbar.threebutton"
        const val GESTURAL_OVERLAY = "com.android.internal.systemui.navbar.gestural"
    }

    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    private var threeButtonEnabled = false

    @After
    fun resetFontScale() {
        shell("settings put system font_scale 1.0")
        if (threeButtonEnabled) shell("cmd overlay enable $GESTURAL_OVERLAY")
    }

    /** Switches this emulator to three-button navigation when the image has the overlay; false if not. */
    private fun useThreeButtonNavigation(): Boolean {
        if (THREE_BUTTON_OVERLAY !in shellOutput("cmd overlay list")) return false
        shell("cmd overlay enable $THREE_BUTTON_OVERLAY")
        threeButtonEnabled = true
        return true
    }

    private fun shellOutput(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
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

    /** Read through the repository's reader, which does not go through the write queue. */
    private fun finishedId(): Long = runBlocking { container.workouts.finishedWorkouts.first().first().id }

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
            // The workout was stored before the summary appeared: read it right away through the
            // repository's reader, with no draining of the write queue first.
            val storedId = finishedId()
            assertTrue(runBlocking { container.workouts.getWorkout(storedId)!!.workout.finishedAt } != null)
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
            val lb = "1,058.22" // 480 kg, grouped in thousands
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

    private fun navigationBarInset(scenario: ActivityScenario<MainActivity>): Int {
        var inset = 0
        scenario.onActivity {
            inset = ViewCompat.getRootWindowInsets(it.window.decorView)
                ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        }
        return inset
    }

    /**
     * Done sits above the navigation bar and no more than 24 dp above it (a doubled inset
     * would fail). With three-button navigation the inset must be greater than zero, so
     * the check cannot pass vacuously.
     */
    private fun doneAboveNavigationBar(scenario: ActivityScenario<MainActivity>, threeButton: Boolean) {
        if (threeButton) compose.waitUntil(15_000) { navigationBarInset(scenario) > 0 }
        val inset = navigationBarInset(scenario)
        if (threeButton) assertTrue("navigation bar inset must be > 0", inset > 0)
        var density = 1f
        scenario.onActivity { density = it.resources.displayMetrics.density }
        val rootHeight = compose.onRoot().fetchSemanticsNode().boundsInRoot.height
        val done = compose.onNodeWithTag(TestTags.SUMMARY_DONE).fetchSemanticsNode().boundsInRoot
        val line = rootHeight - inset
        assertTrue("Done bottom ${done.bottom} must be above $line", done.bottom <= line + 0.5f)
        assertTrue(
            "Done bottom ${done.bottom} must be within 24 dp of $line",
            done.bottom >= line - 24 * density - 0.5f,
        )
    }

    @Test
    fun doneIsAboveTheNavigationBar() {
        val threeButton = useThreeButtonNavigation()
        lifting()
        launch { scenario ->
            finishThroughUi()
            doneAboveNavigationBar(scenario, threeButton)
        }
    }

    @Test
    fun doneIsAboveTheNavigationBarAt130PercentFontScale() {
        val threeButton = useThreeButtonNavigation()
        shell("settings put system font_scale 1.3")
        lifting()
        launch { scenario ->
            compose.waitUntil(10_000) {
                var scale = 0f
                scenario.onActivity { scale = it.resources.configuration.fontScale }
                scale > 1.29f
            }
            finishThroughUi()
            doneAboveNavigationBar(scenario, threeButton)
        }
    }

    @Test
    fun aPaceExerciseNamesItsBestSpeedRecordAsPace() {
        runBlocking {
            container.writes.run {
                container.exercises.setColumns(
                    exerciseId("Running"),
                    listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.PACE),
                )
            }
        }
        seedEarlier("Running", FieldType.DISTANCE to 5000.0, FieldType.DURATION to 1800.0)
        seedActive("Running", FieldType.DISTANCE to 5000.0, FieldType.DURATION to 1500.0)
        launch {
            finishThroughUi()
            compose.waitForTag(TestTags.summaryRecord(0))
            compose.onNodeWithTag(TestTags.summaryRecord(0)).assertTextContains("Running: best pace, 5:00 min/km")
        }
    }

    @Test
    fun largeTotalsAreGroupedInThousands() {
        seedActive("Bench Press", FieldType.WEIGHT to 2469.1, FieldType.REPS to 5.0)
        launch {
            finishThroughUi()
            compose.onNodeWithTag(TestTags.SUMMARY_VOLUME).assertTextContains("12,345.5 kg", substring = true)
        }
    }

    @Test
    fun liftingAndRunningTogetherUseTheWeightComparison() {
        runBlocking {
            container.writes.run {
                val workouts = container.workouts
                val id = workouts.startWorkout()
                workouts.addExercise(id, exerciseId("Bench Press"))
                workouts.addExercise(id, exerciseId("Running"))
                val cards = workouts.getWorkout(id)!!.exercises
                val bench = cards[0].sets.single().id
                workouts.setField(bench, FieldType.WEIGHT, 60.0)
                workouts.setField(bench, FieldType.REPS, 8.0)
                workouts.setDone(bench, true)
                val run = cards[1].sets.single().id
                workouts.setField(run, FieldType.DISTANCE, 5000.0)
                workouts.setField(run, FieldType.DURATION, 1500.0)
                workouts.setDone(run, true)
            }
        }
        launch {
            finishThroughUi()
            compose.onNodeWithTag(TestTags.SUMMARY_COMPARISON)
                .assertTextContains(Comparison.line(480.0, 5000.0)!!)
            compose.onNodeWithTag(TestTags.SUMMARY_VOLUME).assertTextContains("480 kg", substring = true)
            compose.onNodeWithTag(TestTags.SUMMARY_DISTANCE).assertTextContains("5.00 km", substring = true)
        }
    }

    @Test
    fun aDistanceBehindAnExerciseWithoutADistanceColumnIsNotCounted() {
        val id = seedActive("Running", FieldType.DISTANCE to 5000.0, FieldType.DURATION to 1500.0)
        runBlocking {
            container.writes.run {
                container.exercises.setColumns(exerciseId("Running"), listOf(FieldType.DURATION, FieldType.SPEED))
            }
        }
        // The stored set still has its distance: the test proves the column rule, not a cleared value.
        val card = runBlocking { container.workouts.getWorkout(id)!!.exercises.single() }
        assertTrue(FieldType.DISTANCE !in card.columns)
        assertEquals(5000.0, card.sets.single().values.distanceM!!, 0.0)
        launch {
            finishThroughUi()
            assertTrue(!exists(TestTags.SUMMARY_DISTANCE))
            assertTrue(!exists(TestTags.SUMMARY_COMPARISON))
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
