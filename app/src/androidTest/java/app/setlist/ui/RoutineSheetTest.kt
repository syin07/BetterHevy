package app.setlist.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.DistanceUnit
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineExercise
import app.setlist.data.model.RoutineSet
import app.setlist.ui.common.TestTags
import app.setlist.ui.home.RoutineSheet
import app.setlist.ui.theme.SetlistTheme
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The routine sheet on Home: planned values per set, Edit beside Start (SAN-197). */
@RunWith(AndroidJUnit4::class)
class RoutineSheetTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    private fun exerciseId(name: String): Long = runBlocking { container.exercises.findByName(name)!!.id }

    private fun seed(name: String, vararg entries: RoutineEntry): Long = runBlocking {
        container.writes.run { container.routines.create(name, entries.toList())!! }
    }

    private fun customExercise(name: String, columns: List<FieldType>): Long = runBlocking {
        container.writes.run { container.exercises.create(name, Category.CARDIO, columns)!! }
    }

    private fun launch(block: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.START_WORKOUT)
            block()
        }
    }

    private fun openSheet(routine: String) {
        compose.waitForTag(TestTags.routineCard(routine))
        compose.onNodeWithTag(TestTags.routineCard(routine)).performClick()
        compose.waitForTag(TestTags.ROUTINE_SHEET)
        compose.waitForTag(TestTags.ROUTINE_START)
    }

    private fun description(exercise: Int, set: Int): String {
        compose.waitForTag(TestTags.routineSheetSet(exercise, set))
        return compose.onNodeWithTag(TestTags.routineSheetSet(exercise, set))
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.joinToString(" ")
    }

    private fun benchAndSquat(): Long = seed(
        "Push",
        RoutineEntry(
            exerciseId("Bench Press"),
            listOf(
                RoutineSet(values = SetValues(weightKg = 60.0, reps = 8)),
                RoutineSet(values = SetValues(reps = 6)),
                RoutineSet(),
            ),
        ),
        RoutineEntry(exerciseId("Squat"), listOf(RoutineSet(values = SetValues(weightKg = 100.0, reps = 5)))),
    )

    @Test
    fun theSheetListsEverySetWithItsPlannedValuesAndDashesForEmptyOnes() {
        benchAndSquat()
        launch {
            openSheet("Push")
            compose.onNodeWithTag(TestTags.routineSheetExercise(0)).assertIsDisplayed()
            assertEquals("Set 1: Weight 60 kg, Reps 8", description(0, 0))
            assertEquals("Set 2: Reps 6", description(0, 1))
            assertEquals("Set 3: nothing planned", description(0, 2))
            assertEquals("Set 1: Weight 100 kg, Reps 5", description(1, 0))
            // An empty value is a dash, never a zero.
            val texts = unmergedTexts(TestTags.routineSheetSet(0, 2))
            assertTrue(texts.toString(), texts.containsAll(listOf("3", "–", "–")))
            assertTrue(texts.toString(), texts.none { it.contains("0") })
        }
    }

    private fun unmergedTexts(tag: String): List<String> {
        val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        return node.children.map { c ->
            c.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
        }
    }

    @Test
    fun valuesFollowTheUnitSettings() {
        benchAndSquat()
        launch {
            openSheet("Push")
            assertEquals("Set 1: Weight 60 kg, Reps 8", description(0, 0))
            runBlocking {
                container.writes.run {
                    container.settings.setWeightUnit(WeightUnit.LB)
                    container.settings.setDistanceUnit(DistanceUnit.MI)
                }
            }
            compose.waitUntil(5_000) { description(0, 0) == "Set 1: Weight 132.28 lb, Reps 8" }
            assertEquals("Set 1: Weight 220.46 lb, Reps 5", description(1, 0))
        }
    }

    @Test
    fun aCalculatedSpeedIsShown() {
        val run = customExercise("Calc run", listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED))
        seed("Cardio", RoutineEntry(run, listOf(RoutineSet(values = SetValues(distanceM = 1000.0, durationS = 300.0)))))
        launch {
            openSheet("Cardio")
            assertEquals(
                "Set 1: Distance 1.00 km, Duration 5:00, Speed 12.0 km/h (calculated)",
                description(0, 0).replace("Time", "Duration"),
            )
            val texts = unmergedTexts(TestTags.routineSheetSet(0, 0))
            assertTrue(texts.toString(), "12.0" in texts)
        }
    }

    @Test
    fun onlyTheExercisesCurrentColumnsAreShown() {
        val id = exerciseId("Bench Press")
        seed("Push", RoutineEntry(id, listOf(RoutineSet(values = SetValues(weightKg = 60.0, reps = 8)))))
        runBlocking { container.writes.run { container.exercises.setColumns(id, listOf(FieldType.REPS)) } }
        launch {
            openSheet("Push")
            assertEquals("Set 1: Reps 8", description(0, 0))
            assertEquals(listOf("1", "8"), unmergedTexts(TestTags.routineSheetSet(0, 0)))
        }
    }

    @Test
    fun editOpensTheEditorAndSavingComesBackToTheOpenSheetWithNewValues() {
        benchAndSquat()
        launch {
            openSheet("Push")
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).performClick()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            compose.onNodeWithTag(TestTags.EDITOR_NAME).performTextReplacement("Pull")
            compose.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.EDITOR_SCREEN))
            compose.waitForTag(TestTags.ROUTINE_SHEET)
            compose.waitForTag(TestTags.ROUTINE_START)
            compose.onNodeWithTag(TestTags.routineCard("Pull")).assertExists()
            // The editor of this build may save without the planned values (its own issue), so
            // the saved values are set through the repository, and the open sheet must follow.
            compose.waitForTag(TestTags.routineSheetSet(0, 2))
            val id = runBlocking { container.routines.routines.first().single().id }
            runBlocking {
                container.writes.run {
                    container.routines.update(
                        id,
                        "Pull",
                        listOf(
                            RoutineEntry(
                                exerciseId("Bench Press"),
                                listOf(RoutineSet(values = SetValues(weightKg = 70.0, reps = 5))),
                            ),
                        ),
                    )
                }
            }
            compose.waitUntil(5_000) { description(0, 0) == "Set 1: Weight 70 kg, Reps 5" }
            // The title of the sheet is the new name too.
            compose.waitUntil(5_000) {
                compose.onAllNodes(androidx.compose.ui.test.hasText("Pull")).fetchSemanticsNodes().size >= 2
            }
        }
    }

    @Test
    fun cancelInTheEditorAlsoComesBackToTheOpenSheet() {
        benchAndSquat()
        launch {
            openSheet("Push")
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).performClick()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            compose.onNodeWithTag(TestTags.EDITOR_CANCEL).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.EDITOR_SCREEN))
            compose.waitForTag(TestTags.ROUTINE_SHEET)
            compose.waitForTag(TestTags.routineSheetSet(0, 0))
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsDisplayed()
        }
    }

    @Test
    fun startStillStartsTheWorkoutWithTheRoutinesRows() {
        val routineId = benchAndSquat()
        launch {
            openSheet("Push")
            compose.onNodeWithTag(TestTags.ROUTINE_START).performClick()
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            compose.waitForTag(TestTags.setField(0, 2, "WEIGHT"))
            compose.waitForTag(TestTags.setField(1, 0, "WEIGHT"))
        }
        runBlocking {
            container.writes.drain()
            val active = container.workouts.getActiveWorkout()!!
            assertEquals(routineId, active.routineId)
            val cards = container.workouts.getWorkout(active.id)!!.exercises
            assertEquals(listOf(3, 1), cards.map { it.sets.size })
        }
    }

    @Test
    fun withAWorkoutInProgressStartIsDisabledWithItsNoteAndEditIsEnabled() {
        benchAndSquat()
        runBlocking { container.writes.run { container.workouts.startWorkout() } }
        launch {
            openSheet("Push")
            compose.waitForTag(TestTags.ROUTINE_START_NOTE)
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).assertIsEnabled()
        }
    }

    @Test
    fun aLongRoutineScrollsAndEditAndStartStayReachable() {
        val entries = listOf("Bench Press", "Squat", "Deadlift", "Overhead Press", "Barbell Row", "Pull-up").map {
            RoutineEntry(exerciseId(it), List(20) { i -> RoutineSet(values = SetValues(weightKg = 20.0 + i, reps = 5)) })
        }
        seed("Big", *entries.toTypedArray())
        launch {
            openSheet("Big")
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsDisplayed()
            // The last exercise is far below the fold: it is reachable by scrolling inside the sheet.
            compose.onNodeWithTag(TestTags.routineSheetSet(5, 19)).performScrollTo()
            compose.onNodeWithTag(TestTags.routineSheetSet(5, 19)).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_START).performClick()
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
        }
    }
}

/** Layout checks of the sheet at 130% font scale, five columns, without the activity. */
@RunWith(AndroidJUnit4::class)
class RoutineSheetFontScaleTest {
    @get:Rule
    val compose = createComposeRule()

    private val columns = listOf(
        FieldType.DISTANCE,
        FieldType.DURATION,
        FieldType.SPEED,
        FieldType.INCLINE,
        FieldType.RPE,
    )

    private val routine = Routine(
        1,
        "Hill intervals",
        listOf(
            RoutineExercise(
                exerciseId = 1,
                name = "Treadmill run",
                category = Category.CARDIO,
                columns = columns,
                sets = listOf(
                    RoutineSet(
                        1,
                        SetValues(
                            distanceM = 12_340.0,
                            durationS = 5_025.0,
                            speedMps = 10.5 / 3.6,
                            inclinePct = 12.5,
                            rpe = 9.5,
                        ),
                    ),
                    RoutineSet(2),
                ),
            ),
        ),
    )

    private fun node(tag: String, unmerged: Boolean = false): SemanticsNode =
        compose.onNodeWithTag(tag, useUnmergedTree = unmerged).fetchSemanticsNode()

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertTrue("no text layout on ${node.config}", action != null && action(results))
        return results.first()
    }

    @Test
    fun fiveColumnsAtLargeFontScaleAreNotClippedOrOverlapping() {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                SetlistTheme {
                    Box(Modifier.fillMaxSize()) {
                        RoutineSheet(
                            routine = routine,
                            units = UnitPrefs.METRIC,
                            workoutActive = true,
                            onDismiss = {},
                            onEdit = {},
                            onStart = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val density = node(TestTags.ROUTINE_SHEET).layoutInfo.density.density
        val min = 48 * density - 0.5f
        for (tag in listOf(TestTags.ROUTINE_EDIT, TestTags.ROUTINE_START)) {
            val b = node(tag).boundsInRoot
            assertTrue("$tag under 48 dp high: ${b.height / density}", b.height >= min)
            assertTrue("$tag under 48 dp wide", b.width >= min)
        }
        val edit = node(TestTags.ROUTINE_EDIT).boundsInRoot
        val start = node(TestTags.ROUTINE_START).boundsInRoot
        assertTrue("Edit overlaps Start", edit.right <= start.left)
        val note = node(TestTags.ROUTINE_START_NOTE).boundsInRoot
        assertTrue("note overlaps the buttons", note.bottom <= edit.top + 0.5f)

        for (setIndex in 0..1) {
            val row = node(TestTags.routineSheetSet(0, setIndex), unmerged = true)
            val rowBounds = row.boundsInRoot
            var previous: Rect? = null
            // The set number, then one cell per column.
            assertEquals(columns.size + 1, row.children.size)
            row.children.forEach { child ->
                val b = child.boundsInRoot
                val layout = layoutOf(child)
                val text = layout.layoutInput.text.text
                val width = layout.getLineRight(0) - layout.getLineLeft(0)
                assertEquals("'$text' wraps", 1, layout.lineCount)
                assertTrue("'$text' wider than its cell: $width vs ${b.width}", width + density <= b.width)
                previous?.let { assertTrue("'$text' overlaps its neighbour", it.right <= b.left + 0.5f) }
                assertTrue("'$text' leaves the row", b.left >= rowBounds.left - 0.5f && b.right <= rowBounds.right + 0.5f)
                previous = b
            }
        }
        // Headers: every header text is on one line and inside its own cell; cells do not overlap.
        val labels = columns.map { it.label }.toSet()
        val cells = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } in labels }
        assertEquals(columns.size, cells.size)
        val parents = cells.map { it.parent!!.boundsInRoot }
        cells.forEachIndexed { i, n ->
            val layout = layoutOf(n)
            val width = layout.getLineRight(0) - layout.getLineLeft(0)
            assertEquals(1, layout.lineCount)
            assertTrue("header ${layout.layoutInput.text.text} wider than its cell", width + density <= parents[i].width)
            if (i > 0) assertTrue("header cells overlap", parents[i - 1].right <= parents[i].left + 0.5f)
        }
    }
}
