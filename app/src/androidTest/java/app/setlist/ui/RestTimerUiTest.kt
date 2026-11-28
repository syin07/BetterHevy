package app.setlist.ui

import android.app.PendingIntent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.AppContainer
import app.setlist.FakeClock
import app.setlist.MainActivity
import app.setlist.SetlistApp
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.platform.AlarmSetter
import app.setlist.ui.common.TestTags
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private class FakeAlarms : AlarmSetter {
    val exactAt = mutableListOf<Long>()
    @Volatile var cancels = 0
    override fun canScheduleExact() = true
    override fun setExact(atMillis: Long, pending: PendingIntent) { exactAt += atMillis }
    override fun setInexact(atMillis: Long, pending: PendingIntent) { exactAt += atMillis }
    override fun cancel(pending: PendingIntent) { cancels++ }
}

/** The rest timer on the workout screen (SAN-187), with a fake clock and fake alarms. */
@RunWith(AndroidJUnit4::class)
class RestTimerUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: SetlistApp get() = TestSupport.app
    private val clock = FakeClock()
    private val alarms = FakeAlarms()
    private var vibrations = 0
    private lateinit var original: AppContainer
    private val container get() = app.container
    private var workoutId = 0L

    @Before
    fun setUp() {
        original = app.container
        // The original container's collector would end this test's rest (no active workout yet).
        original.restTimer.stop()
        // Same database, but a clock the test moves and an alarm seam that never reaches AlarmManager.
        app.container = AppContainer(
            app,
            database = original.database,
            clock = clock,
            restAlarms = alarms,
            restVibrate = { vibrations++ },
        )
        TestSupport.resetApp()
        runBlocking {
            workoutId = container.workouts.startWorkout()
            val bench = container.workouts.addExercise(workoutId, container.exercises.findByName("Bench Press")!!.id, 2)
            val run = container.workouts.addExercise(workoutId, container.exercises.findByName("Running")!!.id, 1)
            val detail = container.workouts.getWorkout(workoutId)!!
            container.writes.run {
                for (set in detail.exercises.first { it.id == bench }.sets) {
                    container.workouts.setField(set.id, FieldType.WEIGHT, 50.0)
                    container.workouts.setField(set.id, FieldType.REPS, 5.0)
                }
                for (set in detail.exercises.first { it.id == run }.sets) {
                    container.workouts.setField(set.id, FieldType.DISTANCE, 1000.0)
                }
            }
        }
    }

    @After
    fun tearDown() {
        val mine = container
        try {
            // Only ever stop the container this test created: if set-up failed before
            // the swap, `mine` is the app's own container and must be left running.
            if (mine !== original) runBlocking { mine.restTimer.skip() }
        } finally {
            if (mine !== original) mine.appScope.cancel()
            app.container = original
            original.restTimer.onAppStart()
        }
    }

    private fun openWorkout() {
        compose.onNodeWithTag(TestTags.START_WORKOUT).performClick() // reads "Resume workout"
        compose.waitForTag(TestTags.WORKOUT_SCREEN)
        compose.waitForTag(TestTags.exerciseTitle(0))
    }

    private fun textOf(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun barShows(text: String) {
        compose.waitForTag(TestTags.REST_BAR)
        try {
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag(TestTags.REST_TIME)).fetchSemanticsNodes().isNotEmpty() &&
                    textOf(TestTags.REST_TIME) == text
            }
        } catch (e: Throwable) {
            val shown = runCatching { textOf(TestTags.REST_TIME) }.getOrDefault("(no bar)")
            throw AssertionError("expected the rest bar to read $text but it reads $shown", e)
        }
    }

    private fun noBar() {
        compose.waitUntilGone(hasTestTag(TestTags.REST_BAR))
    }

    /** Asserts the bar stays absent for a moment after the writes have landed. */
    private fun noBarStays() {
        runBlocking { container.writes.drain() }
        compose.waitForIdle()
        val end = System.currentTimeMillis() + 500
        while (System.currentTimeMillis() < end) {
            assertTrue(compose.onAllNodes(hasTestTag(TestTags.REST_BAR)).fetchSemanticsNodes().isEmpty())
            Thread.sleep(50)
        }
    }

    private fun stored() = runBlocking { container.settings.restCountdown() }

    private fun waitForStored(present: Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            if ((stored() != null) == present) return
            Thread.sleep(25)
        }
        throw AssertionError("stored countdown ${if (present) "never appeared" else "never went away"}")
    }

    private fun tick(exerciseIndex: Int, setIndex: Int) {
        val tag = TestTags.setDone(exerciseIndex, setIndex)
        compose.waitForTag(tag)
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(tag).assertIsEnabled() }.isSuccess }
        compose.onNodeWithTag(tag).performClick()
    }

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use(block)
    }

    @Test
    fun tickingAStrengthSetStartsTheBar() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        assertEquals(listOf(clock.now + 90_000), alarms.exactAt)
        compose.onNodeWithTag(TestTags.REST_PROGRESS).assertExists()
        for (tag in listOf(TestTags.REST_MINUS, TestTags.REST_PLUS, TestTags.REST_SKIP)) {
            val size = compose.onNodeWithTag(tag).fetchSemanticsNode().size
            assertTrue("$tag is at least 48 dp", size.height >= 48 * app.resources.displayMetrics.density - 1)
        }
        clock.advanceSeconds(30)
        barShows("1:00")
        val stored = stored()!!
        assertEquals(clock.now + 60_000, stored.endsAtMillis)
        assertEquals(90, stored.totalSeconds)
    }

    @Test
    fun aRunningExerciseStartsNoCountdown() = launch {
        openWorkout()
        tick(1, 0)
        runBlocking { container.writes.drain() }
        assertTrue(runBlocking { container.workouts.getWorkout(workoutId)!!.exercises[1].sets[0].done })
        noBarStays()
        assertNull(stored())
        assertTrue(alarms.exactAt.isEmpty())
    }

    @Test
    fun aRunningExerciseWithItsOwnValueStartsOne() = launch {
        runBlocking {
            container.writes.run { container.exercises.setRestSeconds(container.exercises.findByName("Running")!!.id, 45) }
        }
        openWorkout()
        tick(1, 0)
        barShows("0:45")
    }

    @Test
    fun aChangedDefaultIsUsed() = launch {
        runBlocking { container.writes.run { container.settings.setDefaultRestSeconds(45) } }
        openWorkout()
        tick(0, 0)
        barShows("0:45")
    }

    @Test
    fun anOffExerciseStartsNoneAndLeavesARunningOneAlone() = launch {
        runBlocking {
            container.writes.run { container.exercises.setRestSeconds(container.exercises.findByName("Running")!!.id, 0) }
        }
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        clock.advanceSeconds(20)
        barShows("1:10")
        tick(1, 0) // Off: the running countdown is untouched
        runBlocking { container.writes.drain() }
        barShows("1:10")
        assertEquals(1, alarms.exactAt.size)
    }

    @Test
    fun theMenuChoosesDefaultOffOrATime() = launch {
        openWorkout()
        compose.onNodeWithTag(TestTags.exerciseMenu(0)).performClick()
        compose.waitForTag(TestTags.MENU_REST_TIME)
        compose.onNodeWithTag(TestTags.MENU_REST_TIME).assertTextEquals("Rest time: 1:30")
        compose.onNodeWithTag(TestTags.MENU_REST_TIME).performClick()

        // A time: 1:30 + 15 s + 15 s.
        compose.waitForTag(TestTags.REST_DIALOG_PLUS)
        compose.onNodeWithTag(TestTags.REST_DIALOG_PLUS).performClick()
        compose.onNodeWithTag(TestTags.REST_DIALOG_PLUS).performClick()
        compose.onNodeWithTag(TestTags.REST_DIALOG_VALUE, useUnmergedTree = true).assertTextEquals("2:00")
        compose.onNodeWithTag(TestTags.REST_DIALOG_SAVE).performClick()
        compose.waitUntilGone(hasTestTag(TestTags.REST_DIALOG_SAVE))
        runBlocking { container.writes.drain() }
        assertEquals(120, runBlocking { container.exercises.findByName("Bench Press")!!.restSeconds })
        tick(0, 0)
        barShows("2:00")

        // The menu shows the choice; Off stores 0.
        compose.onNodeWithTag(TestTags.exerciseMenu(0)).performClick()
        compose.waitForTag(TestTags.MENU_REST_TIME)
        compose.waitUntil(5_000) { textOf(TestTags.MENU_REST_TIME) == "Rest time: 2:00" }
        compose.onNodeWithTag(TestTags.MENU_REST_TIME).performClick()
        compose.waitForTag(TestTags.REST_DIALOG_OFF)
        compose.onNodeWithTag(TestTags.REST_DIALOG_OFF).performClick()
        compose.onNodeWithTag(TestTags.REST_DIALOG_SAVE).performClick()
        compose.waitUntilGone(hasTestTag(TestTags.REST_DIALOG_SAVE))
        runBlocking { container.writes.drain() }
        assertEquals(0, runBlocking { container.exercises.findByName("Bench Press")!!.restSeconds })
        compose.onNodeWithTag(TestTags.exerciseMenu(0)).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(TestTags.MENU_REST_TIME)).fetchSemanticsNodes().isNotEmpty() &&
                textOf(TestTags.MENU_REST_TIME) == "Rest time: Off"
        }
        compose.onNodeWithTag(TestTags.MENU_REST_TIME).performClick()

        // Back to Default stores null; the dialog offers the time.
        compose.waitForTag(TestTags.REST_DIALOG_DEFAULT)
        compose.onNodeWithTag(TestTags.REST_DIALOG_DEFAULT).performClick()
        compose.onNodeWithTag(TestTags.REST_DIALOG_SAVE).performClick()
        compose.waitUntilGone(hasTestTag(TestTags.REST_DIALOG_SAVE))
        runBlocking { container.writes.drain() }
        assertNull(runBlocking { container.exercises.findByName("Bench Press")!!.restSeconds })
    }

    @Test
    fun cancelLeavesTheSettingAlone() = launch {
        openWorkout()
        compose.onNodeWithTag(TestTags.exerciseMenu(0)).performClick()
        compose.waitForTag(TestTags.MENU_REST_TIME)
        compose.onNodeWithTag(TestTags.MENU_REST_TIME).performClick()
        compose.waitForTag(TestTags.REST_DIALOG_OFF)
        compose.onNodeWithTag(TestTags.REST_DIALOG_OFF).performClick()
        compose.onNodeWithTag(TestTags.REST_DIALOG_CANCEL).performClick()
        compose.waitUntilGone(hasTestTag(TestTags.REST_DIALOG_SAVE))
        runBlocking { container.writes.drain() }
        assertNull(runBlocking { container.exercises.findByName("Bench Press")!!.restSeconds })
    }

    @Test
    fun minusPlusAndSkip() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        compose.onNodeWithTag(TestTags.REST_PLUS).performClick()
        barShows("1:45")
        assertEquals(clock.now + 105_000, alarms.exactAt.last())
        compose.onNodeWithTag(TestTags.REST_MINUS).performClick()
        compose.onNodeWithTag(TestTags.REST_MINUS).performClick()
        barShows("1:15")
        assertEquals(clock.now + 75_000, alarms.exactAt.last())

        val cancelsBefore = alarms.cancels
        compose.onNodeWithTag(TestTags.REST_SKIP).performClick()
        noBar()
        waitForStored(false)
        waitForCancelAfter(cancelsBefore)
        assertEquals(0, vibrations)
    }

    @Test
    fun minusNeverGoesBelowZeroAndEndsTheRest() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        clock.advanceSeconds(75)
        barShows("0:15")
        compose.onNodeWithTag(TestTags.REST_MINUS).performClick()
        noBar()
        waitForStored(false)
        waitUntilVibrations(1)
    }

    /** The stored keys go before the alarm is cancelled (same lock), so wait for the cancel. */
    private fun waitForCancelAfter(before: Int) {
        val end = System.currentTimeMillis() + 5_000
        while (alarms.cancels <= before && System.currentTimeMillis() < end) Thread.sleep(25)
        assertTrue("the alarm was not cancelled", alarms.cancels > before)
    }

    private fun waitUntilVibrations(count: Int) {
        val end = System.currentTimeMillis() + 5_000
        while (vibrations < count && System.currentTimeMillis() < end) Thread.sleep(25)
        assertEquals(count, vibrations)
        Thread.sleep(300)
        assertEquals("vibrated exactly $count time(s)", count, vibrations)
    }

    @Test
    fun runningOutVibratesOnceAndRemovesTheBar() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        clock.advanceSeconds(91)
        noBar()
        waitForStored(false)
        waitUntilVibrations(1)
    }

    @Test
    fun aSecondTickRestartsTheCountdown() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        clock.advanceSeconds(40)
        barShows("0:50")
        tick(0, 1)
        barShows("1:30")
        assertEquals(clock.now + 90_000, alarms.exactAt.last())
        assertEquals(2, alarms.exactAt.size)
    }

    @Test
    fun untickingDoesNotStartOne() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        compose.onNodeWithTag(TestTags.REST_SKIP).performClick()
        noBar()
        waitForStored(false)
        val starts = alarms.exactAt.size
        tick(0, 0) // unticks
        runBlocking { container.writes.drain() }
        assertTrue(!runBlocking { container.workouts.getWorkout(workoutId)!!.exercises[0].sets[0].done })
        noBarStays()
        assertNull(stored())
        assertEquals(starts, alarms.exactAt.size)
    }

    @Test
    fun theBarSurvivesRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openWorkout()
            tick(0, 0)
            barShows("1:30")
            clock.advanceSeconds(20)
            barShows("1:10")
            scenario.recreate()
            compose.waitForTag(TestTags.REST_BAR)
            barShows("1:10")
        }
    }

    @Test
    fun theBarSurvivesARelaunch() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            tick(0, 0)
            barShows("1:30")
        }
        clock.advanceSeconds(25)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            barShows("1:05")
        }
    }

    @Test
    fun aRestThatEndedWhileTheScreenWasGoneIsGoneWithoutAVibration() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            tick(0, 0)
            barShows("1:30")
        }
        clock.advanceSeconds(200)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            noBarStays()
            waitForStored(false)
        }
        assertEquals(0, vibrations)
    }

    @Test
    fun theBarShowsOnlyOnTheWorkoutScreen() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        compose.onNodeWithTag(TestTags.WORKOUT_CLOSE).performClick()
        compose.waitUntilGone(hasTestTag(TestTags.WORKOUT_SCREEN))
        compose.onAllNodes(hasTestTag(TestTags.REST_BAR)).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        assertNotNull(stored())
    }

    @Test
    fun finishingTheWorkoutEndsTheRest() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        val cancelsBefore = alarms.cancels
        compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
        compose.waitForTag(TestTags.CONFIRM)
        compose.onNodeWithTag(TestTags.CONFIRM).performClick()
        waitForStored(false)
        waitForCancelAfter(cancelsBefore)
        assertEquals(0, vibrations)
    }

    @Test
    fun discardingTheWorkoutEndsTheRest() = launch {
        openWorkout()
        tick(0, 0)
        barShows("1:30")
        val cancelsBefore = alarms.cancels
        compose.onNodeWithTag(TestTags.WORKOUT_OVERFLOW).performClick()
        compose.waitForTag(TestTags.MENU_DISCARD_WORKOUT)
        compose.onNodeWithTag(TestTags.MENU_DISCARD_WORKOUT).performClick()
        compose.waitForTag(TestTags.CONFIRM)
        compose.onNodeWithTag(TestTags.CONFIRM).performClick()
        waitForStored(false)
        waitForCancelAfter(cancelsBefore)
        assertEquals(0, vibrations)
    }
}
