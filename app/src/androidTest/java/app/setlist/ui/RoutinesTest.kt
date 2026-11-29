package app.setlist.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.data.model.RoutineEntry
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/** Routines on Home (create, edit, duplicate, delete, start) plus the streak and last-workout lines. */
@RunWith(AndroidJUnit4::class)
class RoutinesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    private fun exerciseId(name: String): Long = runBlocking { container.exercises.findByName(name)!!.id }

    private fun seedRoutine(name: String, vararg entries: Pair<String, Int>): Long = runBlocking {
        container.writes.run {
            container.routines.create(name, entries.map { RoutineEntry(exerciseId(it.first), it.second) })!!
        }
    }

    private fun storedRoutines() = runBlocking {
        container.writes.drain()
        container.routines.routines.first()
    }

    /** Logs one finished workout whose week starts [weeksAgo] Mondays back (noon), [minutes] long. */
    private fun finishedWorkout(name: String, weeksAgo: Long, minutes: Long = 45): Long = runBlocking {
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(weeksAgo)
        val start = monday.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        container.writes.run {
            val workouts = container.workouts
            val id = workouts.startWorkout(name)
            workouts.addExercise(id, exerciseId("Bench Press"))
            val set = workouts.getWorkout(id)!!.exercises.single().sets.single()
            workouts.setField(set.id, FieldType.WEIGHT, 10.0)
            workouts.setField(set.id, FieldType.REPS, 5.0)
            workouts.setDone(set.id, true)
            workouts.finishWorkout(id)
            assertTrue(workouts.setWorkoutTimes(id, start, start + TimeUnit.MINUTES.toMillis(minutes)))
            id
        }
    }

    private fun launch(block: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.START_WORKOUT)
            block()
        }
    }

    private fun openMenu(routine: String, item: String) {
        compose.waitForTag(TestTags.routineMenu(routine))
        compose.onNodeWithTag(TestTags.routineMenu(routine)).performClick()
        compose.waitForTag(item)
        compose.onNodeWithTag(item).performClick()
    }

    private fun pick(exercise: String) {
        compose.waitForTag(TestTags.PICKER_SCREEN)
        // Searched for, because the list is long and only the visible rows exist.
        compose.onNodeWithTag(TestTags.PICKER_SEARCH).performTextInput(exercise)
        compose.waitForTag(TestTags.pickerItem(exercise))
        compose.onNodeWithTag(TestTags.pickerItem(exercise)).performClick()
    }

    @Test
    fun emptyHomeShowsTheHelpLine() = launch {
        compose.waitForTag(TestTags.ROUTINES_HELP)
        compose.onNodeWithText("Save the workouts you repeat as routines.").assertIsDisplayed()
    }

    @Test
    fun aSeededRoutineIsListedAndItsSheetShowsExercisesAndSetCounts() {
        seedRoutine("Push day", "Bench Press" to 3, "Overhead Press" to 1)
        launch {
            compose.waitForTag(TestTags.routineCard("Push day"))
            compose.onNodeWithTag(TestTags.routineCard("Push day")).assertTextContains("Bench Press, Overhead Press", substring = true)
            compose.onNodeWithTag(TestTags.routineCard("Push day")).performClick()
            compose.waitForTag(TestTags.ROUTINE_SHEET)
            compose.onNodeWithTag(TestTags.routineSheetExercise(0)).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.routineSheetSet(0, 2)).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.routineSheetExercise(1)).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsDisplayed()
        }
    }

    @Test
    fun newRoutineWithTwoPickedExercisesIsSavedInOrder() = launch {
        compose.onNodeWithTag(TestTags.ROUTINE_NEW).performClick()
        compose.waitForTag(TestTags.EDITOR_SCREEN)
        compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextInput("Leg day")
        compose.onNodeWithTag(TestTags.EDITOR_ADD_EXERCISE).performClick()
        pick("Squat")
        compose.waitForTag(TestTags.editorRow(0))
        compose.onNodeWithTag(TestTags.EDITOR_ADD_EXERCISE).performClick()
        pick("Deadlift")
        compose.waitForTag(TestTags.editorRow(1))
        // The name typed before the picker is still there.
        compose.onNodeWithTag(TestTags.EDITOR_NAME).assertTextContains("Leg day")
        // 3 -> 4 rows
        compose.scrollToTag(TestTags.editorAddSet(1))
        compose.onNodeWithTag(TestTags.editorAddSet(1)).performClick()
        compose.waitForTag(TestTags.editorSetRow(1, 3))
        compose.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        compose.waitForTag(TestTags.routineCard("Leg day"))
        val routine = storedRoutines().single()
        assertEquals("Leg day", routine.name)
        assertEquals(listOf("Squat", "Deadlift"), routine.exercises.map { it.name })
        assertEquals(listOf(3, 4), routine.exercises.map { it.setCount })
    }

    @Test
    fun aBlankNameCannotBeSaved() = launch {
        compose.onNodeWithTag(TestTags.ROUTINE_NEW).performClick()
        compose.waitForTag(TestTags.EDITOR_SCREEN)
        compose.onNodeWithTag(TestTags.EDITOR_SAVE).assertIsNotEnabled()
        compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextInput("   ")
        compose.onNodeWithTag(TestTags.EDITOR_SAVE).assertIsNotEnabled()
        assertTrue(storedRoutines().isEmpty())
    }

    @Test
    fun leavingWithChangesAsksToDiscard() = launch {
        compose.onNodeWithTag(TestTags.ROUTINE_NEW).performClick()
        compose.waitForTag(TestTags.EDITOR_SCREEN)
        compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextInput("Temp")
        compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
        compose.waitForTag(TestTags.CONFIRM)
        compose.onNodeWithText("Discard changes?").assertIsDisplayed()
        compose.onNodeWithTag(TestTags.DISMISS).performClick()
        compose.waitUntilGone(hasTestTag(TestTags.CONFIRM))
        compose.onNodeWithTag(TestTags.EDITOR_SCREEN).assertIsDisplayed()
        compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
        compose.waitForTag(TestTags.CONFIRM)
        compose.onNodeWithTag(TestTags.CONFIRM).performClick()
        compose.waitForTag(TestTags.START_WORKOUT)
        assertTrue(storedRoutines().isEmpty())
    }

    @Test
    fun editRenamesReordersAndRemoves() {
        val id = seedRoutine("Push", "Bench Press" to 3, "Squat" to 3, "Deadlift" to 2)
        launch {
            openMenu("Push", TestTags.ROUTINE_MENU_EDIT)
            compose.waitForTag(TestTags.editorRow(2))
            compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextReplacement("Pull")
            compose.onNodeWithTag(TestTags.editorDown(1)).performClick() // Squat below Deadlift
            compose.waitUntil(5_000) { compose.onAllNodesWithTagText(TestTags.editorRow(1), "Deadlift") }
            compose.onNodeWithTag(TestTags.editorRemove(0)).performClick() // drop Bench Press
            compose.waitUntilGone(hasTestTag(TestTags.editorRow(2)))
            compose.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
            compose.waitForTag(TestTags.routineCard("Pull"))
        }
        val routine = storedRoutines().single()
        assertEquals(id, routine.id)
        assertEquals("Pull", routine.name)
        assertEquals(listOf("Deadlift", "Squat"), routine.exercises.map { it.name })
        assertEquals(listOf(2, 3), routine.exercises.map { it.setCount })
    }

    @Test
    fun duplicateAddsACopy() {
        seedRoutine("Push", "Bench Press" to 3)
        launch {
            openMenu("Push", TestTags.ROUTINE_MENU_DUPLICATE)
            compose.waitForTag(TestTags.routineCard("Push copy"))
        }
        assertEquals(listOf("Push", "Push copy"), storedRoutines().map { it.name })
    }

    @Test
    fun deleteAsksAndCancelKeepsIt() {
        seedRoutine("Push", "Bench Press" to 3)
        launch {
            openMenu("Push", TestTags.ROUTINE_MENU_DELETE)
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithText("Delete routine?").assertIsDisplayed()
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.CONFIRM))
            compose.onNodeWithTag(TestTags.routineCard("Push")).assertIsDisplayed()
            assertEquals(1, storedRoutines().size)

            openMenu("Push", TestTags.ROUTINE_MENU_DELETE)
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.routineCard("Push")))
            compose.waitForTag(TestTags.ROUTINES_HELP)
        }
        assertTrue(storedRoutines().isEmpty())
    }

    @Test
    fun startFromARoutineOpensTheWorkoutWithItsExercises() {
        val routineId = seedRoutine("Push", "Bench Press" to 3, "Squat" to 2)
        launch {
            compose.onNodeWithTag(TestTags.routineCard("Push")).performClick()
            compose.waitForTag(TestTags.ROUTINE_START)
            compose.onNodeWithTag(TestTags.ROUTINE_START).performClick()
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            compose.waitForTag(TestTags.setField(0, 2, "WEIGHT"))
            compose.onNodeWithText("Push").assertIsDisplayed()
            compose.onNodeWithText("Bench Press").assertIsDisplayed()
            compose.waitForTag(TestTags.setField(1, 1, "WEIGHT"))
            assertTrue(compose.onAllNodes(hasTestTag(TestTags.setField(0, 3, "WEIGHT"))).fetchSemanticsNodes().isEmpty())
            assertTrue(compose.onAllNodes(hasTestTag(TestTags.setField(1, 2, "WEIGHT"))).fetchSemanticsNodes().isEmpty())
        }
        runBlocking {
            container.writes.drain()
            val active = container.workouts.getActiveWorkout()!!
            assertEquals("Push", active.name)
            assertEquals(routineId, active.routineId)
            val cards = container.workouts.getWorkout(active.id)!!.exercises
            assertEquals(listOf("Bench Press", "Squat"), cards.map { it.name })
            assertEquals(listOf(3, 2), cards.map { it.sets.size })
        }
    }

    @Test
    fun withAWorkoutActiveTheRoutineCannotBeStarted() {
        seedRoutine("Push", "Bench Press" to 3)
        runBlocking { container.writes.run { container.workouts.startWorkout() } }
        launch {
            compose.onNodeWithText("Resume workout").assertIsDisplayed()
            compose.onNodeWithTag(TestTags.routineCard("Push")).performClick()
            compose.waitForTag(TestTags.ROUTINE_START_NOTE)
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsNotEnabled()
        }
    }

    @Test
    fun streakLineForZeroOneAndThreeWeeks() {
        launch {
            compose.waitForTag(TestTags.HOME_STREAK)
            compose.onNodeWithTag(TestTags.HOME_STREAK).assertTextContains("No streak yet")
        }
        finishedWorkout("A", weeksAgo = 1)
        launch {
            compose.waitForTag(TestTags.HOME_STREAK)
            compose.onNodeWithTag(TestTags.HOME_STREAK).assertTextContains("1 week streak")
        }
        finishedWorkout("B", weeksAgo = 2)
        finishedWorkout("C", weeksAgo = 3)
        launch {
            compose.waitForTag(TestTags.HOME_STREAK)
            compose.onNodeWithTag(TestTags.HOME_STREAK).assertTextContains("3 week streak")
        }
    }

    @Test
    fun lastWorkoutLineShowsTheLatestFinishedWorkout() {
        launch {
            compose.waitForTag(TestTags.HOME_LAST_WORKOUT)
            compose.onNodeWithTag(TestTags.HOME_LAST_WORKOUT).assertTextContains("No workouts yet")
        }
        finishedWorkout("Older one", weeksAgo = 3)
        finishedWorkout("Newest one", weeksAgo = 1, minutes = 45)
        launch {
            compose.waitFor(hasTestTag(TestTags.HOME_LAST_WORKOUT))
            val line = compose.onNodeWithTag(TestTags.HOME_LAST_WORKOUT)
            line.assertTextContains("Last: Newest one", substring = true)
            line.assertTextContains("45 min", substring = true)
            line.assertTextContains("1 exercise", substring = true)
        }
        assertNotNull(runBlocking { container.workouts.lastFinishedWorkout.first() })
    }

    /** Inserts a finished workout row with exact times. */
    private fun insertFinished(name: String, startedAt: Long, finishedAt: Long) = runBlocking {
        container.writes.run {
            container.database.workoutDao().insertWorkout(
                app.setlist.data.db.WorkoutEntity(name = name, startedAt = startedAt, finishedAt = finishedAt),
            )
        }
    }

    @Test
    fun streakCountsASundayLateEveningAndTheCurrentWeek() {
        val zone = ZoneId.systemDefault()
        val monday = LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val sunday = monday.minusDays(1).atTime(23, 30).atZone(zone).toInstant().toEpochMilli()
        insertFinished("Sunday night", sunday - TimeUnit.MINUTES.toMillis(45), sunday)
        launch {
            // Last week only: the streak counts back from last week.
            compose.waitForTag(TestTags.HOME_STREAK)
            compose.onNodeWithTag(TestTags.HOME_STREAK).assertTextContains("1 week streak")
        }
        val now = System.currentTimeMillis()
        insertFinished("This week", now - TimeUnit.MINUTES.toMillis(30), now - 1000)
        launch {
            compose.waitForTag(TestTags.HOME_STREAK)
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("2 week streak")).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test
    fun systemBackWithChangesAsksToDiscard() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForTag(TestTags.START_WORKOUT)
            compose.onNodeWithTag(TestTags.ROUTINE_NEW).performClick()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextInput("Temp")
            compose.onNodeWithTag(TestTags.EDITOR_NAME).assertTextContains("Temp")
            compose.waitForIdle()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithText("Discard changes?").assertIsDisplayed()
        }
    }

    @Test
    fun theDraftSurvivesRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForTag(TestTags.START_WORKOUT)
            compose.onNodeWithTag(TestTags.ROUTINE_NEW).performClick()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextInput("Kept")
            compose.onNodeWithTag(TestTags.EDITOR_ADD_EXERCISE).performClick()
            pick("Squat")
            compose.waitForTag(TestTags.editorRow(0))
            scenario.recreate()
            compose.waitForTag(TestTags.editorRow(0))
            compose.onNodeWithTag(TestTags.EDITOR_NAME).assertTextContains("Kept")
            compose.onNodeWithText("Squat").assertIsDisplayed()
        }
    }

    @Test
    fun setRowsAreClampedAtOneAndTwenty() {
        seedRoutine("Push", "Bench Press" to 1, "Squat" to 20)
        launch {
            openMenu("Push", TestTags.ROUTINE_MENU_EDIT)
            compose.waitForTag(TestTags.editorRow(1))
            compose.onNodeWithTag(TestTags.editorRemoveSet(0, 0)).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.editorAddSet(0)).assertIsEnabled()
            compose.scrollToTag(TestTags.editorAddSet(1))
            compose.onNodeWithTag(TestTags.editorAddSet(1)).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.editorRemoveSet(1, 0)).assertIsEnabled()
        }
    }

    @Test
    fun duplicateKeepsExercisesAndSetCounts() {
        seedRoutine("Push", "Bench Press" to 4, "Squat" to 2)
        launch { openMenu("Push", TestTags.ROUTINE_MENU_DUPLICATE) ; compose.waitForTag(TestTags.routineCard("Push copy")) }
        val (a, b) = storedRoutines()
        assertEquals(a.exercises.map { it.exerciseId to it.setCount }, b.exercises.map { it.exerciseId to it.setCount })
        assertEquals(listOf(4, 2), b.exercises.map { it.setCount })
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.scrollToTag(tag: String) =
    onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst()
        .performScrollToNode(hasTestTag(tag))

/** True when the node with [tag] shows [text] (as its text or in its subtree). */
private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagText(tag: String, text: String): Boolean =
    onAllNodes(hasTestTag(tag).and(androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText(text)).or(androidx.compose.ui.test.hasText(text))))
        .fetchSemanticsNodes().isNotEmpty()
