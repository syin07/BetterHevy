package app.setlist.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import androidx.lifecycle.SavedStateHandle
import app.setlist.data.model.Routine
import app.setlist.ui.routines.EditorState
import app.setlist.ui.routines.RoutineEditorViewModel
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
import app.setlist.ui.common.TestTags
import app.setlist.ui.routines.DraftExercise
import app.setlist.ui.routines.DraftSet
import app.setlist.ui.routines.RoutineExerciseCard
import app.setlist.ui.theme.SetlistTheme
import app.setlist.ui.workout.EditColumnsContent
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Edit columns on the routine editor's exercise cards (SAN-199, PRD 4.5 and 4.10). */
@RunWith(AndroidJUnit4::class)
class RoutineEditorColumnsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    private val note = "Applies to this exercise everywhere right away, without waiting for the routine's Save."

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    // ---- Helpers ----

    private fun exerciseId(name: String): Long = runBlocking { container.exercises.findByName(name)!!.id }

    private fun setColumns(exercise: String, columns: List<FieldType>) = runBlocking {
        container.writes.run { container.exercises.setColumns(exerciseId(exercise), columns) }
    }

    private fun storedColumns(exercise: String): List<FieldType> = runBlocking {
        container.writes.drain()
        container.exercises.get(exerciseId(exercise))!!.columns
    }

    private fun plan(weightKg: Double? = null, reps: Int? = null) =
        RoutineSet(0, SetValues(weightKg = weightKg, reps = reps), 0)

    private fun seed(name: String, vararg entries: Pair<String, List<RoutineSet>>): Long = runBlocking {
        container.writes.run {
            container.routines.create(name, entries.map { RoutineEntry(exerciseId(it.first), it.second) })!!
        }
    }

    private fun stored(id: Long): Routine = runBlocking {
        container.writes.drain()
        container.routines.get(id)!!
    }

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.START_WORKOUT)
            block(it)
        }
    }

    private fun pick(exercise: String) {
        compose.waitForTag(TestTags.PICKER_SCREEN)
        compose.onNodeWithTag(TestTags.PICKER_SEARCH).performTextInput(exercise)
        compose.waitForTag(TestTags.pickerItem(exercise))
        compose.onNodeWithTag(TestTags.pickerItem(exercise)).performClick()
    }

    private fun openNew(name: String, vararg exercises: String) {
        compose.onNodeWithTag(TestTags.ROUTINE_NEW).performClick()
        compose.waitForTag(TestTags.EDITOR_SCREEN)
        compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextInput(name)
        exercises.forEachIndexed { i, e ->
            compose.onNodeWithTag(TestTags.EDITOR_ADD_EXERCISE).performClick()
            pick(e)
            compose.waitForTag(TestTags.editorRow(i))
        }
    }

    private fun openEdit(routine: String) {
        compose.waitForTag(TestTags.routineMenu(routine))
        compose.onNodeWithTag(TestTags.routineMenu(routine)).performClick()
        compose.waitForTag(TestTags.ROUTINE_MENU_EDIT)
        compose.onNodeWithTag(TestTags.ROUTINE_MENU_EDIT).performClick()
        compose.waitForTag(TestTags.EDITOR_SCREEN)
    }

    private fun scrollTo(tag: String) {
        compose.waitForTag(TestTags.EDITOR_SCREEN)
        compose.waitUntil(10_000) {
            runCatching {
                compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag(tag))
                true
            }.getOrDefault(false)
        }
    }

    private fun cell(ex: Int, set: Int, field: FieldType) = TestTags.editorSetField(ex, set, field.name)

    private fun type(ex: Int, set: Int, field: FieldType, text: String) {
        scrollTo(cell(ex, set, field))
        compose.onNodeWithTag(cell(ex, set, field)).performTextReplacement(text)
    }

    private fun text(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun text(ex: Int, set: Int, field: FieldType) = text(cell(ex, set, field))

    private fun waitForText(ex: Int, set: Int, field: FieldType, expected: String) {
        scrollTo(cell(ex, set, field))
        try {
            compose.waitUntil(5_000) { text(ex, set, field) == expected }
        } catch (e: Throwable) {
            throw AssertionError("${cell(ex, set, field)} shows '${text(ex, set, field)}', expected '$expected'", e)
        }
    }

    private fun isCalculated(tag: String): Boolean =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.StateDescription) == "calculated"

    private fun save(routine: String) {
        // Save waits while a refresh of the draft is in flight.
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag(TestTags.EDITOR_SAVE).assertIsEnabled() }.isSuccess }
        compose.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        compose.waitForTag(TestTags.routineCard(routine))
    }

    private fun hasHeader(ex: Int, field: String) =
        compose.onAllNodesWithTag(TestTags.editorColumnHeader(ex, field)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForHeader(ex: Int, field: String) = compose.waitUntil(5_000) { hasHeader(ex, field) }

    private fun waitForNoHeader(ex: Int, field: String) = compose.waitUntil(5_000) { !hasHeader(ex, field) }

    private fun headerLeft(ex: Int, field: String) =
        compose.onNodeWithTag(TestTags.editorColumnHeader(ex, field)).fetchSemanticsNode().boundsInRoot.left

    private fun openColumns(ex: Int, firstColumn: String) {
        scrollTo(TestTags.editorEditColumns(ex))
        compose.onNodeWithTag(TestTags.editorEditColumns(ex)).performClick()
        compose.waitForTag(TestTags.columnRow(firstColumn))
    }

    /** Opens the dialog, applies [change] to it and presses Save. */
    private fun changeColumns(ex: Int, firstColumn: String, change: () -> Unit) {
        openColumns(ex, firstColumn)
        change()
        compose.onNodeWithTag(TestTags.CONFIRM).performClick()
        waitGone(TestTags.columnRow(firstColumn))
    }

    private fun waitGone(tag: String) = compose.waitUntilGone(hasTestTag(tag))

    private fun remove(field: String) = compose.onNodeWithTag(TestTags.columnRemove(field)).performClick()

    private fun add(field: String) = compose.onNodeWithTag(TestTags.columnAdd(field)).performClick()

    private fun leaveWithoutAsking() {
        compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
        compose.waitForTag(TestTags.START_WORKOUT)
    }

    // ---- Tests ----

    @Test
    fun theButtonOpensTheDialogWithTheColumnsAndTheNoteAndCancelChangesNothing() {
        seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch {
            openEdit("Push")
            openColumns(0, "WEIGHT")
            compose.onNodeWithTag(TestTags.columnRow("REPS")).assertIsDisplayed()
            compose.onNodeWithText(note).assertIsDisplayed()
            remove("REPS")
            add("RPE")
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            waitGone(TestTags.columnRow("WEIGHT"))
            compose.waitForIdle()
            assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), storedColumns("Bench Press"))
            assertTrue(hasHeader(0, "REPS"))
            assertFalse(hasHeader(0, "RPE"))
            waitForText(0, 0, FieldType.WEIGHT, "100")
            waitForText(0, 0, FieldType.REPS, "5")
            leaveWithoutAsking()
        }
    }

    @Test
    fun addingAColumnStoresItAtOnceAndKeepsTypedValues() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5), plan(110.0, 3)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            type(0, 1, FieldType.REPS, "4")
            waitForText(0, 1, FieldType.REPS, "4")
            changeColumns(0, "WEIGHT") { add("RPE") }
            // Stored without the routine's Save.
            assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS, FieldType.RPE), storedColumns("Bench Press"))
            waitForHeader(0, "RPE")
            waitForText(0, 0, FieldType.RPE, "")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            waitForText(0, 0, FieldType.REPS, "5")
            waitForText(0, 1, FieldType.WEIGHT, "110")
            waitForText(0, 1, FieldType.REPS, "4")
            // The routine itself is still as stored: the typed 4 was not saved.
            assertEquals(listOf(5, 3), stored(id).exercises.single().sets.map { it.values.reps })
            save("Push")
            assertEquals(listOf(5, 4), stored(id).exercises.single().sets.map { it.values.reps })
        }
    }

    @Test
    fun aRemovedColumnIsHiddenAndComesBackWithItsValuesBeforeAndAfterSave() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            // A value typed in this session before its column goes away.
            type(0, 0, FieldType.WEIGHT, "105")
            waitForText(0, 0, FieldType.WEIGHT, "105")
            changeColumns(0, "WEIGHT") { remove("WEIGHT") }
            waitForNoHeader(0, "WEIGHT")
            waitForText(0, 0, FieldType.REPS, "5")
            // Back before Save: the typed value, not the stored one.
            changeColumns(0, "REPS") { add("WEIGHT") }
            waitForHeader(0, "WEIGHT")
            waitForText(0, 0, FieldType.WEIGHT, "105")
            // Gone again, then the routine is saved with the column hidden.
            changeColumns(0, "REPS") { remove("WEIGHT") }
            waitForNoHeader(0, "WEIGHT")
            save("Push")
            assertEquals(listOf(FieldType.REPS), storedColumns("Bench Press"))
            // Reopened: still hidden; added back, the typed value (not the old 100) returns.
            openEdit("Push")
            waitForText(0, 0, FieldType.REPS, "5")
            assertFalse(hasHeader(0, "WEIGHT"))
            changeColumns(0, "REPS") { add("WEIGHT") }
            waitForText(0, 0, FieldType.WEIGHT, "105")
            leaveWithoutAsking()
        }
        assertEquals(listOf(FieldType.REPS, FieldType.WEIGHT), storedColumns("Bench Press"))
        assertEquals(105.0, stored(id).exercises.single().sets.single().values.weightKg!!, 0.001)
    }

    @Test
    fun aStoredValueOfARemovedColumnComesBackAfterReopening() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            changeColumns(0, "WEIGHT") { remove("WEIGHT") }
            waitForNoHeader(0, "WEIGHT")
            leaveWithoutAsking() // the column change alone asks nothing, and is not undone
            assertEquals(listOf(FieldType.REPS), storedColumns("Bench Press"))
            openEdit("Push")
            waitForText(0, 0, FieldType.REPS, "5")
            changeColumns(0, "REPS") { add("WEIGHT") }
            waitForText(0, 0, FieldType.WEIGHT, "100")
            leaveWithoutAsking()
        }
        assertEquals(100.0, stored(id).exercises.single().sets.single().values.weightKg!!, 0.001)
    }

    @Test
    fun addingSpeedShowsTheCalculatedValueAndAHiddenColumnTakesNoPartInCalculation() {
        setColumns("Treadmill run", listOf(FieldType.DISTANCE, FieldType.DURATION))
        launch {
            openNew("Run", "Treadmill run")
            type(0, 0, FieldType.DISTANCE, "1")
            type(0, 0, FieldType.DURATION, "500")
            changeColumns(0, "DISTANCE") { add("SPEED") }
            waitForText(0, 0, FieldType.DURATION, "5:00")
            waitForText(0, 0, FieldType.SPEED, "12.0")
            assertTrue(isCalculated(cell(0, 0, FieldType.SPEED)))
            waitForText(0, 0, FieldType.DISTANCE, "1.00")
            // Distance goes away: the speed that was calculated from it is not shown any more,
            // and a later duration edit does not calculate from the hidden distance.
            changeColumns(0, "DISTANCE") { remove("DISTANCE") }
            waitForNoHeader(0, "DISTANCE")
            waitForText(0, 0, FieldType.SPEED, "")
            type(0, 0, FieldType.DURATION, "1000")
            waitForText(0, 0, FieldType.SPEED, "")
            // And it is back in the calculation when the column returns.
            changeColumns(0, "DURATION") { add("DISTANCE") }
            waitForText(0, 0, FieldType.DISTANCE, "1.00")
            leaveDiscarding()
        }
    }

    private fun leaveDiscarding() {
        compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
        compose.waitForTag(TestTags.CONFIRM)
        compose.onNodeWithTag(TestTags.CONFIRM).performClick()
        compose.waitForTag(TestTags.START_WORKOUT)
    }

    @Test
    fun reorderingColumnsReordersTheTableAndKeepsEachValueUnderItsField() {
        seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            compose.waitUntil(5_000) { headerLeft(0, "WEIGHT") < headerLeft(0, "REPS") }
            changeColumns(0, "WEIGHT") { compose.onNodeWithTag(TestTags.columnUp("REPS")).performClick() }
            compose.waitUntil(5_000) { headerLeft(0, "REPS") < headerLeft(0, "WEIGHT") }
            waitForText(0, 0, FieldType.REPS, "5")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            assertTrue(
                compose.onNodeWithTag(cell(0, 0, FieldType.REPS)).fetchSemanticsNode().boundsInRoot.left <
                    compose.onNodeWithTag(cell(0, 0, FieldType.WEIGHT)).fetchSemanticsNode().boundsInRoot.left,
            )
            assertEquals(listOf(FieldType.REPS, FieldType.WEIGHT), storedColumns("Bench Press"))
            leaveWithoutAsking()
        }
    }

    @Test
    fun theSameExerciseTwiceBothCardsFollow() {
        launch {
            openNew("Twice", "Bench Press", "Bench Press")
            type(1, 0, FieldType.WEIGHT, "50")
            waitForText(1, 0, FieldType.WEIGHT, "50")
            changeColumns(1, "WEIGHT") { add("RPE") }
            waitForHeader(0, "RPE")
            waitForHeader(1, "RPE")
            waitForText(1, 0, FieldType.WEIGHT, "50")
            changeColumns(0, "WEIGHT") { remove("REPS") }
            waitForNoHeader(0, "REPS")
            waitForNoHeader(1, "REPS")
            leaveDiscarding()
        }
    }

    @Test
    fun aColumnChangeAloneIsNotAnUnsavedChangeButATypedValueStillAsks() {
        seed("Push", "Bench Press" to listOf(plan(100.0, 5)), "Treadmill run" to listOf(RoutineSet()))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            changeColumns(0, "WEIGHT") { add("RPE") }
            waitForHeader(0, "RPE")
            changeColumns(0, "WEIGHT") { remove("WEIGHT") }
            waitForNoHeader(0, "WEIGHT")
            changeColumns(0, "REPS") { add("WEIGHT") }
            waitForText(0, 0, FieldType.WEIGHT, "100")
            // The run's columns change and come back, gaining the stored values.
            changeColumns(1, "DISTANCE") { remove("SPEED"); add("INCLINE") }
            waitForHeader(1, "INCLINE")
            changeColumns(1, "DISTANCE") { add("SPEED"); remove("INCLINE") }
            waitForHeader(1, "SPEED")
            leaveWithoutAsking()

            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            type(0, 0, FieldType.REPS, "6")
            changeColumns(0, "WEIGHT") { remove("REPS") }
            waitForNoHeader(0, "REPS")
            // The typed value is hidden now, but it is still an unsaved change.
            compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            waitForNoHeader(0, "REPS")
            leaveDiscarding()
        }
    }

    @Test
    fun anEntryBeingTypedWhenTheDialogOpensIsKeptAndAnUnfinishedOneIsResolvedAsOnSave() {
        setColumns("Bench Press", listOf(FieldType.WEIGHT, FieldType.DURATION))
        launch {
            openNew("Half", "Bench Press")
            // A complete entry, the cell still focused.
            scrollTo(cell(0, 0, FieldType.WEIGHT))
            compose.onNodeWithTag(cell(0, 0, FieldType.WEIGHT)).performTextInput("62.5")
            changeColumns(0, "WEIGHT") { add("REPS") }
            waitForText(0, 0, FieldType.WEIGHT, "62.5")
            // An unfinished one, "5:", goes back to what the cell had (empty), as on Save.
            scrollTo(cell(0, 1, FieldType.DURATION))
            compose.onNodeWithTag(cell(0, 1, FieldType.DURATION)).performTextInput("5")
            compose.onNodeWithTag(cell(0, 1, FieldType.DURATION)).performTextInput(":")
            changeColumns(0, "WEIGHT") { add("RPE") }
            waitForText(0, 1, FieldType.DURATION, "")
            waitForText(0, 0, FieldType.WEIGHT, "62.5")
            save("Half")
        }
        val routine = runBlocking {
            container.writes.drain()
            container.routines.get(container.routines.routines.first().single().id)!!
        }
        assertEquals(62.5, routine.exercises.single().sets.first().values.weightKg!!, 0.001)
        assertEquals(null, routine.exercises.single().sets[1].values.durationS)
    }

    @Test
    fun theButtonIsDisabledWhileTheRoutineIsBeingSaved() {
        seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            scrollTo(TestTags.editorEditColumns(0))
            compose.onNodeWithTag(TestTags.editorEditColumns(0)).assertIsEnabled()
            val gate = CompletableDeferred<Unit>()
            try {
                container.writes.post { gate.await() }
                compose.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
                compose.waitUntil(5_000) {
                    runCatching { compose.onNodeWithTag(TestTags.editorEditColumns(0)).assertIsNotEnabled() }.isSuccess
                }
            } finally {
                gate.complete(Unit)
            }
            compose.waitForTag(TestTags.routineCard("Push"))
        }
    }

    @Test
    fun theOpenDialogWithAnUnsavedChoiceSurvivesRecreation() {
        seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch { scenario ->
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            openColumns(0, "WEIGHT")
            remove("REPS")
            add("RPE")
            compose.waitForIdle()
            scenario.recreate()
            compose.waitForTag(TestTags.columnRow("WEIGHT"))
            compose.onNodeWithText(note).assertIsDisplayed()
            compose.waitForTag(TestTags.columnRow("RPE"))
            assertEquals(0, compose.onAllNodesWithTag(TestTags.columnRow("REPS")).fetchSemanticsNodes().size)
            assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), storedColumns("Bench Press"))
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            waitGone(TestTags.columnRow("WEIGHT"))
            waitForHeader(0, "RPE")
            waitForNoHeader(0, "REPS")
            assertEquals(listOf(FieldType.WEIGHT, FieldType.RPE), storedColumns("Bench Press"))
            leaveWithoutAsking()
        }
    }

    @Test
    fun theColumnChangeReachesOtherRoutinesAndAWorkoutInProgressWithoutTheRoutinesSave() {
        seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        val pull = seed("Pull", "Bench Press" to listOf(plan(50.0, 8)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            val workout = runBlocking {
                container.writes.run {
                    val w = container.workouts.startWorkout("Now")
                    container.workouts.addExercise(w, exerciseId("Bench Press"))
                    w
                }
            }
            changeColumns(0, "WEIGHT") { add("RPE") }
            waitForHeader(0, "RPE")
            val expected = listOf(FieldType.WEIGHT, FieldType.REPS, FieldType.RPE)
            assertEquals(expected, stored(pull).exercises.single().columns)
            assertEquals(expected, runBlocking { container.workouts.getWorkout(workout)!!.exercises.single().columns })
            leaveWithoutAsking()
        }
    }

    // ---- Pending column change (B1) ----

    private fun newViewModel(routineId: Long): RoutineEditorViewModel {
        var vm: RoutineEditorViewModel? = null
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm = RoutineEditorViewModel(
                routineId, container.routines, container.exercises, container.writes, SavedStateHandle(),
            )
        }
        return vm!!
    }

    private fun ready(vm: RoutineEditorViewModel) = vm.state.value as? EditorState.Ready

    /** The view model is not thread-safe: every direct call runs on the main thread. */
    private fun onMain(block: () -> Unit) =
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    /** The draft is loaded and no column write or refresh is in flight. */
    private fun awaitSettled(vm: RoutineEditorViewModel) =
        await("the draft to settle") { ready(vm)?.let { it.draft.exercises.isNotEmpty() && !it.columnsPending } == true }

    private fun await(what: String, ok: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            if (ok()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out waiting for $what")
    }

    @Test
    fun aSaveAndAnotherDialogWaitForTheColumnRefreshSoAStoredValueIsNotOverwritten() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        setColumns("Bench Press", listOf(FieldType.REPS)) // the stored 100 is hidden now
        val vm = newViewModel(id)
        awaitSettled(vm)
        val key = ready(vm)!!.draft.exercises.single().key
        val gate = CompletableDeferred<Unit>()
        try {
            container.writes.post { gate.await() }
            var saved = false
            onMain {
                vm.setColumns(key, listOf(FieldType.REPS, FieldType.WEIGHT))
                vm.save { saved = true }
                vm.setColumns(key, listOf(FieldType.REPS)) // would revert the change just made
            }
            assertTrue(ready(vm)!!.columnsPending)
            Thread.sleep(300)
            assertFalse("save ran while the change was pending", saved)
            assertFalse(ready(vm)!!.saving)
            assertEquals(listOf(FieldType.REPS), ready(vm)!!.draft.exercises.single().columns)
        } finally {
            gate.complete(Unit)
        }
        await("the refresh") {
            val r = ready(vm)
            r != null && !r.columnsPending && r.draft.exercises.single().sets.single().values.weightKg == 100.0
        }
        assertEquals(listOf(FieldType.REPS, FieldType.WEIGHT), storedColumns("Bench Press"))
        var saved = false
        onMain { vm.save { saved = true } }
        await("the save") { saved }
        assertEquals(100.0, stored(id).exercises.single().sets.single().values.weightKg!!, 0.001)
    }

    @Test
    fun aFailedColumnWriteDoesNotLeaveSaveDisabled() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        val vm = newViewModel(id)
        awaitSettled(vm)
        val key = ready(vm)!!.draft.exercises.single().key
        // Six columns: the repository refuses them, so the write fails and `then` never runs.
        onMain { vm.setColumns(key, FieldType.entries.take(6)) }
        await("the failed write to be over") { ready(vm)?.columnsPending == false }
        assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), storedColumns("Bench Press"))
        var saved = false
        onMain { vm.save { saved = true } }
        await("the save") { saved }
    }

    @Test
    fun aResumeRefreshCountsAsPendingSoSaveWaitsForIt() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        val vm = newViewModel(id)
        awaitSettled(vm)
        var pending = false
        var savingNow = true
        var saved = false
        onMain {
            // As ON_RESUME does. The refresh cannot end while this main-thread block runs.
            vm.dropMissingExercises()
            pending = ready(vm)!!.columnsPending
            vm.save { saved = true }
            savingNow = ready(vm)!!.saving
        }
        assertTrue(pending)
        assertFalse("save started during a refresh", savingNow)
        awaitSettled(vm)
        assertFalse(saved)
        onMain { vm.save { saved = true } }
        await("the save") { saved }
    }

    @Test
    fun overlappingRefreshesEndOnTheStoredColumns() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        val vm = newViewModel(id)
        awaitSettled(vm)
        val key = ready(vm)!!.draft.exercises.single().key
        repeat(10) { i ->
            val target = if (i % 2 == 0) listOf(FieldType.REPS) else listOf(FieldType.WEIGHT, FieldType.REPS)
            // A column change followed at once by a resume refresh, which may read before or after the commit.
            onMain {
                vm.setColumns(key, target)
                vm.dropMissingExercises()
            }
            awaitSettled(vm)
            assertEquals(target, storedColumns("Bench Press"))
            assertEquals("round $i", target, ready(vm)!!.draft.exercises.single().columns)
        }
        assertEquals(100.0, ready(vm)!!.draft.exercises.single().sets.single().values.weightKg!!, 0.001)
        var saved = false
        onMain { vm.save { saved = true } }
        await("the save") { saved }
        assertEquals(100.0, stored(id).exercises.single().sets.single().values.weightKg!!, 0.001)
    }

    @Test
    fun saveAndEditColumnsAreDisabledWhileAColumnChangeIsBeingStoredAndTheStoredValueSurvives() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        setColumns("Bench Press", listOf(FieldType.REPS))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.REPS, "5")
            val gate = CompletableDeferred<Unit>()
            try {
                container.writes.post { gate.await() }
                changeColumns(0, "REPS") { add("WEIGHT") }
                compose.onNodeWithTag(TestTags.EDITOR_SAVE).assertIsNotEnabled()
                scrollTo(TestTags.editorEditColumns(0))
                compose.onNodeWithTag(TestTags.editorEditColumns(0)).assertIsNotEnabled()
                // Typing stays possible.
                type(0, 0, FieldType.REPS, "6")
            } finally {
                gate.complete(Unit)
            }
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithTag(TestTags.EDITOR_SAVE).assertIsEnabled() }.isSuccess
            }
            scrollTo(TestTags.editorEditColumns(0))
            compose.onNodeWithTag(TestTags.editorEditColumns(0)).assertIsEnabled()
            waitForText(0, 0, FieldType.WEIGHT, "100")
            waitForText(0, 0, FieldType.REPS, "6")
            save("Push")
        }
        val set = stored(id).exercises.single().sets.single()
        assertEquals(100.0, set.values.weightKg!!, 0.001)
        assertEquals(6, set.values.reps)
    }

    // ---- Layout ----

    @Test
    fun atLargeFontScaleFiveColumnsInTheDialogShowTheNoteTheLimitAndWholeRows() {
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity {
            it.setContent {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                    SetlistTheme {
                        Box(Modifier.width(264.dp).testTag("dialogContent")) {
                            EditColumnsContent(columns = fiveColumns, onChange = {}, note = note)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val content = compose.onNodeWithTag("dialogContent").fetchSemanticsNode().boundsInRoot
        val noteNode = compose.onNodeWithText(note).fetchSemanticsNode()
        val layout = layoutOf(noteNode)
        assertEquals("the test must run at 130% font", 1.3f, layout.layoutInput.density.fontScale, 0.001f)
        assertFalse("the note is clipped", layout.didOverflowHeight || layout.didOverflowWidth)
        within(content, noteNode.boundsInRoot)
        compose.onNodeWithText(note).assertIsDisplayed()
        val limit = "A set can have at most ${FieldType.MAX_COLUMNS} columns."
        compose.onNodeWithText(limit).assertIsDisplayed()
        val limitNode = compose.onNodeWithText(limit).fetchSemanticsNode()
        val limitLayout = layoutOf(limitNode)
        assertFalse("the limit line is cut in height", limitLayout.didOverflowHeight)
        within(content, limitNode.boundsInRoot)
        for (line in 0 until limitLayout.lineCount) {
            val w = limitLayout.getLineRight(line) - limitLayout.getLineLeft(line)
            assertTrue("limit line $line is clipped: $w in ${limitNode.boundsInRoot}", w <= limitNode.boundsInRoot.width + 1f)
        }
        val minHeight = 48 * compose.onNodeWithTag("dialogContent").fetchSemanticsNode().layoutInfo.density.density - 0.5f
        for (field in fiveColumns) {
            compose.onNodeWithTag(TestTags.columnRow(field.name)).assertIsDisplayed()
            val row = compose.onNodeWithTag(TestTags.columnRow(field.name)).fetchSemanticsNode().boundsInRoot
            assertTrue("row $field under 48 dp: $row", row.height >= minHeight)
            within(content, row)
            for (tag in listOf(TestTags.columnUp(field.name), TestTags.columnDown(field.name), TestTags.columnRemove(field.name))) {
                // Enabled or not, each button is whole inside its row.
                val b = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
                within(content, b)
            }
        }
        scenario.close()
    }

    private val fiveColumns = listOf(
        FieldType.WEIGHT, FieldType.DISTANCE, FieldType.DURATION, FieldType.PACE, FieldType.INCLINE,
    )

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertTrue("no text layout on ${node.config}", action != null && action(results))
        return results.first()
    }

    private fun within(frame: Rect, r: Rect) {
        assertTrue("$r leaves $frame", r.left >= frame.left - 0.5f && r.right <= frame.right + 0.5f)
    }

    @Test
    fun atLargeFontScaleWithFiveColumnsBothBottomButtonsAreWholeAndDoNotOverlapAndTheNoteIsNotClipped() {
        val units = UnitPrefs.METRIC
        val exercise = DraftExercise(
            key = 1, exerciseId = 1, name = "Treadmill run with a long name", columns = fiveColumns,
            sets = listOf(DraftSet(1, 1, SetValues.EMPTY, 0)),
        )
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity {
            it.setContent {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                    SetlistTheme {
                        Box(Modifier.width(360.dp).testTag("frame")) {
                            Box(Modifier.padding(horizontal = 8.dp)) {
                                RoutineExerciseCard(
                                    index = 0, count = 1, exercise = exercise, version = 0, units = units,
                                    onSetField = { _, _, _ -> 0L }, editSeqNow = { 0L },
                                    onAddSet = {}, onRemoveSet = {}, onMove = {}, onRemove = {}, onEditColumns = {},
                                )
                            }
                        }
                        // The dialog's content at the narrowest a phone's dialog leaves it
                        // (360 dp wide, 24 dp margins and 24 dp dialog padding on each side).
                        Box(Modifier.width(264.dp).testTag("dialogContent")) {
                            EditColumnsContent(columns = fiveColumns.take(4), onChange = {}, note = note)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val frame = compose.onNodeWithTag("frame").fetchSemanticsNode().boundsInRoot
        val density = compose.onNodeWithTag("frame").fetchSemanticsNode().layoutInfo.density.density
        val min = 48 * density - 0.5f
        val add = compose.onNodeWithTag(TestTags.editorAddSet(0)).fetchSemanticsNode().boundsInRoot
        val edit = compose.onNodeWithTag(TestTags.editorEditColumns(0)).fetchSemanticsNode().boundsInRoot
        for ((name, b) in listOf("Add set" to add, "Edit columns" to edit)) {
            assertTrue("$name under 48 dp high: $b", b.height >= min)
            within(frame, b)
        }
        assertFalse("the buttons overlap: $add and $edit", add.overlaps(edit))
        for ((tag, label) in listOf(
            TestTags.editorAddSet(0) to "Add set", TestTags.editorEditColumns(0) to "Edit columns",
        )) {
            val textNode = compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                .fetchSemanticsNode()
            val layout = layoutOf(textNode)
            assertEquals("the test must run at 130% font", 1.3f, layout.layoutInput.density.fontScale, 0.001f)
            assertEquals("'$label' wraps", 1, layout.lineCount)
            val button = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
            assertTrue("'$label' is clipped: $lineWidth in ${textNode.boundsInRoot}", lineWidth <= textNode.boundsInRoot.width + 1f)
            assertFalse("'$label' is cut in height", layout.didOverflowHeight)
            assertTrue(
                "'$label' leaves its button: ${textNode.boundsInRoot} in $button",
                textNode.boundsInRoot.left >= button.left - 0.5f && textNode.boundsInRoot.right <= button.right + 0.5f &&
                    textNode.boundsInRoot.top >= button.top - 0.5f && textNode.boundsInRoot.bottom <= button.bottom + 0.5f,
            )
        }
        // The dialog's note: all of it shown, with the Save and Cancel buttons.
        compose.onNodeWithText(note).assertIsDisplayed()
        val noteNode = compose.onNodeWithText(note).fetchSemanticsNode()
        val noteLayout = layoutOf(noteNode)
        assertEquals("the test must run at 130% font", 1.3f, noteLayout.layoutInput.density.fontScale, 0.001f)
        val content = compose.onNodeWithTag("dialogContent").fetchSemanticsNode().boundsInRoot
        within(content, noteNode.boundsInRoot)
        assertTrue("the note's last line is outside the content", noteNode.boundsInRoot.bottom <= content.bottom + 0.5f)
        assertFalse("the note is clipped", noteLayout.didOverflowHeight || noteLayout.didOverflowWidth)
        assertTrue(
            "the note is cut: ${noteNode.boundsInRoot} for ${noteLayout.size}",
            noteNode.boundsInRoot.height >= noteLayout.size.height - 1f,
        )
        // Four columns offer two rows of chips: the last chip is whole without scrolling.
        compose.onNodeWithTag(TestTags.columnAdd("RPE")).assertIsDisplayed()
        val chip = compose.onNodeWithTag(TestTags.columnAdd("RPE")).fetchSemanticsNode().boundsInRoot
        assertTrue("the last chip is cut: $chip in $content", chip.bottom <= content.bottom + 0.5f)
        scenario.close()
    }
}
