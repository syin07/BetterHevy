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
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import android.os.Parcel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.DistanceUnit
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
import app.setlist.ui.common.TestTags
import app.setlist.ui.routines.DraftExercise
import app.setlist.ui.routines.DraftSet
import app.setlist.ui.routines.EditorState
import app.setlist.ui.routines.RoutineEditorViewModel
import app.setlist.ui.routines.RoutineExerciseCard
import app.setlist.ui.theme.SetlistTheme
import app.setlist.waitForTag
import app.setlist.waitUntilGone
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

/** The planned-value set table of the routine editor (SAN-196). */
@RunWith(AndroidJUnit4::class)
class RoutineEditorPlanTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    // ---- Helpers ----

    private fun exerciseId(name: String): Long = runBlocking { container.exercises.findByName(name)!!.id }

    private fun setColumns(exercise: String, columns: List<FieldType>) = runBlocking {
        container.writes.run { container.exercises.setColumns(exerciseId(exercise), columns) }
    }

    private fun setUnits(weight: WeightUnit, distance: DistanceUnit) = runBlocking {
        container.writes.run {
            container.settings.setWeightUnit(weight)
            container.settings.setDistanceUnit(distance)
        }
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

    private fun storedOnly(): Routine = runBlocking {
        container.writes.drain()
        val list = container.routines.routines.first()
        container.routines.get(list.single().id)!!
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

    private fun click(tag: String) {
        scrollTo(tag)
        compose.onNodeWithTag(tag).performClick()
    }

    private fun save(routine: String) {
        compose.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        compose.waitForTag(TestTags.routineCard(routine))
    }

    // ---- Tests ----

    @Test
    fun aNewExerciseStartsWithThreeEmptyRowsAndItsColumns() = launch {
        openNew("Push", "Bench Press")
        for (set in 0..2) {
            for (field in listOf(FieldType.WEIGHT, FieldType.REPS)) {
                scrollTo(cell(0, set, field))
                compose.onNodeWithTag(cell(0, set, field)).assertIsDisplayed()
                assertEquals("", text(0, set, field))
            }
        }
        compose.onNodeWithTag(TestTags.editorColumnHeader(0, "WEIGHT")).assertIsDisplayed()
        compose.onNodeWithTag(TestTags.editorColumnHeader(0, "REPS")).assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag(TestTags.editorSetRow(0, 3))).fetchSemanticsNodes().isEmpty())
        // Every field may stay empty.
        save("Push")
        val routine = storedOnly()
        assertEquals(3, routine.exercises.single().sets.size)
        assertTrue(routine.exercises.single().sets.all { it.values.isEmpty })
    }

    @Test
    fun typedValuesAreStoredInSiUnitsWithTheUnitSettingApplied() {
        setUnits(WeightUnit.LB, DistanceUnit.MI)
        setColumns("Bench Press", listOf(FieldType.WEIGHT, FieldType.REPS, FieldType.DISTANCE))
        launch {
            openNew("Imperial", "Bench Press")
            compose.onNodeWithTag(TestTags.editorColumnHeader(0, "WEIGHT")).assertIsDisplayed()
            type(0, 0, FieldType.WEIGHT, "100")
            type(0, 0, FieldType.REPS, "5")
            type(0, 0, FieldType.DISTANCE, "2")
            save("Imperial")
        }
        val set = storedOnly().exercises.single().sets.first()
        assertEquals(100 * 0.45359237, set.values.weightKg!!, 0.01)
        assertEquals(5, set.values.reps)
        assertEquals(2 * 1609.344, set.values.distanceM!!, 1.0)
        assertNull(storedOnly().exercises.single().sets[1].values.weightKg)
    }

    @Test
    fun theThirdOfDistanceDurationAndSpeedIsCalculatedAndTypedValuesWin() {
        setColumns("Bench Press", listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED))
        launch {
            openNew("Run", "Bench Press")
            type(0, 0, FieldType.DISTANCE, "1")
            type(0, 0, FieldType.DURATION, "500")
            waitForText(0, 0, FieldType.SPEED, "12.0")
            assertTrue(isCalculated(cell(0, 0, FieldType.SPEED)))
            assertTrue(!isCalculated(cell(0, 0, FieldType.DISTANCE)))
            // A typed value always wins: typing a speed makes it typed.
            type(0, 1, FieldType.DISTANCE, "1")
            type(0, 1, FieldType.DURATION, "500")
            waitForText(0, 1, FieldType.SPEED, "12.0")
            type(0, 1, FieldType.SPEED, "10")
            waitForText(0, 1, FieldType.SPEED, "10")
            compose.waitUntil(5_000) { !isCalculated(cell(0, 1, FieldType.SPEED)) }
            save("Run")
        }
        val sets = storedOnly().exercises.single().sets
        assertEquals(1000.0, sets[0].values.distanceM!!, 0.001)
        assertEquals(300.0, sets[0].values.durationS!!, 0.001)
        assertEquals(1000.0 / 300.0, sets[0].values.speedMps!!, 0.001)
        assertTrue(app.setlist.core.AutoCalc.isAuto(sets[0].autoMask, FieldType.SPEED))
        assertEquals(10.0 / 3.6, sets[1].values.speedMps!!, 0.001)
        assertTrue(!app.setlist.core.AutoCalc.isAuto(sets[1].autoMask, FieldType.SPEED))
    }

    @Test
    fun aWrongDurationIsRejectedAsOnTheWorkoutScreen() {
        setColumns("Bench Press", listOf(FieldType.DURATION, FieldType.REPS))
        launch {
            openNew("Bad", "Bench Press")
            type(0, 0, FieldType.DURATION, "5:7")
            // Leaving the cell drops the entry that is not a valid duration.
            type(0, 0, FieldType.REPS, "3")
            waitForText(0, 0, FieldType.DURATION, "")
            save("Bad")
        }
        val set = storedOnly().exercises.single().sets.first()
        assertNull(set.values.durationS)
        assertEquals(3, set.values.reps)
    }

    @Test
    fun addSetCopiesTheRowAboveAndStopsAtTwenty() = launch {
        openNew("Many", "Bench Press")
        type(0, 2, FieldType.WEIGHT, "50")
        type(0, 2, FieldType.REPS, "8")
        click(TestTags.editorAddSet(0))
        waitForText(0, 3, FieldType.WEIGHT, "50")
        waitForText(0, 3, FieldType.REPS, "8")
        repeat(16) {
            click(TestTags.editorAddSet(0))
        }
        scrollTo(TestTags.editorSetRow(0, 19))
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithTag(TestTags.editorAddSet(0)).assertIsNotEnabled() }.isSuccess
        }
        assertTrue(compose.onAllNodes(hasTestTag(TestTags.editorSetRow(0, 20))).fetchSemanticsNodes().isEmpty())
        save("Many")
        val sets = storedOnly().exercises.single().sets
        assertEquals(20, sets.size)
        assertEquals(50.0, sets[19].values.weightKg!!, 0.001)
    }

    @Test
    fun removeSetRemovesTheRightRowAndIsDisabledOnTheLastOne() = launch {
        openNew("Rows", "Bench Press")
        type(0, 0, FieldType.REPS, "1")
        type(0, 1, FieldType.REPS, "2")
        type(0, 2, FieldType.REPS, "3")
        click(TestTags.editorRemoveSet(0, 0))
        waitForText(0, 0, FieldType.REPS, "2")
        waitForText(0, 1, FieldType.REPS, "3")
        compose.waitUntilGone(hasTestTag(TestTags.editorSetRow(0, 2)))
        click(TestTags.editorRemoveSet(0, 1))
        waitForText(0, 0, FieldType.REPS, "2")
        compose.waitUntilGone(hasTestTag(TestTags.editorSetRow(0, 1)))
        compose.onNodeWithTag(TestTags.editorRemoveSet(0, 0)).assertIsNotEnabled()
        save("Rows")
        assertEquals(listOf(2), storedOnly().exercises.single().sets.map { it.values.reps })
    }

    @Test
    fun anExistingRoutineShowsItsValuesAndReorderingKeepsEachExercisesRows() {
        val id = seed(
            "Push",
            "Bench Press" to listOf(plan(100.0, 5)),
            "Squat" to listOf(plan(60.0, 8), plan(70.0, 6)),
            "Deadlift" to listOf(plan(120.0, 3)),
        )
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            waitForText(1, 1, FieldType.WEIGHT, "70")
            compose.onNodeWithTag(TestTags.editorDown(0)).performClick() // Squat, Bench, Deadlift
            waitForText(0, 1, FieldType.WEIGHT, "70")
            waitForText(1, 0, FieldType.WEIGHT, "100")
            click(TestTags.editorRemove(2)) // Deadlift
            compose.waitUntilGone(hasTestTag(TestTags.editorRow(2)))
            waitForText(0, 0, FieldType.REPS, "8")
            save("Push")
        }
        val routine = stored(id)
        assertEquals(listOf("Squat", "Bench Press"), routine.exercises.map { it.name })
        assertEquals(listOf(60.0, 70.0), routine.exercises[0].sets.map { it.values.weightKg })
        assertEquals(listOf(100.0), routine.exercises[1].sets.map { it.values.weightKg })
        assertEquals(listOf(5), routine.exercises[1].sets.map { it.values.reps })
    }

    @Test
    fun leavingAfterAChangedValueAsksAndDiscardingStoresNothing() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            type(0, 0, FieldType.WEIGHT, "105")
            waitForText(0, 0, FieldType.WEIGHT, "105")
            compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(TestTags.START_WORKOUT)
        }
        assertEquals(100.0, stored(id).exercises.single().sets.single().values.weightKg!!, 0.001)
    }

    @Test
    fun aChangedValueThatIsPutBackIsNotAChange() {
        seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.WEIGHT, "100")
            type(0, 0, FieldType.WEIGHT, "105")
            type(0, 0, FieldType.WEIGHT, "100")
            compose.waitForIdle()
            compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
            compose.waitForTag(TestTags.START_WORKOUT)
        }
    }

    @Test
    fun theDraftWithTypedValuesSurvivesRecreation() = launch { scenario ->
        openNew("Kept", "Bench Press")
        type(0, 1, FieldType.WEIGHT, "62.5")
        type(0, 1, FieldType.REPS, "7")
        compose.waitForIdle()
        scenario.recreate()
        compose.waitForTag(TestTags.editorRow(0))
        waitForText(0, 1, FieldType.WEIGHT, "62.5")
        waitForText(0, 1, FieldType.REPS, "7")
        waitForText(0, 0, FieldType.WEIGHT, "")
        save("Kept")
        val set = storedOnly().exercises.single().sets[1]
        assertEquals(62.5, set.values.weightKg!!, 0.001)
        assertEquals(7, set.values.reps)
    }

    /** The saved state as the system keeps it over process death: through a Parcel. */
    private fun throughParcel(handle: SavedStateHandle): SavedStateHandle {
        val bundle = handle.savedStateProvider().saveState()
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            parcel.setDataPosition(0)
            val read = parcel.readBundle(RoutineEditorViewModel::class.java.classLoader)
            return SavedStateHandle.createHandle(read, null)
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun theDraftIsRestoredFromTheSavedState() {
        val benchId = exerciseId("Bench Press")
        val handle = SavedStateHandle()
        val first = newViewModel(handle)
        first.addExercise(benchId)
        awaitDraft(first) { it.exercises.size == 1 }
        val ex = (first.state.value as EditorState.Ready).draft.exercises.single()
        first.setField(ex.key, ex.sets[0].key, FieldType.WEIGHT, 80.0)
        first.setField(ex.key, ex.sets[0].key, FieldType.REPS, 4.0)
        first.addSet(ex.key)
        first.setName("Saved")
        val expected = (first.state.value as EditorState.Ready).draft
        assertEquals(4, expected.exercises.single().sets.size)

        val restored = newViewModel(throughParcel(handle))
        val ready = restored.state.value as EditorState.Ready
        assertEquals(expected, ready.draft)
        assertTrue(ready.dirty)
        // New keys do not collide with the restored ones.
        restored.addSet(ex.key)
        val keys = (restored.state.value as EditorState.Ready).draft.exercises.single().sets.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun anExistingRoutineKeepsItsSetIdsOnTheDraftAndTheOriginalAfterARestore() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5), plan(90.0, 6)))
        setColumns("Bench Press", listOf(FieldType.REPS, FieldType.RPE)) // weight is hidden now
        val handle = SavedStateHandle()
        val first = newViewModel(handle, id)
        awaitDraft(first) { it.exercises.size == 1 }
        val ex = (first.state.value as EditorState.Ready).draft.exercises.single()
        first.setField(ex.key, ex.sets[0].key, FieldType.REPS, 9.0)
        val before = (first.state.value as EditorState.Ready).draft

        val restored = newViewModel(throughParcel(handle), id)
        val ready = restored.state.value as EditorState.Ready
        assertEquals(before, ready.draft)
        assertEquals(stored(id).exercises.single().sets.map { it.id }, ready.draft.exercises.single().sets.map { it.id })
        assertTrue(ready.dirty)
        // Putting the value back equals the restored original, ids and keys included.
        restored.setField(ex.key, ex.sets[0].key, FieldType.REPS, 5.0)
        assertTrue(!(restored.state.value as EditorState.Ready).dirty)
        restored.setField(ex.key, ex.sets[1].key, FieldType.REPS, 7.0)
        restored.save {}
        runBlocking { container.writes.drain() }
        setColumns("Bench Press", listOf(FieldType.WEIGHT, FieldType.REPS))
        val sets = stored(id).exercises.single().sets
        assertEquals(listOf(100.0, 90.0), sets.map { it.values.weightKg })
        assertEquals(listOf(5, 7), sets.map { it.values.reps })
    }

    @Test
    fun aDamagedSavedStateFallsBackToLoadingTheRoutine() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        val handle = SavedStateHandle()
        val first = newViewModel(handle, id)
        awaitDraft(first) { it.exercises.size == 1 }
        handle["draft_counts"] = intArrayOf(5) // five sets announced, one stored
        val restored = newViewModel(handle, id)
        awaitDraft(restored) { it.exercises.size == 1 && it.exercises.single().sets.size == 1 }
    }

    @Test
    fun removingTheSameExerciseKeyTwiceRemovesOnlyOne() {
        val handle = SavedStateHandle()
        val vm = newViewModel(handle)
        vm.addExercise(exerciseId("Bench Press"))
        awaitDraft(vm) { it.exercises.size == 1 }
        vm.addExercise(exerciseId("Squat"))
        awaitDraft(vm) { it.exercises.size == 2 }
        val key = (vm.state.value as EditorState.Ready).draft.exercises[0].key
        vm.remove(key)
        vm.remove(key)
        assertEquals(listOf("Squat"), (vm.state.value as EditorState.Ready).draft.exercises.map { it.name })
        vm.move(key, 1)
        assertEquals(1, (vm.state.value as EditorState.Ready).draft.exercises.size)
    }

    private fun newViewModel(handle: SavedStateHandle, routineId: Long? = null): RoutineEditorViewModel {
        var vm: RoutineEditorViewModel? = null
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm = RoutineEditorViewModel(routineId, container.routines, container.exercises, container.writes, handle)
        }
        return vm!!
    }

    private fun awaitDraft(vm: RoutineEditorViewModel, ok: (app.setlist.ui.routines.RoutineDraft) -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            val s = vm.state.value
            if (s is EditorState.Ready && ok(s.draft)) return
            Thread.sleep(20)
        }
        throw AssertionError("draft did not reach the expected state")
    }

    @Test
    fun aValueHiddenByARemovedColumnSurvivesEditingTheRoutine() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        setColumns("Bench Press", listOf(FieldType.REPS, FieldType.RPE))
        launch {
            openEdit("Push")
            waitForText(0, 0, FieldType.REPS, "5")
            type(0, 0, FieldType.REPS, "6")
            save("Push")
        }
        setColumns("Bench Press", listOf(FieldType.WEIGHT, FieldType.REPS))
        val set = stored(id).exercises.single().sets.single()
        assertEquals(100.0, set.values.weightKg!!, 0.001)
        assertEquals(6, set.values.reps)
        assertNotNull(set.values.reps)
    }

    private fun pauseAndResume(scenario: ActivityScenario<MainActivity>) {
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun hiddenColumnsTakePartInNeitherDisplayNorCalculationAndSaveStoresWhatWasShown() {
        setColumns("Bench Press", listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED))
        launch { scenario ->
            openNew("Cols", "Bench Press")
            type(0, 0, FieldType.DISTANCE, "1")
            type(0, 0, FieldType.DURATION, "500")
            waitForText(0, 0, FieldType.SPEED, "12.0")
            // The distance column goes away while the editor is open.
            setColumns("Bench Press", listOf(FieldType.DURATION, FieldType.SPEED, FieldType.REPS))
            pauseAndResume(scenario)
            compose.waitForTag(TestTags.editorColumnHeader(0, "REPS"))
            waitForText(0, 0, FieldType.SPEED, "") // lost its input: no longer shown
            // A later edit does not calculate from the hidden distance.
            type(0, 0, FieldType.DURATION, "1000")
            type(0, 0, FieldType.REPS, "4") // moves focus: the duration is settled
            waitForText(0, 0, FieldType.DURATION, "10:00")
            waitForText(0, 0, FieldType.SPEED, "")
            save("Cols")
        }
        val set = storedOnly().exercises.single().sets.first()
        assertEquals(600.0, set.values.durationS!!, 0.001)
        assertNull(set.values.speedMps)
        assertEquals(4, set.values.reps)
    }

    @Test
    fun aColumnThatComesBackWhileTheEditorIsOpenKeepsItsStoredPlannedValue() {
        val id = seed("Push", "Bench Press" to listOf(plan(100.0, 5)))
        setColumns("Bench Press", listOf(FieldType.REPS, FieldType.RPE))
        launch { scenario ->
            openEdit("Push")
            waitForText(0, 0, FieldType.REPS, "5")
            setColumns("Bench Press", listOf(FieldType.WEIGHT, FieldType.REPS))
            pauseAndResume(scenario)
            waitForText(0, 0, FieldType.WEIGHT, "100")
            save("Push")
        }
        assertEquals(100.0, stored(id).exercises.single().sets.single().values.weightKg!!, 0.001)
    }

    @Test
    fun savingWithAnUnfinishedEntryInAFocusedCellDropsTheUnfinishedEntry() {
        setColumns("Bench Press", listOf(FieldType.DURATION, FieldType.REPS))
        launch {
            openNew("Half", "Bench Press")
            type(0, 0, FieldType.DURATION, "5")
            scrollTo(cell(0, 0, FieldType.DURATION))
            compose.onNodeWithTag(cell(0, 0, FieldType.DURATION)).performTextInput(":") // "5:" is not complete
            save("Half")
        }
        assertNull(storedOnly().exercises.single().sets.first().values.durationS)
    }

    // ---- Layout ----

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

    /** The card as it ships: in a phone-wide frame, with the 8 dp side padding the editor's list gives it. */
    @Test
    fun fiveColumnsAtLargeFontScaleHaveNoClippedOrOverlappingCellsAndBigTargets() {
        val units = UnitPrefs.METRIC
        val values = SetValues(
            weightKg = 100.25, distanceM = 12_340.0, durationS = 5_025.0, speedMps = 1000.0 / 754.0, inclinePct = 12.5,
        )
        val shown = listOf("100.25", "12.34", "1:23:45", "12:34", "12.5")
        assertEquals(shown, fiveColumns.map { app.setlist.core.FieldCodec.format(it, values[it]!!, units) })
        val exercise = DraftExercise(
            key = 1, exerciseId = 1, name = "Treadmill run with a long name", columns = fiveColumns,
            sets = listOf(DraftSet(1, 1, values, 0), DraftSet(2, 2, SetValues.EMPTY, 0)),
        )
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity {
            it.setContent {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                    SetlistTheme {
                        Box(Modifier.width(411.dp).testTag("frame")) {
                            Box(Modifier.padding(horizontal = 8.dp)) {
                                RoutineExerciseCard(
                                    index = 0, count = 2, exercise = exercise, version = 0, units = units,
                                    onSetField = { _, _, _ -> 0L }, editSeqNow = { 0L },
                                    onAddSet = {}, onRemoveSet = {}, onMove = {}, onRemove = {},
                                    onEditColumns = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val frameNode = compose.onNodeWithTag("frame").fetchSemanticsNode()
        val frame = frameNode.boundsInRoot
        val density = frameNode.layoutInfo.density.density
        val min = 48 * density - 0.5f

        for (set in 0..1) {
            val cells = fiveColumns.map {
                compose.onNodeWithTag(TestTags.editorSetField(0, set, it.name)).fetchSemanticsNode()
            }
            val remove = compose.onNodeWithTag(TestTags.editorRemoveSet(0, set)).fetchSemanticsNode().boundsInRoot
            cells.forEachIndexed { i, node ->
                val b = node.boundsInRoot
                assertTrue("cell $i under 48 dp high", b.height >= min)
                within(frame, b)
                if (i < cells.size - 1) assertTrue("cell $i overlaps the next", b.right <= cells[i + 1].boundsInRoot.left + 0.5f)
                if (set == 0) {
                    assertEquals(shown[i], node.config.getOrNull(SemanticsProperties.EditableText)?.text)
                    val layout = layoutOf(node)
                    assertEquals("the test must run at 130% font", 1.3f, layout.layoutInput.density.fontScale, 0.001f)
                    assertEquals("value $i wraps", 1, layout.lineCount)
                    val width = layout.getLineRight(0) - layout.getLineLeft(0)
                    val sp = layout.layoutInput.style.fontSize.value
                    val pad = (if (sp >= 16f) 6f else if (sp >= 14f) 4f else 2f) * density
                    assertTrue("value $i has no room: $width + ${2 * pad} in ${b.width} at $sp sp", width + 2 * pad + 1f * density <= b.width)
                }
            }
            assertTrue("last cell overlaps the remove button", cells.last().boundsInRoot.right <= remove.left + 0.5f)
            assertTrue("remove button under 48 dp", remove.width >= min && remove.height >= min)
            within(frame, remove)
        }
        fiveColumns.forEach { field ->
            val header = compose.onNodeWithTag(TestTags.editorColumnHeader(0, field.name), useUnmergedTree = true)
                .fetchSemanticsNode()
            val lines = header.children.map { child ->
                child.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty() to child
            }.filter { it.first.isNotBlank() }
            val expectedLines = app.setlist.ui.workout.headerLines(field, units)
            assertEquals("header lines of $field", expectedLines, lines.map { it.first })
            lines.forEach { (text, child) ->
                val l = layoutOf(child)
                val w = l.getLineRight(0) - l.getLineLeft(0)
                assertTrue("header '$text' is clipped", w + 1f * density <= header.boundsInRoot.width)
            }
        }
        for (tag in listOf(
            TestTags.editorAddSet(0), TestTags.editorUp(0), TestTags.editorDown(0), TestTags.editorRemove(0),
        )) {
            val b = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag under 48 dp: $b", b.height >= min && (tag == TestTags.editorAddSet(0) || b.width >= min))
            within(frame, b)
        }
        scenario.close()
    }
}
