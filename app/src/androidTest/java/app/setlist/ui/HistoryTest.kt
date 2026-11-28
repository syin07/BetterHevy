package app.setlist.ui

import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.setlist.LargeDataset
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.core.WeightUnit
import app.setlist.data.model.WorkoutDetail
import app.setlist.ui.common.TestTags
import app.setlist.ui.history.TimesResult
import app.setlist.ui.history.WorkoutDetailViewModel
import app.setlist.waitFor
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The History tab: list by month, workout detail, editing, delete, Save as routine, Repeat workout. */
@RunWith(AndroidJUnit4::class)
class HistoryTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    private class Card(val exercise: String, vararg val sets: Pair<Double, Int>)

    private fun exerciseId(name: String): Long = runBlocking { container.exercises.findByName(name)!!.id }

    private fun at(year: Int, month: Int, day: Int, hour: Int = 18, minute: Int = 5): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** A finished workout of weight x reps sets, started at [start] and [minutes] long. */
    private fun seed(name: String, start: Long, minutes: Long, vararg cards: Card): Long = runBlocking {
        container.writes.run {
            val w = container.workouts
            val id = w.startWorkout(name)
            cards.forEach { w.addExercise(id, exerciseId(it.exercise), it.sets.size) }
            val detail = w.getWorkout(id)!!
            cards.forEachIndexed { c, card ->
                card.sets.forEachIndexed { s, (kg, reps) ->
                    val set = detail.exercises[c].sets[s]
                    w.setField(set.id, FieldType.WEIGHT, kg)
                    w.setField(set.id, FieldType.REPS, reps.toDouble())
                    assertTrue(w.setDone(set.id, true))
                }
            }
            w.finishWorkout(id)
            assertTrue(w.setWorkoutTimes(id, start, start + TimeUnit.MINUTES.toMillis(minutes)))
            id
        }
    }

    private fun stored(id: Long): WorkoutDetail? = runBlocking {
        container.writes.drain()
        container.workouts.getWorkout(id)
    }

    private fun launch(block: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.START_WORKOUT)
            block()
        }
    }

    private fun openHistory() {
        compose.onNodeWithTag(TestTags.TAB_HISTORY).performClick()
        compose.waitForTag(TestTags.HISTORY_LIST)
    }

    private fun row(name: String) = compose.onNode(hasTestTag(TestTags.HISTORY_ITEM) and hasText(name, substring = true))

    private fun openDetail(name: String) {
        compose.waitFor(hasTestTag(TestTags.HISTORY_ITEM) and hasText(name, substring = true))
        row(name).performClick()
        compose.waitForTag(TestTags.DETAIL_SCREEN)
        compose.waitForTag(TestTags.DETAIL_DATE)
    }

    private fun openMenuItem(tag: String) {
        compose.onNodeWithTag(TestTags.DETAIL_MENU).performClick()
        compose.waitForTag(tag)
        compose.onNodeWithTag(tag).performClick()
    }

    private fun field(exercise: Int, set: Int, type: String = "WEIGHT"): SemanticsNodeInteraction =
        compose.onNodeWithTag(TestTags.setField(exercise, set, type)).also { it.performScrollTo() }

    private fun editedText(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun clickConfirm() {
        compose.waitForTag(TestTags.CONFIRM)
        compose.onNodeWithTag(TestTags.CONFIRM).performClick()
    }

    private fun scrolled(tag: String) = compose.onNodeWithTag(tag).also { it.performScrollTo() }

    // ---- list ----

    @Test
    fun workoutsAreGroupedByMonthNewestFirst() {
        seed("Leg day", at(2024, 9, 14), 45, Card("Squat", 100.0 to 5))
        seed("Push day", at(2024, 10, 2, 7, 30), 60, Card("Bench Press", 60.0 to 5))
        seed("Pull day", at(2024, 10, 20, 9, 0), 30, Card("Deadlift", 120.0 to 3))
        seed("Full body", at(2024, 11, 28), 50, Card("Squat", 90.0 to 5))
        launch {
            openHistory()
            compose.waitFor(hasText("Full body", substring = true))
            val top = { tag: String -> compose.onNodeWithTag(tag).getBoundsInRoot().top }
            val nov = top(TestTags.historyMonth("November 2024"))
            val oct = top(TestTags.historyMonth("October 2024"))
            val sep = top(TestTags.historyMonth("September 2024"))
            assertTrue(nov < oct && oct < sep)
            // Within October the newer workout comes first.
            val items = compose.onAllNodesWithTag(TestTags.HISTORY_ITEM)
            assertEquals(4, items.fetchSemanticsNodes().size)
            val pull = row("Pull day").getBoundsInRoot().top
            val push = row("Push day").getBoundsInRoot().top
            assertTrue(oct < pull && pull < push && push < sep)
            // A month with a single workout still has its header and row.
            assertTrue(top(TestTags.historyMonth("November 2024")) < row("Full body").getBoundsInRoot().top)
        }
    }

    @Test
    fun aRowShowsDateDurationExerciseCountAndRecordCount() {
        seed("Old bench", at(2024, 9, 1), 30, Card("Bench Press", 60.0 to 5))
        seed(
            "New bench", at(2024, 9, 14), 75,
            Card("Bench Press", 70.0 to 5),
            Card("Squat", 100.0 to 5),
        )
        launch {
            openHistory()
            compose.waitFor(hasText("New bench", substring = true))
            // 14 Sep 2024 was a Saturday.
            row("New bench").assertTextContains("Sat 14 Sep, 18:05", substring = true)
            row("New bench").assertTextContains("1 h 15 min", substring = true)
            row("New bench").assertTextContains("2 exercises", substring = true)
            // Only the bench set broke a record; Squat is a first time.
            row("New bench").assertTextContains("1 record", substring = true)
            row("Old bench").assertTextContains("1 exercise", substring = true)
            row("Old bench").assertTextContains("30 min", substring = true)
            assertTrue(runCatching { row("Old bench").assertTextContains("record", substring = true) }.isFailure)
        }
    }

    @Test
    fun anEmptyHistoryShowsTheEmptyState() = launch {
        compose.onNodeWithTag(TestTags.TAB_HISTORY).performClick()
        compose.waitFor(hasText("No workouts yet"))
    }

    // ---- detail ----

    @Test
    fun theDetailShowsEveryExerciseSetNoteAndTotals() {
        val id = seed(
            "Push day", at(2024, 10, 2, 7, 30), 60,
            Card("Bench Press", 60.0 to 5, 62.5 to 4),
            Card("Squat", 100.0 to 3),
        )
        runBlocking {
            container.writes.run {
                container.workouts.setWorkoutNote(id, "Felt strong")
                val card = container.workouts.getWorkout(id)!!.exercises[1]
                container.workouts.setExerciseNote(card.id, "Belt on")
            }
        }
        launch {
            openHistory()
            openDetail("Push day")
            compose.onNodeWithText("Bench Press").assertIsDisplayed()
            compose.onNodeWithText("Squat").performScrollTo().assertIsDisplayed()
            assertEquals("60", editedText(TestTags.setField(0, 0, "WEIGHT")))
            assertEquals("5", editedText(TestTags.setField(0, 0, "REPS")))
            assertEquals("62.5", editedText(TestTags.setField(0, 1, "WEIGHT")))
            assertEquals("4", editedText(TestTags.setField(0, 1, "REPS")))
            assertEquals("100", editedText(TestTags.setField(1, 0, "WEIGHT")))
            assertEquals("Felt strong", editedText(TestTags.DETAIL_NOTE))
            assertEquals("Belt on", editedText(TestTags.detailExerciseNote(1)))
            compose.onNodeWithTag(TestTags.DETAIL_DATE).assertTextContains("Wed 2 Oct 2024", substring = true)
            compose.onNodeWithTag(TestTags.DETAIL_START).assertTextContains("07:30", substring = true)
            compose.onNodeWithTag(TestTags.DETAIL_END).assertTextContains("08:30", substring = true)
            compose.onNodeWithTag(TestTags.DETAIL_DURATION).assertTextContains("1 h 00 min", substring = true)
            compose.onNodeWithTag(TestTags.DETAIL_SETS).assertTextContains("3 sets", substring = true)
            // 60*5 + 62.5*4 + 100*3 = 850 kg
            compose.onNodeWithTag(TestTags.DETAIL_VOLUME).assertTextContains("850 kg", substring = true)
            // No distance or time columns on these exercises: no such totals.
            assertTrue(compose.onAllNodesWithTag(TestTags.DETAIL_DISTANCE).fetchSemanticsNodes().isEmpty())
            assertTrue(compose.onAllNodesWithTag(TestTags.DETAIL_TIME).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun editingAWeightIsStoredAndSurvivesReopeningTheDetail() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            field(0, 0).performTextReplacement("72.5")
            compose.waitForIdle()
            assertEquals(72.5, stored(id)!!.exercises.single().sets.single().values.weightKg!!, 0.0)

            compose.onNodeWithTag(TestTags.DETAIL_BACK).performClick()
            compose.waitForTag(TestTags.HISTORY_LIST)
            openDetail("Push day")
            assertEquals("72.5", editedText(TestTags.setField(0, 0, "WEIGHT")))
        }
    }

    @Test
    fun editingAValueMovesTheRecordMarkAndChangesTheListCount() {
        seed("Earlier", at(2024, 9, 1), 30, Card("Bench Press", 60.0 to 5))
        val id = seed("Later", at(2024, 9, 14), 45, Card("Bench Press", 70.0 to 5, 65.0 to 5))
        val prSet0 = hasTestTag(TestTags.detailPr(0, 0))
        val prSet1 = hasTestTag(TestTags.detailPr(0, 1))
        launch {
            openHistory()
            row("Later").assertTextContains("1 record", substring = true)
            openDetail("Later")
            compose.waitFor(prSet0)
            compose.onNode(prSet0, useUnmergedTree = true).assertIsDisplayed()
            compose.onNode(hasContentDescription("Personal record: Heaviest weight")).assertIsDisplayed()
            assertTrue(compose.onAllNodes(prSet1).fetchSemanticsNodes().isEmpty())

            // The first set drops under the earlier best (60 kg), so the second (65 kg) becomes the record.
            field(0, 0).performTextReplacement("50")
            compose.waitFor(prSet1)
            compose.waitUntilGone(prSet0)
            assertEquals("HEAVIEST_WEIGHT", stored(id)!!.exercises.single().sets[1].prType)
            assertNull(stored(id)!!.exercises.single().sets[0].prType)

            compose.onNodeWithTag(TestTags.DETAIL_BACK).performClick()
            compose.waitForTag(TestTags.HISTORY_LIST)
            row("Later").assertTextContains("1 record", substring = true)

            // Dropping both under 60 kg removes the last record.
            openDetail("Later")
            field(0, 1).performTextReplacement("55")
            compose.waitUntilGone(prSet1)
            compose.onNodeWithTag(TestTags.DETAIL_BACK).performClick()
            compose.waitForTag(TestTags.HISTORY_LIST)
            compose.waitUntil(5_000) {
                runCatching { row("Later").assertTextContains("record", substring = true) }.isFailure
            }
        }
    }

    @Test
    fun deletingASetRemovesItAndAddingASetAppendsOne() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5, 62.5 to 4, 65.0 to 3))
        launch {
            openHistory()
            openDetail("Push day")
            scrolled(TestTags.detailDeleteSet(0, 1)).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.detailDeleteSet(0, 2)))
            var sets = stored(id)!!.exercises.single().sets
            assertEquals(listOf(60.0, 65.0), sets.map { it.values.weightKg })
            assertEquals("65", editedText(TestTags.setField(0, 1, "WEIGHT")))

            scrolled(TestTags.detailAddSet(0)).performClick()
            compose.waitFor(hasTestTag(TestTags.setField(0, 2, "WEIGHT")))
            sets = stored(id)!!.exercises.single().sets
            assertEquals(3, sets.size)
            assertNull(sets[2].values.weightKg)

            // The new row's first value is saved and counts as a done set.
            field(0, 2).performTextReplacement("70")
            field(0, 2, "REPS").performTextReplacement("2")
            compose.waitForIdle()
            sets = stored(id)!!.exercises.single().sets
            assertEquals(70.0, sets[2].values.weightKg!!, 0.0)
            assertEquals(2, sets[2].values.reps)
            assertTrue(sets[2].done)
            compose.onNodeWithTag(TestTags.DETAIL_SETS).assertTextContains("3 sets", substring = true)
        }
    }

    @Test
    fun theWorkoutNoteAndTheExerciseNoteAreSavedAsTyped() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            scrolled(TestTags.DETAIL_NOTE).performTextInput("Good ")
            compose.waitForIdle()
            assertEquals("Good ", stored(id)!!.workout.note)
            compose.onNodeWithTag(TestTags.DETAIL_NOTE).performTextInput("session")
            scrolled(TestTags.detailExerciseNote(0)).performTextInput("Paused reps")
            compose.waitForIdle()
            val detail = stored(id)!!
            assertEquals("Good session", detail.workout.note)
            assertEquals("Paused reps", detail.exercises.single().note)
        }
    }

    @Test
    fun renamingTheWorkoutWorksAndASpaceOnlyNameCannotBeSaved() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            openMenuItem(TestTags.DETAIL_MENU_RENAME)
            compose.waitForTag(TestTags.DETAIL_NAME_FIELD)
            compose.onNodeWithTag(TestTags.DETAIL_NAME_FIELD).performTextReplacement("   ")
            compose.onNodeWithTag(TestTags.DETAIL_NAME_SAVE).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.DETAIL_NAME_FIELD).performTextReplacement("x".repeat(70))
            assertEquals(60, editedText(TestTags.DETAIL_NAME_FIELD).length)
            compose.onNodeWithTag(TestTags.DETAIL_NAME_FIELD).performTextReplacement("Heavy push")
            compose.onNodeWithTag(TestTags.DETAIL_NAME_SAVE).assertIsEnabled().performClick()
            compose.waitUntilGone(hasTestTag(TestTags.DETAIL_NAME_FIELD))
            compose.waitFor(hasText("Heavy push"))
            assertEquals("Heavy push", stored(id)!!.workout.name)
            compose.onNodeWithTag(TestTags.DETAIL_BACK).performClick()
            compose.waitFor(hasTestTag(TestTags.HISTORY_ITEM) and hasText("Heavy push", substring = true))
        }
    }

    // ---- times ----

    private fun detailViewModel(id: Long): WorkoutDetailViewModel {
        var vm: WorkoutDetailViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm = WorkoutDetailViewModel(
                id, container.workouts, container.routines, container.settings, container.writes, container.clock,
            )
        }
        return vm!!
    }

    private fun save(vm: WorkoutDetailViewModel, start: Long, end: Long): TimesResult {
        var result: TimesResult? = null
        val latch = CountDownLatch(1)
        vm.saveTimes(start, end) {
            result = it
            latch.countDown()
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        return result!!
    }

    @Test
    fun savingNewTimesChangesTheWorkoutAndTheRefusalsLeaveItAlone() {
        val id = seed("Push day", at(2024, 10, 2, 7, 30), 60, Card("Bench Press", 60.0 to 5))
        val vm = detailViewModel(id)
        val start = at(2024, 10, 3, 6, 0)
        val end = at(2024, 10, 3, 7, 15)
        assertEquals(TimesResult.Saved, save(vm, start, end))
        var w = stored(id)!!.workout
        assertEquals(start, w.startedAt)
        assertEquals(end, w.finishedAt)

        assertEquals(TimesResult.EndNotAfterStart, save(vm, end, start))
        assertEquals(TimesResult.EndNotAfterStart, save(vm, start, start))
        assertEquals("The end must be after the start.", TimesResult.EndNotAfterStart.message)
        val future = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(2)
        assertEquals(TimesResult.InFuture, save(vm, start, future))
        assertEquals("A workout cannot end in the future.", TimesResult.InFuture.message)
        w = stored(id)!!.workout
        assertEquals(start, w.startedAt)
        assertEquals(end, w.finishedAt)

        // The list follows: the workout now starts on 3 Oct.
        launch {
            openHistory()
            compose.waitFor(hasTestTag(TestTags.HISTORY_ITEM) and hasText("Thu 3 Oct, 06:00", substring = true))
            row("Push day").assertTextContains("1 h 15 min", substring = true)
        }
    }

    @Test
    fun theTimesDialogShowsTheCurrentTimesAndSavesUnchangedTimes() {
        val id = seed("Push day", at(2024, 10, 2, 7, 30), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            openMenuItem(TestTags.DETAIL_MENU_TIMES)
            compose.waitForTag(TestTags.DETAIL_TIMES_SAVE)
            compose.onNodeWithTag(TestTags.DETAIL_TIMES_START_DATE).assertTextContains("Wed 2 Oct 2024", substring = true)
            compose.onNodeWithTag(TestTags.DETAIL_TIMES_START_TIME).assertTextContains("07:30", substring = true)
            compose.onNodeWithTag(TestTags.DETAIL_TIMES_END_TIME).assertTextContains("08:30", substring = true)
            // The date picker opens; confirming it keeps the date.
            compose.onNodeWithTag(TestTags.DETAIL_TIMES_END_DATE).performClick()
            compose.waitFor(hasText("OK"))
            compose.onNodeWithText("OK").performClick()
            compose.waitUntilGone(hasText("OK"))
            compose.onNodeWithTag(TestTags.DETAIL_TIMES_SAVE).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.DETAIL_TIMES_SAVE))
            assertEquals(at(2024, 10, 2, 7, 30), stored(id)!!.workout.startedAt)
        }
    }

    // ---- remove, delete, routine, repeat ----

    @Test
    fun removingAnExerciseAsksFirstAndKeepsTheOthers() {
        val id = seed(
            "Push day", at(2024, 10, 2), 60,
            Card("Bench Press", 60.0 to 5),
            Card("Squat", 100.0 to 3),
        )
        launch {
            openHistory()
            openDetail("Push day")
            scrolled(TestTags.detailExerciseMenu(0)).performClick()
            compose.waitForTag(TestTags.DETAIL_REMOVE_EXERCISE)
            compose.onNodeWithTag(TestTags.DETAIL_REMOVE_EXERCISE).performClick()
            compose.waitFor(hasText("Remove Bench Press from this workout?"))
            // Cancel keeps it.
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.DISMISS))
            assertEquals(2, stored(id)!!.exercises.size)

            scrolled(TestTags.detailExerciseMenu(0)).performClick()
            compose.waitForTag(TestTags.DETAIL_REMOVE_EXERCISE)
            compose.onNodeWithTag(TestTags.DETAIL_REMOVE_EXERCISE).performClick()
            clickConfirm()
            compose.waitUntilGone(hasText("Bench Press"))
            assertEquals(listOf("Squat"), stored(id)!!.exercises.map { it.name })
            assertEquals("100", editedText(TestTags.setField(0, 0, "WEIGHT")))
        }
    }

    @Test
    fun deletingTheWorkoutAsksFirstThenReturnsToTheListWithoutIt() {
        seed("Keep me", at(2024, 10, 20), 30, Card("Squat", 100.0 to 3))
        val id = seed("Delete me", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Delete me")
            openMenuItem(TestTags.DETAIL_MENU_DELETE)
            compose.waitFor(hasText("Delete this workout? Its sets, records and graph points are removed. This cannot be undone."))
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.DISMISS))
            assertNotNull(stored(id))

            openMenuItem(TestTags.DETAIL_MENU_DELETE)
            clickConfirm()
            compose.waitForTag(TestTags.HISTORY_LIST)
            compose.waitUntilGone(hasText("Delete me", substring = true))
            compose.onAllNodesWithTag(TestTags.HISTORY_ITEM).let { assertEquals(1, it.fetchSemanticsNodes().size) }
            assertNull(stored(id))
        }
    }

    @Test
    fun saveAsRoutineCreatesARoutineWithTheSameExercisesAndSetCounts() {
        val id = seed(
            "Push day", at(2024, 10, 2), 60,
            Card("Bench Press", 60.0 to 5, 62.5 to 4, 65.0 to 3),
            Card("Squat", 100.0 to 3),
        )
        launch {
            openHistory()
            openDetail("Push day")
            openMenuItem(TestTags.DETAIL_MENU_ROUTINE)
            compose.waitForTag(TestTags.DETAIL_NAME_FIELD)
            // The workout's name is the default.
            assertEquals("Push day", editedText(TestTags.DETAIL_NAME_FIELD))
            compose.onNodeWithTag(TestTags.DETAIL_NAME_FIELD).performTextReplacement("My push")
            compose.onNodeWithTag(TestTags.DETAIL_NAME_SAVE).performClick()
            compose.waitFor(hasText("Routine saved"))
        }
        val routine = runBlocking { container.writes.drain(); container.routines.routines.first().single() }
        assertEquals("My push", routine.name)
        assertEquals(listOf("Bench Press", "Squat"), routine.exercises.map { it.name })
        assertEquals(listOf(3, 1), routine.exercises.map { it.setCount })
        assertNotNull(stored(id))
    }

    @Test
    fun repeatWorkoutStartsANewWorkoutWithTheSameExercisesAndSetCounts() {
        seed(
            "Push day", at(2024, 10, 2), 60,
            Card("Bench Press", 60.0 to 5, 62.5 to 4),
            Card("Squat", 100.0 to 3),
        )
        launch {
            openHistory()
            openDetail("Push day")
            openMenuItem(TestTags.DETAIL_MENU_REPEAT)
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            compose.onNodeWithText("Bench Press").assertIsDisplayed()
            compose.onNodeWithText("Squat").assertIsDisplayed()
            val active = runBlocking {
                container.writes.drain()
                container.workouts.getWorkout(container.workouts.getActiveWorkout()!!.id)!!
            }
            assertEquals("Push day", active.workout.name)
            assertEquals(listOf("Bench Press", "Squat"), active.exercises.map { it.name })
            assertEquals(listOf(2, 1), active.exercises.map { it.sets.size })
            // The old workout is untouched and only one is active.
            assertEquals(1, runBlocking { container.workouts.finishedWorkouts.first().size })
        }
    }

    @Test
    fun repeatWorkoutIsDisabledWhileAWorkoutIsActive() {
        seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        runBlocking { container.writes.run { container.workouts.startWorkout("Running now") } }
        launch {
            openHistory()
            openDetail("Push day")
            compose.onNodeWithTag(TestTags.DETAIL_MENU).performClick()
            compose.waitForTag(TestTags.DETAIL_MENU_REPEAT)
            compose.onNodeWithTag(TestTags.DETAIL_MENU_REPEAT).assertIsNotEnabled()
            compose.onNodeWithText("Finish your current workout first").assertIsDisplayed()
        }
    }

    // ---- units ----

    @Test
    fun valuesAndTotalsFollowTheLbSetting() {
        seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 100.0 to 1))
        runBlocking { container.writes.run { container.settings.setWeightUnit(WeightUnit.LB) } }
        launch {
            openHistory()
            openDetail("Push day")
            // 100 kg is 220.46 lb.
            compose.waitFor(hasTestTag(TestTags.setField(0, 0, "WEIGHT")))
            assertEquals("220.46", editedText(TestTags.setField(0, 0, "WEIGHT")))
            compose.onNodeWithTag(TestTags.DETAIL_VOLUME).assertTextContains("220.46 lb", substring = true)
            compose.onNodeWithText("Weight (lb)").assertIsDisplayed()
        }
    }

    @Test
    fun anEditTypedInLbIsStoredInKilograms() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 100.0 to 1))
        runBlocking { container.writes.run { container.settings.setWeightUnit(WeightUnit.LB) } }
        launch {
            openHistory()
            openDetail("Push day")
            field(0, 0).performTextReplacement("225")
            compose.waitForIdle()
            assertEquals(225 * 0.45359237, stored(id)!!.exercises.single().sets.single().values.weightKg!!, 1e-6)
        }
    }

    // ---- follow-ups ----

    @Test
    fun anAddedSetLeftEmptyIsGoneAfterLeavingTheDetail() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            scrolled(TestTags.detailAddSet(0)).performClick()
            compose.waitFor(hasTestTag(TestTags.setField(0, 1, "WEIGHT")))
            assertEquals(2, stored(id)!!.exercises.single().sets.size)
            compose.onNodeWithTag(TestTags.DETAIL_BACK).performClick()
            compose.waitForTag(TestTags.HISTORY_LIST)
            compose.waitUntil(5_000) { stored(id)!!.exercises.single().sets.size == 1 }
        }
    }

    @Test
    fun saveAsRoutineDoesNotCountAnEmptyAddedRow() {
        seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            scrolled(TestTags.detailAddSet(0)).performClick()
            compose.waitFor(hasTestTag(TestTags.setField(0, 1, "WEIGHT")))
            openMenuItem(TestTags.DETAIL_MENU_ROUTINE)
            compose.waitForTag(TestTags.DETAIL_NAME_SAVE)
            compose.onNodeWithTag(TestTags.DETAIL_NAME_SAVE).performClick()
            compose.waitFor(hasText("Routine saved"))
        }
        val routine = runBlocking { container.writes.drain(); container.routines.routines.first().single() }
        assertEquals(listOf(1), routine.exercises.map { it.setCount })
    }

    @Test
    fun repeatWorkoutDoesNotCountAnEmptyAddedRow() {
        seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            scrolled(TestTags.detailAddSet(0)).performClick()
            compose.waitFor(hasTestTag(TestTags.setField(0, 1, "WEIGHT")))
            openMenuItem(TestTags.DETAIL_MENU_REPEAT)
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            val active = runBlocking {
                container.writes.drain()
                container.workouts.getWorkout(container.workouts.getActiveWorkout()!!.id)!!
            }
            assertEquals(listOf(1), active.exercises.map { it.sets.size })
        }
    }

    @Test
    fun aNoteTypedJustBeforeLeavingIsShownInFullWhenTheDetailIsReopened() {
        seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        launch {
            openHistory()
            openDetail("Push day")
            // A slow write ahead of the note writes keeps them queued while he leaves and returns.
            container.writes.post { delay(1_500) }
            scrolled(TestTags.DETAIL_NOTE).performTextInput("abc")
            compose.onNodeWithTag(TestTags.DETAIL_BACK).performClick()
            compose.waitForTag(TestTags.HISTORY_LIST)
            openDetail("Push day")
            scrolled(TestTags.DETAIL_NOTE)
            assertEquals("abc", editedText(TestTags.DETAIL_NOTE))
        }
    }

    @Test
    fun deletingTheLastSetOfACardAsksToRemoveTheExercise() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5), Card("Squat", 100.0 to 3))
        launch {
            openHistory()
            openDetail("Push day")
            scrolled(TestTags.detailDeleteSet(0, 0)).performClick()
            compose.waitFor(hasText("Remove Bench Press from this workout?"))
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.DISMISS))
            assertEquals(2, stored(id)!!.exercises.size)
            assertEquals(1, stored(id)!!.exercises[0].sets.size)

            scrolled(TestTags.detailDeleteSet(0, 0)).performClick()
            clickConfirm()
            compose.waitUntilGone(hasText("Bench Press"))
            assertEquals(listOf("Squat"), stored(id)!!.exercises.map { it.name })
        }
    }

    @Test
    fun changingTheEndDateThroughTheDialogKeepsTheTimeOfDayAndSeconds() {
        val start = at(2024, 10, 2, 7, 30) + 17_250
        val id = seed("Push day", start, 60, Card("Bench Press", 60.0 to 5))
        val end = start + TimeUnit.MINUTES.toMillis(60)
        launch {
            openHistory()
            openDetail("Push day")
            openMenuItem(TestTags.DETAIL_MENU_TIMES)
            compose.waitForTag(TestTags.DETAIL_TIMES_END_DATE)
            compose.onNodeWithTag(TestTags.DETAIL_TIMES_END_DATE).performClick()
            compose.waitFor(hasText("OK"))
            val day3 = androidx.compose.ui.test.SemanticsMatcher("day 3 of the open month") { n ->
                val d = (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                    n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
                Regex("\\b3\\b").containsMatchIn(d)
            }
            compose.onNode(day3, useUnmergedTree = true).performClick()
            compose.onNodeWithText("OK").performClick()
            compose.waitUntilGone(hasText("OK"))
            compose.onNodeWithTag(TestTags.DETAIL_TIMES_SAVE).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.DETAIL_TIMES_SAVE))
            val w = stored(id)!!.workout
            val zone = ZoneId.systemDefault()
            val expected = java.time.Instant.ofEpochMilli(end).atZone(zone).toLocalTime()
                .atDate(java.time.LocalDate.of(2024, 10, 3)).atZone(zone).toInstant().toEpochMilli()
            assertEquals(start, w.startedAt)
            assertEquals(expected, w.finishedAt)
        }
    }

    @Test
    fun aRemovedColumnStillShowsItsLoggedValueAfterTheCurrentColumns() {
        val id = seed("Push day", at(2024, 10, 2), 60, Card("Bench Press", 60.0 to 5))
        runBlocking {
            container.writes.run { container.exercises.setColumns(exerciseId("Bench Press"), listOf(FieldType.REPS)) }
        }
        launch {
            openHistory()
            openDetail("Push day")
            compose.waitFor(hasTestTag(TestTags.setField(0, 0, "WEIGHT")))
            val reps = compose.onNodeWithTag(TestTags.setField(0, 0, "REPS")).getBoundsInRoot().left
            val weight = compose.onNodeWithTag(TestTags.setField(0, 0, "WEIGHT")).getBoundsInRoot().left
            assertTrue(reps < weight)
            assertEquals("60", editedText(TestTags.setField(0, 0, "WEIGHT")))
            field(0, 0).performTextReplacement("65")
            compose.waitForIdle()
            assertEquals(65.0, stored(id)!!.exercises.single().sets.single().values.weightKg!!, 0.0)
        }
    }

    // ---- performance ----

    @Test
    fun fiveHundredWorkoutsListAndOpenQuickly() {
        runBlocking { LargeDataset.generate(container.database) }
        launch {
            compose.onNodeWithTag(TestTags.TAB_HISTORY).performClick()
            val t0 = SystemClock.elapsedRealtime()
            compose.waitUntil(3_000) { compose.onAllNodesWithTag(TestTags.HISTORY_ITEM).fetchSemanticsNodes().size >= 3 }
            val listMs = SystemClock.elapsedRealtime() - t0
            // The newest generated workout is "Workout 499".
            val t1 = SystemClock.elapsedRealtime()
            row("Workout 499").performClick()
            compose.waitUntil(3_000) { compose.onAllNodesWithTag(TestTags.DETAIL_DATE).fetchSemanticsNodes().isNotEmpty() }
            val detailMs = SystemClock.elapsedRealtime() - t1
            android.util.Log.i("HistoryTest", "list shown in $listMs ms, detail in $detailMs ms")
            assertTrue("list took $listMs ms", listMs < 3_000)
            assertTrue("detail took $detailMs ms", detailMs < 3_000)
        }
    }
}
