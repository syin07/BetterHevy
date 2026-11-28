package app.setlist.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.AutoCalc
import app.setlist.core.DistanceUnit
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import app.setlist.data.model.WorkoutDetail
import app.setlist.ui.common.TestTags
import app.setlist.waitForTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the active workout screen shows of the data layer: placeholders, tick-fill, units,
 * calculated values, notes and Edit columns (SAN-186).
 */
@RunWith(AndroidJUnit4::class)
class WorkoutFieldsUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container
    private var workoutId = 0L

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    // ---- Seeding ----

    /** A finished workout with one card of [exerciseName] holding [sets] (all ticked). */
    private fun seedFinished(exerciseName: String, vararg sets: SetValues) = runBlocking {
        container.writes.run {
            val id = container.workouts.startWorkout("Earlier")
            val exercise = container.exercises.findByName(exerciseName)!!
            container.workouts.addExercise(id, exercise.id, emptySets = sets.size)
            val ids = container.workouts.getWorkout(id)!!.exercises.single().sets.map { it.id }
            sets.forEachIndexed { i, values ->
                for (field in FieldType.entries) {
                    values[field]?.let { container.workouts.setField(ids[i], field, it) }
                }
                container.workouts.setDone(ids[i], true)
            }
            container.workouts.finishWorkout(id)
        }
    }

    private fun startActive(exerciseName: String, emptySets: Int = 1) = runBlocking {
        container.writes.run {
            workoutId = container.workouts.startWorkout()
            container.workouts.addExercise(
                workoutId,
                container.exercises.findByName(exerciseName)!!.id,
                emptySets = emptySets,
            )
        }
    }

    private fun detail(): WorkoutDetail = runBlocking {
        container.writes.drain()
        container.workouts.getWorkout(workoutId)!!
    }

    private fun setUnits(weight: WeightUnit, distance: DistanceUnit) = runBlocking {
        container.writes.run {
            container.settings.setWeightUnit(weight)
            container.settings.setDistanceUnit(distance)
        }
    }

    // ---- Reading the screen ----

    private fun openWorkout(firstTag: String = TestTags.setField(0, 0, "WEIGHT")) {
        compose.onNodeWithTag(TestTags.START_WORKOUT).performClick() // reads "Resume workout"
        compose.waitForTag(TestTags.WORKOUT_SCREEN)
        compose.waitForTag(firstTag)
    }

    private fun weight(set: Int) = TestTags.setField(0, set, "WEIGHT")

    private fun reps(set: Int) = TestTags.setField(0, set, "REPS")

    private fun text(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun waitForText(tag: String, expected: String) {
        try {
            compose.waitUntil(5_000) { text(tag) == expected }
        } catch (e: Throwable) {
            throw AssertionError("$tag shows '${text(tag)}', expected '$expected'", e)
        }
    }

    /** The greyed placeholder inside a cell, or null when none is shown. */
    private fun placeholder(tag: String): String? =
        compose.onAllNodes(
            hasAnyAncestor(hasTestTag(tag)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)
            ?.joinToString("") { it.text }

    private fun waitForPlaceholder(tag: String, expected: String?) {
        try {
            compose.waitUntil(5_000) { placeholder(tag) == expected }
        } catch (e: Throwable) {
            throw AssertionError("$tag placeholder is '${placeholder(tag)}', expected '$expected'", e)
        }
    }

    private fun isCalculated(tag: String): Boolean =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.StateDescription) == "calculated"

    private fun waitForCalculated(tag: String, expected: Boolean) {
        try {
            compose.waitUntil(5_000) { isCalculated(tag) == expected }
        } catch (e: Throwable) {
            throw AssertionError("$tag calculated=${isCalculated(tag)}, expected $expected", e)
        }
    }

    private fun headerText(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    private fun contentDescription(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private val benchPrevious = arrayOf(
        SetValues(weightKg = 100.0, reps = 5),
        SetValues(weightKg = 90.0, reps = 8),
    )

    // ---- 1. Placeholders ----

    @Test
    fun placeholdersComeFromTheLastFinishedWorkoutInTheUsersUnits() {
        seedFinished("Bench Press", *benchPrevious)
        startActive("Bench Press", emptySets = 3)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForPlaceholder(weight(0), "100")
            waitForPlaceholder(reps(0), "5")
            waitForPlaceholder(weight(1), "90")
            waitForPlaceholder(reps(1), "8")
            // The third row has no matching set last time.
            compose.waitForTag(weight(2))
            assertNull(placeholder(weight(2)))

            // A typed value replaces the placeholder.
            compose.onNodeWithTag(weight(0)).performTextInput("105")
            compose.waitForIdle()
            assertNull(placeholder(weight(0)))

            // In lb the placeholder is the same stored weight, shown in lb.
            setUnits(WeightUnit.LB, DistanceUnit.KM)
            waitForPlaceholder(weight(1), FieldCodec.format(FieldType.WEIGHT, 90.0, UnitPrefs(WeightUnit.LB, DistanceUnit.KM)))
        }
    }

    @Test
    fun withoutHistoryThereAreNoPlaceholders() {
        startActive("Bench Press")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            assertNull(placeholder(weight(0)))
            assertNull(placeholder(reps(0)))
        }
    }

    // ---- 2. Tick-fill and the disabled checkbox ----

    @Test
    fun tickingFillsFromPlaceholdersAndTheValuesAreRealAfterUntick() {
        seedFinished("Bench Press", *benchPrevious)
        startActive("Bench Press", emptySets = 2)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForPlaceholder(weight(0), "100")
            // Only the reps are typed; ticking fills the weight.
            compose.onNodeWithTag(reps(0)).performTextInput("7")
            compose.onNodeWithTag(TestTags.setDone(0, 0)).assertIsEnabled().performClick()
            waitForText(weight(0), "100")
            waitForText(reps(0), "7")
            val ticked = detail().exercises[0].sets[0]
            assertTrue(ticked.done)
            assertEquals(100.0, ticked.values[FieldType.WEIGHT]!!, 0.0)
            assertEquals(7, ticked.values.reps)

            // Untick: the filled values stay, and are editable like typed ones.
            compose.onNodeWithTag(TestTags.setDone(0, 0)).performClick()
            compose.waitForIdle()
            assertFalse(detail().exercises[0].sets[0].done)
            assertEquals(100.0, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)
            waitForText(weight(0), "100")
            compose.onNodeWithTag(weight(0)).performTextReplacement("102.5")
            compose.waitForIdle()
            assertEquals(102.5, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)

            // Second row: nothing typed at all, everything comes from the placeholders.
            compose.onNodeWithTag(TestTags.setDone(0, 1)).assertIsEnabled().performClick()
            waitForText(weight(1), "90")
            waitForText(reps(1), "8")
            val second = detail().exercises[0].sets[1]
            assertEquals(90.0, second.values[FieldType.WEIGHT]!!, 0.0)
            assertEquals(8, second.values.reps)
        }
    }

    @Test
    fun aRowWithNoValuesAndNoPlaceholdersCannotBeTickedUntilAValueIsTyped() {
        startActive("Bench Press", emptySets = 2)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val done = TestTags.setDone(0, 1)
            compose.waitForTag(done)
            compose.onNodeWithTag(done).assertIsNotEnabled()
            assertEquals("Set 2: enter a value first", contentDescription(done))

            compose.onNodeWithTag(weight(1)).performTextInput("40")
            compose.waitUntil(5_000) { contentDescription(done) == "Set 2 done" }
            compose.onNodeWithTag(done).assertIsEnabled()
        }
    }

    @Test
    fun aRowWithOnlyAPlaceholderCanBeTicked() {
        seedFinished("Bench Press", *benchPrevious)
        startActive("Bench Press")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForPlaceholder(weight(0), "100")
            compose.onNodeWithTag(TestTags.setDone(0, 0)).assertIsEnabled()
        }
    }

    // ---- 3. Units ----

    @Test
    fun poundsAreShownAndStoredAsKilograms() {
        setUnits(WeightUnit.LB, DistanceUnit.MI)
        startActive("Bench Press")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            assertTrue(headerText(TestTags.columnHeader(0, "WEIGHT")).contains("lb"))

            compose.onNodeWithTag(weight(0)).performTextInput("220")
            compose.waitForIdle()
            assertEquals(220 / 2.2046226218, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.01)
        }
    }

    @Test
    fun changingTheUnitWhileTheWorkoutIsOpenChangesTheDisplayNotTheStoredValue() {
        startActive("Bench Press")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            assertTrue(headerText(TestTags.columnHeader(0, "WEIGHT")).contains("kg"))
            compose.onNodeWithTag(weight(0)).performTextInput("100")
            compose.waitForIdle()
            assertEquals(100.0, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)

            setUnits(WeightUnit.LB, DistanceUnit.KM)
            waitForText(weight(0), FieldCodec.format(FieldType.WEIGHT, 100.0, UnitPrefs(WeightUnit.LB, DistanceUnit.KM)))
            compose.waitUntil(5_000) { headerText(TestTags.columnHeader(0, "WEIGHT")).contains("lb") }
            compose.waitForIdle()
            assertEquals(100.0, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)

            setUnits(WeightUnit.KG, DistanceUnit.KM)
            waitForText(weight(0), "100")
            assertEquals(100.0, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)
        }
    }

    @Test
    fun milesAndMphAreShownAndStoredInMetres() {
        setUnits(WeightUnit.KG, DistanceUnit.MI)
        startActive("Running")
        ActivityScenario.launch(MainActivity::class.java).use {
            val distance = TestTags.setField(0, 0, "DISTANCE")
            openWorkout(distance)
            assertTrue(headerText(TestTags.columnHeader(0, "DISTANCE")).contains("mi"))
            assertTrue(headerText(TestTags.columnHeader(0, "SPEED")).contains("mph"))
            compose.onNodeWithTag(distance).performTextInput("1")
            compose.waitForIdle()
            assertEquals(1609.344, detail().exercises[0].sets[0].values[FieldType.DISTANCE]!!, 0.5)
        }
    }

    // ---- 4. Calculated values ----

    private val distance = TestTags.setField(0, 0, "DISTANCE")
    private val duration = TestTags.setField(0, 0, "DURATION")
    private val speed = TestTags.setField(0, 0, "SPEED")

    @Test
    fun theRunningExampleWorksOnScreenInBothDirections() {
        startActive("Running", emptySets = 2)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout(distance)

            // 1.00 km in 5:00 gives 12.0 km/h, in italics.
            compose.onNodeWithTag(distance).performTextInput("1")
            compose.onNodeWithTag(duration).performTextInput("500")
            waitForText(speed, "12.0")
            waitForCalculated(speed, true)
            assertFalse(isCalculated(distance))
            assertFalse(isCalculated(duration))

            // 12.0 km/h for 2:00 gives 0.40 km, in italics.
            val speed2 = TestTags.setField(0, 1, "SPEED")
            val duration2 = TestTags.setField(0, 1, "DURATION")
            val distance2 = TestTags.setField(0, 1, "DISTANCE")
            compose.onNodeWithTag(speed2).performTextInput("12")
            compose.onNodeWithTag(duration2).performTextInput("200")
            waitForText(distance2, "0.40")
            waitForCalculated(distance2, true)
            assertFalse(isCalculated(speed2))
        }
    }

    @Test
    fun typingOverACalculatedValueMakesItATypedValue() {
        startActive("Running")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout(distance)
            compose.onNodeWithTag(distance).performTextInput("1")
            compose.onNodeWithTag(duration).performTextInput("500")
            waitForText(speed, "12.0")
            waitForCalculated(speed, true)

            compose.onNodeWithTag(speed).performTextReplacement("10")
            waitForCalculated(speed, false)
            waitForText(speed, "10")
            val set = detail().exercises[0].sets[0]
            assertEquals(10.0 / 3.6, set.values[FieldType.SPEED]!!, 0.001)
            assertFalse(AutoCalc.isAuto(set.autoMask, FieldType.SPEED))
            compose.waitForIdle()
            assertFalse(isCalculated(speed))
        }
    }

    // ---- 5. Notes ----

    private fun noteText(tag: String) = text(tag)

    private fun storedNotes(): Pair<String, String> {
        val d = detail()
        return d.workout.note to d.exercises[0].note
    }

    @Test
    fun notesAreStoredAsTypedAndSurviveRecreationAndARelaunch() {
        startActive("Bench Press")
        val workoutNote = TestTags.WORKOUT_NOTE
        val exerciseNote = TestTags.exerciseNote(0)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openWorkout()
            compose.waitForTag(workoutNote)
            // One character at a time: older stored text must never replace newer typed text.
            for (c in "Felt strong") compose.onNodeWithTag(workoutNote).performTextInput(c.toString())
            for (c in "Slow tempo") compose.onNodeWithTag(exerciseNote).performTextInput(c.toString())
            compose.waitForIdle()
            assertEquals("Felt strong", noteText(workoutNote))
            assertEquals("Slow tempo", noteText(exerciseNote))
            assertEquals("Felt strong" to "Slow tempo", storedNotes())

            // Recreate the activity (rotation, for example): the text is still there.
            scenario.recreate()
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasTestTag(workoutNote)).fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodes(hasTestTag(TestTags.START_WORKOUT)).fetchSemanticsNodes().isNotEmpty()
            }
            if (compose.onAllNodes(hasTestTag(workoutNote)).fetchSemanticsNodes().isEmpty()) openWorkout()
            compose.waitForTag(workoutNote)
            compose.waitForIdle()
            assertEquals("Felt strong", noteText(workoutNote))
            assertEquals("Slow tempo", noteText(exerciseNote))
            assertEquals("Felt strong" to "Slow tempo", storedNotes())
        }

        // A fresh launch reads the notes from the database.
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.waitForTag(workoutNote)
            compose.waitUntil(5_000) {
                noteText(workoutNote) == "Felt strong" && noteText(exerciseNote) == "Slow tempo"
            }
        }
    }

    @Test
    fun aStoredNoteIsShownWhenTheWorkoutOpensAndTypingContinuesFromIt() {
        startActive("Bench Press")
        runBlocking {
            val card = detail().exercises[0].id
            container.writes.run {
                container.workouts.setWorkoutNote(workoutId, "Earlier note")
                container.workouts.setExerciseNote(card, "Card note")
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.waitUntil(5_000) {
                noteText(TestTags.WORKOUT_NOTE) == "Earlier note" && noteText(TestTags.exerciseNote(0)) == "Card note"
            }
            compose.onNodeWithTag(TestTags.WORKOUT_NOTE).performTextInput(" and more")
            compose.waitForIdle()
            assertEquals("Earlier note and more" to "Card note", storedNotes())
            assertEquals("Earlier note and more", noteText(TestTags.WORKOUT_NOTE))
        }
    }

    // ---- 6. Edit columns ----

    private fun storedColumns(): List<FieldType> = detail().exercises[0].columns

    private fun openEditColumns(firstColumn: String = "WEIGHT") {
        compose.onNodeWithTag(TestTags.exerciseMenu(0)).performClick()
        compose.onNodeWithTag(TestTags.MENU_EDIT_COLUMNS).performClick()
        compose.waitForTag(TestTags.columnRow(firstColumn))
    }

    private fun headerLeft(field: String) =
        compose.onNodeWithTag(TestTags.columnHeader(0, field)).fetchSemanticsNode().boundsInRoot.left

    private fun waitForNoHeader(field: String) =
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(TestTags.columnHeader(0, field))).fetchSemanticsNodes().isEmpty()
        }

    @Test
    fun editColumnsAddsRemovesAndReordersAndKeepsValues() {
        startActive("Bench Press")
        runBlocking {
            val setId = detail().exercises[0].sets[0].id
            container.writes.run {
                container.workouts.setField(setId, FieldType.WEIGHT, 100.0)
                container.workouts.setField(setId, FieldType.REPS, 5.0)
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForText(reps(0), "5")

            // Cancel changes nothing.
            openEditColumns()
            compose.onNodeWithTag(TestTags.columnRemove("REPS")).performClick()
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitForIdle()
            assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), storedColumns())

            // Remove Reps, add Distance.
            openEditColumns()
            compose.onNodeWithTag(TestTags.columnRemove("REPS")).performClick()
            compose.onNodeWithTag(TestTags.columnAdd("DISTANCE")).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(TestTags.columnHeader(0, "DISTANCE"))
            waitForNoHeader("REPS")
            assertEquals(listOf(FieldType.WEIGHT, FieldType.DISTANCE), storedColumns())
            waitForText(weight(0), "100") // the cell that stayed keeps its text
            // The removed column's value is kept in the database.
            assertEquals(5, detail().exercises[0].sets[0].values.reps)

            // Add Reps back, ahead of Weight: the kept value shows again.
            openEditColumns()
            compose.onNodeWithTag(TestTags.columnRemove("DISTANCE")).performClick()
            compose.onNodeWithTag(TestTags.columnAdd("REPS")).performClick()
            compose.onNodeWithTag(TestTags.columnUp("REPS")).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(TestTags.columnHeader(0, "REPS"))
            waitForNoHeader("DISTANCE")
            assertEquals(listOf(FieldType.REPS, FieldType.WEIGHT), storedColumns())
            compose.waitUntil(5_000) { headerLeft("REPS") < headerLeft("WEIGHT") }
            waitForText(reps(0), "5")
            waitForText(weight(0), "100")
        }
    }

    @Test
    fun editColumnsStopsAtFiveColumns() {
        startActive("Treadmill run")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout(distance)
            openEditColumns("DISTANCE")
            compose.onNodeWithTag(TestTags.columnAdd("INCLINE")).performClick()
            compose.onNodeWithTag(TestTags.columnAdd("RPE")).performClick()
            // Five columns: no more can be added.
            compose.onAllNodes(hasTestTag(TestTags.columnAdd("WEIGHT"))).fetchSemanticsNodes().let {
                assertTrue(it.isEmpty())
            }
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(TestTags.columnHeader(0, "RPE"))
            assertEquals(5, storedColumns().size)
        }
    }

    @Test
    fun aNoteIsCappedAtTwoThousandCharacters() {
        startActive("Bench Press")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val note = TestTags.exerciseNote(0)
            compose.waitForTag(note)
            compose.onNodeWithTag(note).performTextInput("a".repeat(1_990))
            compose.onNodeWithTag(note).performTextInput("b".repeat(10)) // exactly 2,000
            compose.waitForIdle()
            assertEquals(2_000, noteText(note).length)
            // Further typing is ignored.
            compose.onNodeWithTag(note).performTextInput("c")
            compose.onNodeWithTag(note).performTextInput("dd")
            compose.waitForIdle()
            assertEquals("a".repeat(1_990) + "b".repeat(10), noteText(note))
            assertEquals(2_000, detail().exercises[0].note.length)
            assertEquals("a".repeat(1_990) + "b".repeat(10), detail().exercises[0].note)
        }
    }

    @Test
    fun removingAColumnWhoseCellHasValidTypedTextKeepsTheValue() {
        startActive("Bench Press")
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.onNodeWithTag(weight(0)).performTextInput("60")
            compose.onNodeWithTag(reps(0)).performTextInput("8")
            compose.onNodeWithTag(weight(0)).performTextReplacement("72.5") // focused, last typed
            openEditColumns()
            compose.onNodeWithTag(TestTags.columnRemove("WEIGHT")).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            waitForNoHeader("WEIGHT")
            assertEquals(listOf(FieldType.REPS), storedColumns())
            assertEquals(72.5, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)

            openEditColumns("REPS")
            compose.onNodeWithTag(TestTags.columnAdd("WEIGHT")).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(weight(0))
            waitForText(weight(0), "72.5")
            waitForText(reps(0), "8")
        }
    }

    @Test
    fun removingAColumnWhoseCellHoldsHalfTypedTextDoesNotCrashOrLoseTheValue() {
        startActive("Running")
        runBlocking {
            val setId = detail().exercises[0].sets[0].id
            container.writes.run { container.workouts.setField(setId, FieldType.DURATION, 300.0) }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout(distance)
            waitForText(duration, "5:00")
            compose.onNodeWithTag(duration).performTextReplacement("7:") // half typed: not valid yet
            openEditColumns("DISTANCE")
            compose.onNodeWithTag(TestTags.columnRemove("DURATION")).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            waitForNoHeader("DURATION")
            // The activity is still alive and the value stored before the removal is intact.
            assertEquals(300.0, detail().exercises[0].sets[0].values[FieldType.DURATION]!!, 0.0)

            openEditColumns("DISTANCE")
            compose.onNodeWithTag(TestTags.columnAdd("DURATION")).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(duration)
            waitForText(duration, "5:00")
        }
    }
}
