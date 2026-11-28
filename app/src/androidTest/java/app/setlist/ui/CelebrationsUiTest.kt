package app.setlist.ui

import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.ui.common.TestTags
import app.setlist.ui.workout.CelebrationSink
import app.setlist.ui.workout.Celebrations
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Record badges and the celebration (confetti, haptic tick) on the workout screen (PRD 4.8). */
@RunWith(AndroidJUnit4::class)
class CelebrationsUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    private var oldScale: String = "null"

    private val confettiCount = AtomicInteger()
    private val hapticCount = AtomicInteger()

    @Before
    fun setUp() {
        TestSupport.resetApp()
        oldScale = shellOutput("settings get global animator_duration_scale").trim()
        shell("settings put global animator_duration_scale 1")
        Celebrations.testSink = object : CelebrationSink {
            override fun onConfetti(setId: Long) {
                confettiCount.incrementAndGet()
            }

            override fun onHaptic() {
                hapticCount.incrementAndGet()
            }
        }
    }

    @After
    fun tearDown() {
        if (oldScale == "null" || oldScale.isEmpty()) {
            shell("settings delete global animator_duration_scale")
        } else {
            shell("settings put global animator_duration_scale $oldScale")
        }
        Celebrations.testSink = null
    }

    private fun shell(command: String) {
        shellOutput(command)
    }

    private fun shellOutput(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { String(it.readBytes()) }
    }

    /** Frames the Compose clock by hand until [condition] holds. */
    private fun advanceUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue("timed out: $what", System.currentTimeMillis() < deadline)
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(20)
        }
    }

    private fun benchId(): Long = runBlocking { container.exercises.findByName("Bench Press")!!.id }

    /** A finished workout three days back with one ticked set of bench press. */
    private fun seedEarlier(kg: Double, reps: Double) = runBlocking {
        container.writes.run {
            val w = container.workouts
            val id = w.startWorkout()
            w.addExercise(id, benchId())
            val set = w.getWorkout(id)!!.exercises.single().sets.single()
            w.setField(set.id, FieldType.WEIGHT, kg)
            w.setField(set.id, FieldType.REPS, reps)
            w.setDone(set.id, true)
            w.finishWorkout(id)
            val start = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(3)
            w.setWorkoutTimes(id, start, start + TimeUnit.HOURS.toMillis(1))
        }
    }

    /** The active workout: one bench press card with a set per weight in [kgs] (5 reps), none ticked. */
    private fun seedActive(vararg kgs: Double) = runBlocking {
        container.writes.run {
            val w = container.workouts
            val id = w.startWorkout()
            w.addExercise(id, benchId(), emptySets = kgs.size)
            w.getWorkout(id)!!.exercises.single().sets.forEachIndexed { i, set ->
                w.setField(set.id, FieldType.WEIGHT, kgs[i])
                w.setField(set.id, FieldType.REPS, 5.0)
            }
        }
    }

    private fun openWorkout() {
        compose.waitForTag(TestTags.ACTIVE_WORKOUT_BAR)
        compose.onNodeWithTag(TestTags.ACTIVE_WORKOUT_BAR).performClick()
        compose.waitForTag(TestTags.setDone(0, 0))
    }

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            block(it)
        }
    }

    private fun tick(setIndex: Int) = compose.onNodeWithTag(TestTags.setDone(0, setIndex)).performClick()

    private fun exists(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun badge(setIndex: Int) = TestTags.prBadge(0, setIndex)

    /** Lets every queued write and the screen's reaction to it finish. */
    private fun settle() {
        runBlocking { container.writes.run { } }
        compose.waitForIdle()
        Thread.sleep(400)
        compose.waitForIdle()
    }

    private fun waitConfetti(n: Int) = compose.waitUntil(10_000) { confettiCount.get() >= n }

    @Test
    fun badgeNamesTheRecordAndGoesOnUntick() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0)
        launch {
            assertTrue(!exists(badge(0)))
            tick(0)
            compose.waitForTag(badge(0))
            compose.onNodeWithTag(badge(0)).assertTextContains("PR · Heaviest weight")
            val description = compose.onNodeWithTag(badge(0)).fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.ContentDescription)
            assertEquals(listOf("Personal record: Heaviest weight"), description)
            tick(0)
            compose.waitUntilGone(hasTestTag(badge(0)))
        }
    }

    @Test
    fun badgeMovesWhenASecondSetBeatsTheFirst() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0, 80.0)
        launch {
            tick(0)
            compose.waitForTag(badge(0))
            tick(1)
            compose.waitForTag(badge(1))
            // Records are counted in the order the sets were ticked: each broke the best so far.
            compose.waitForTag(badge(0))
            // Editing the first set above the second takes the record away from the second.
            val firstSetId = runBlocking {
                container.workouts.getWorkout(container.workouts.getActiveWorkout()!!.id)!!
                    .exercises.single().sets.first().id
            }
            runBlocking { container.writes.run { container.workouts.setField(firstSetId, FieldType.WEIGHT, 90.0) } }
            compose.waitUntilGone(hasTestTag(badge(1)))
            compose.waitForTag(badge(0))
        }
    }

    @Test
    fun noBadgeAndNoCelebrationTheFirstTimeAnExerciseIsLogged() {
        seedActive(70.0)
        launch {
            tick(0)
            settle()
            assertTrue(!exists(badge(0)))
            assertEquals(0, confettiCount.get())
            assertEquals(0, hapticCount.get())
        }
    }

    @Test
    fun celebratesOncePerQualifyingTickAndNotWhenARecordMoves() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0, 80.0)
        launch {
            tick(0)
            waitConfetti(1)
            settle()
            assertEquals(1, confettiCount.get())
            assertEquals(1, hapticCount.get())
            tick(1)
            waitConfetti(2)
            settle()
            assertEquals(2, hapticCount.get())
            // Unticking the heavier set hands the record back to set 0: a moved record, no celebration.
            tick(1)
            compose.waitForTag(badge(0))
            settle()
            assertEquals(2, confettiCount.get())
            assertEquals(2, hapticCount.get())
            // Unticking the first set is not a celebration either.
            tick(0)
            compose.waitUntilGone(hasTestTag(badge(0)))
            settle()
            assertEquals(2, confettiCount.get())
        }
    }

    @Test
    fun noCelebrationForABadgeThatWasThereWhenTheScreenOpenedOrAfterRecreate() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0)
        runBlocking {
            container.writes.run {
                val id = container.workouts.getActiveWorkout()!!.id
                container.workouts.setDone(container.workouts.getWorkout(id)!!.exercises.single().sets.single().id, true)
            }
        }
        launch { scenario ->
            compose.waitForTag(badge(0))
            settle()
            assertEquals(0, confettiCount.get())
            scenario.recreate()
            compose.waitForTag(badge(0))
            settle()
            assertEquals(0, confettiCount.get())
            assertEquals(0, hapticCount.get())
        }
    }

    @Test
    fun withCelebrationsOffTheBadgeShowsButNothingPlays() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0)
        runBlocking { container.writes.run { container.settings.setCelebrationsEnabled(false) } }
        launch {
            tick(0)
            compose.waitForTag(badge(0))
            settle()
            assertEquals(0, confettiCount.get())
            assertEquals(0, hapticCount.get())
            assertTrue(!exists(TestTags.confetti(0, 0)))
        }
    }

    @Test
    fun confettiIsOnScreenDuringTheBurstAndGoneAfterIt() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0)
        launch {
            // Drive the Compose clock by hand so the burst cannot finish unseen.
            compose.mainClock.autoAdvance = false
            tick(0)
            val deadline = System.currentTimeMillis() + 10_000
            while (!exists(TestTags.confetti(0, 0))) {
                assertTrue("no confetti", System.currentTimeMillis() < deadline)
                compose.mainClock.advanceTimeByFrame()
                Thread.sleep(20)
            }
            compose.mainClock.advanceTimeBy(300)
            assertTrue(exists(TestTags.confetti(0, 0)))
            compose.mainClock.advanceTimeBy(1_500)
            assertTrue(!exists(TestTags.confetti(0, 0)))
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun tickingTheNextSetWhileConfettiPlaysWorks() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0, 80.0)
        launch {
            tick(0)
            waitConfetti(1)
            tick(1)
            waitConfetti(2)
            compose.waitForTag(badge(1))
            assertEquals(2, hapticCount.get())
        }
    }

    @Test
    fun withAnimationsOffThereIsAHapticButNoConfetti() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0)
        shell("settings put global animator_duration_scale 0")
        launch {
            tick(0)
            compose.waitUntil(10_000) { hapticCount.get() >= 1 }
            compose.waitForTag(badge(0))
            settle()
            assertEquals(1, hapticCount.get())
            assertEquals(0, confettiCount.get())
            assertTrue(!exists(TestTags.confetti(0, 0)))
        }
    }

    @Test
    fun theOverlayDoesNotEatTouches() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0)
        launch {
            compose.mainClock.autoAdvance = false
            tick(0)
            advanceUntil("confetti") { exists(TestTags.confetti(0, 0)) }
            // Unticking row 0's own checkbox while its burst plays.
            tick(0)
            advanceUntil("row unticked") {
                runCatching { compose.onNodeWithTag(TestTags.setDone(0, 0)).assertIsOff() }.isSuccess
            }
            compose.mainClock.autoAdvance = true
            compose.waitUntilGone(hasTestTag(badge(0)))
        }
    }

    @Test
    fun aFastDoubleTapCelebratesOnce() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0)
        launch {
            // Both taps run in one main-thread step, so the second cannot see the first one's
            // result: the same state a real double tap on a slow frame would see.
            val click = compose.onNodeWithTag(TestTags.setDone(0, 0)).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            compose.runOnUiThread {
                click()
                click()
            }
            waitConfetti(1)
            compose.waitForTag(badge(0))
            settle()
            assertEquals(1, confettiCount.get())
            assertEquals(1, hapticCount.get())
        }
    }

    @Test
    fun aSwipeDeletedRowLeavesNoBurstBehind() {
        seedEarlier(60.0, 5.0)
        seedActive(70.0, 80.0)
        launch {
            compose.mainClock.autoAdvance = false
            tick(0)
            advanceUntil("confetti") { exists(TestTags.confetti(0, 0)) }
            compose.onNodeWithTag(TestTags.setRow(0, 0)).performTouchInput { swipeLeft() }
            advanceUntil("row deleted") { !exists(TestTags.setRow(0, 1)) }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertTrue(!exists(TestTags.confetti(0, 0)))
            compose.onNodeWithTag(TestTags.addSet(0)).performClick()
            compose.waitForTag(TestTags.setRow(0, 1))
            settle()
            assertTrue(!exists(TestTags.confetti(0, 0)))
            assertTrue(!exists(TestTags.confetti(0, 1)))
            assertEquals(1, confettiCount.get())
        }
    }
}
