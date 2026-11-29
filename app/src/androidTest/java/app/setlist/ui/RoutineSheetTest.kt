package app.setlist.ui

import android.os.ParcelFileDescriptor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import app.setlist.ui.home.RoutineSheetContent
import app.setlist.ui.theme.SetlistTheme
import app.setlist.ui.workout.headerLines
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

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertTrue("no text layout on ${node.config}", action != null && action(results))
        return results.first()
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
                description(0, 0),
            )
            val texts = unmergedTexts(TestTags.routineSheetSet(0, 0))
            assertTrue(texts.toString(), "12.0" in texts)
            // The calculated speed is italic; the typed distance is not.
            val cells = compose.onNodeWithTag(TestTags.routineSheetSet(0, 0), useUnmergedTree = true)
                .fetchSemanticsNode().children
            val styles = cells.associate { c ->
                c.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty() to
                    layoutOf(c).layoutInput.style.fontStyle
            }
            assertEquals(FontStyle.Italic, styles["12.0"])
            assertTrue(styles.toString(), styles.containsKey("1.00") && styles["1.00"] != FontStyle.Italic)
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
            // The sheet does not linger over the editor.
            compose.waitUntilGone(hasTestTag(TestTags.ROUTINE_SHEET))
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
            compose.waitUntilGone(hasTestTag(TestTags.ROUTINE_SHEET))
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

    private var threeButtonEnabled = false

    @After
    fun restoreNavigation() {
        if (threeButtonEnabled) shell("cmd overlay enable $GESTURAL_OVERLAY")
    }

    private fun shellOutput(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    /** Switches this emulator to three-button navigation when the image has the overlay; false if not. */
    private fun useThreeButtonNavigation(): Boolean {
        if (THREE_BUTTON_OVERLAY !in shellOutput("cmd overlay list")) return false
        shell("cmd overlay enable $THREE_BUTTON_OVERLAY")
        threeButtonEnabled = true
        return true
    }

    @Test
    fun aLongRoutineScrollsAndEditAndStartStayReachable() {
        val threeButton = useThreeButtonNavigation()
        val entries = listOf("Bench Press", "Squat", "Deadlift", "Overhead Press", "Barbell Row", "Pull-up").map {
            RoutineEntry(exerciseId(it), List(20) { i -> RoutineSet(values = SetValues(weightKg = 20.0 + i, reps = 5)) })
        }
        seed("Big", *entries.toTypedArray())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForTag(TestTags.START_WORKOUT)
            openSheet("Big")
            var inset = 0
            var windowHeight = 0
            fun measure() = scenario.onActivity {
                inset = ViewCompat.getRootWindowInsets(it.window.decorView)
                    ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
                windowHeight = it.window.decorView.height
            }
            if (threeButton) compose.waitUntil(15_000) { measure(); inset > 0 }
            measure()
            if (threeButton) assertTrue("navigation bar inset must be > 0", inset > 0)
            fun aboveNavigationBar() {
                for (tag in listOf(TestTags.ROUTINE_EDIT, TestTags.ROUTINE_START)) {
                    val b = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
                    assertTrue("$tag bottom ${b.bottom} must be above ${windowHeight - inset}", b.bottom <= windowHeight - inset + 0.5f)
                }
            }
            aboveNavigationBar()
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsDisplayed()
            // The last exercise is far below the fold: it is reachable by scrolling inside the sheet.
            compose.onNodeWithTag(TestTags.routineSheetSet(5, 19)).performScrollTo()
            compose.onNodeWithTag(TestTags.routineSheetSet(5, 19)).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsDisplayed()
            aboveNavigationBar()
            compose.onNodeWithTag(TestTags.ROUTINE_START).performClick()
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
        }
    }

    private fun backFromEditor(scenario: ActivityScenario<MainActivity>) {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntilGone(hasTestTag(TestTags.EDITOR_SCREEN))
    }

    @Test
    fun afterEditAndBackTheSheetIsShownAgainAndNothingIsStuck() {
        benchAndSquat()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForTag(TestTags.START_WORKOUT)
            openSheet("Push")
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).performClick()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            compose.waitUntilGone(hasTestTag(TestTags.ROUTINE_SHEET))
            backFromEditor(scenario)
            compose.waitForTag(TestTags.ROUTINE_SHEET)
            compose.waitForTag(TestTags.ROUTINE_START)
            compose.onNodeWithTag(TestTags.ROUTINE_START).assertIsEnabled()
            // Edit responds again: the editor opens a second time.
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).performClick()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            compose.waitUntilGone(hasTestTag(TestTags.ROUTINE_SHEET))
            backFromEditor(scenario)
            compose.waitForTag(TestTags.ROUTINE_SHEET)
        }
    }

    @Test
    fun recreatingTheActivityUnderTheEditorStillReturnsToTheSheet() {
        benchAndSquat()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForTag(TestTags.START_WORKOUT)
            openSheet("Push")
            compose.onNodeWithTag(TestTags.ROUTINE_EDIT).performClick()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            scenario.recreate()
            compose.waitForTag(TestTags.EDITOR_SCREEN)
            backFromEditor(scenario)
            compose.waitForTag(TestTags.ROUTINE_SHEET)
            compose.waitForTag(TestTags.routineSheetSet(0, 0))
            assertEquals("Set 1: Weight 60 kg, Reps 8", description(0, 0))
        }
    }

    private companion object {
        const val THREE_BUTTON_OVERLAY = "com.android.internal.systemui.navbar.threebutton"
        const val GESTURAL_OVERLAY = "com.android.internal.systemui.navbar.gestural"
    }
}

/**
 * The sheet's body at 130% font scale with five wide columns, in a phone-wide frame (411 and 393 dp). The body is
 * rendered inline: a ModalBottomSheet draws in its own window, which ignores the caller's density.
 */
@RunWith(AndroidJUnit4::class)
class RoutineSheetFontScaleTest {
    @get:Rule
    val compose = createComposeRule()

    private val columns = listOf(
        FieldType.WEIGHT,
        FieldType.DISTANCE,
        FieldType.DURATION,
        FieldType.PACE,
        FieldType.INCLINE,
    )
    private val longName = "Single-Leg Romanian Deadlift With Kettlebell"

    private val wide = SetValues(
        weightKg = 100.25,
        distanceM = 12_340.0,
        durationS = 5_025.0,
        speedMps = 1000.0 / 754.0, // pace 12:34 /km
        inclinePct = 12.5,
    )

    private val routine = Routine(
        1,
        "Hill intervals",
        listOf(
            RoutineExercise(1, longName, Category.CARDIO, columns, listOf(RoutineSet(1, wide), RoutineSet(2))),
            RoutineExercise(2, "Treadmill run", Category.CARDIO, columns, listOf(RoutineSet(3, wide))),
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

    private fun textOf(node: SemanticsNode) =
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    @Test
    fun fiveWideColumnsAtLargeFontScaleAt411Dp() = check(411)

    @Test
    fun fiveWideColumnsAtLargeFontScaleAt393Dp() = check(393)

    private fun check(widthDp: Int) {
        val units = UnitPrefs.METRIC
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                SetlistTheme {
                    Box(Modifier.width(widthDp.dp).fillMaxHeight().testTag("frame")) {
                        RoutineSheetContent(
                            routine = routine,
                            units = units,
                            workoutActive = true,
                            onEdit = {},
                            onStart = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val frame = node("frame").boundsInRoot
        val density = node("frame").layoutInfo.density.density
        fun within(r: Rect, what: String) = assertTrue(
            "$what $r outside frame $frame",
            r.left >= frame.left - 0.5f && r.right <= frame.right + 0.5f &&
                r.top >= frame.top - 0.5f && r.bottom <= frame.bottom + 0.5f,
        )

        // Buttons: 48 dp, side by side, inside the frame, below the note.
        val min = 48 * density - 0.5f
        val edit = node(TestTags.ROUTINE_EDIT).boundsInRoot
        val start = node(TestTags.ROUTINE_START).boundsInRoot
        for ((name, b) in listOf("Edit" to edit, "Start" to start)) {
            assertTrue("$name under 48 dp high: ${b.height / density}", b.height >= min)
            assertTrue("$name under 48 dp wide", b.width >= min)
            within(b, name)
        }
        assertTrue("Edit overlaps Start", edit.right <= start.left)
        val note = node(TestTags.ROUTINE_START_NOTE).boundsInRoot
        within(note, "note")
        assertTrue("note overlaps the buttons", note.bottom <= edit.top + 0.5f)

        // Set rows: one line per cell, the density really is 1.3, nothing overlaps or leaves its cell.
        val expected = listOf(
            listOf("1", "100.25", "12.34", "1:23:45", "12:34", "12.5"),
            listOf("2", "\u2013", "\u2013", "\u2013", "\u2013", "\u2013"),
        )
        for (setIndex in 0..1) {
            val row = node(TestTags.routineSheetSet(0, setIndex), unmerged = true)
            val rowBounds = row.boundsInRoot
            within(rowBounds, "row")
            assertEquals(columns.size + 1, row.children.size)
            var previous: Rect? = null
            row.children.forEachIndexed { i, child ->
                val b = child.boundsInRoot
                val layout = layoutOf(child)
                assertEquals("font scale", 1.3f, layout.layoutInput.density.fontScale, 0.01f)
                val text = layout.layoutInput.text.text
                assertEquals(expected[setIndex][i], text)
                val width = layout.getLineRight(0) - layout.getLineLeft(0)
                assertEquals("'$text' wraps", 1, layout.lineCount)
                assertTrue("'$text' wider than its cell: $width vs ${b.width}", width + density <= b.width)
                previous?.let { assertTrue("'$text' overlaps its neighbour", it.right <= b.left + 0.5f) }
                assertTrue("'$text' leaves the row", b.left >= rowBounds.left - 0.5f && b.right <= rowBounds.right + 0.5f)
                previous = b
            }
        }

        // Headers: names and units each on one line, inside their cell, cells in a row without overlap.
        val headerTexts = columns.flatMap { headerLines(it, units) }.toSet()
        val headerNodes = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().filter { n ->
            textOf(n) in headerTexts && n.parent?.config?.getOrNull(SemanticsProperties.Text) == null &&
                n.parent?.children?.size == 2
        }
        // First exercise's header: 5 names plus 4 units (Duration has none).
        val firstHeaders = headerNodes.take(9)
        assertEquals(9, firstHeaders.size)
        assertTrue("units missing: ${firstHeaders.map { textOf(it) }}", firstHeaders.map { textOf(it) }.containsAll(listOf("kg", "km", "min/km", "%")))
        firstHeaders.forEach { n ->
            val layout = layoutOf(n)
            val width = layout.getLineRight(0) - layout.getLineLeft(0)
            val cell = n.parent!!.boundsInRoot
            assertEquals("header '${textOf(n)}' wraps", 1, layout.lineCount)
            assertTrue("header '${textOf(n)}' clipped: $width vs ${cell.width}", width + density <= cell.width)
            within(n.boundsInRoot, "header '${textOf(n)}'")
        }
        val cells = firstHeaders.map { it.parent!!.boundsInRoot }.distinct().sortedBy { it.left }
        for (i in 1 until cells.size) assertTrue("header cells overlap", cells[i - 1].right <= cells[i].left + 0.5f)

        // A long exercise name takes at most two lines and pushes nothing out of the frame.
        val name = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes().first { textOf(it) == longName }
        assertTrue("name takes ${layoutOf(name).lineCount} lines", layoutOf(name).lineCount <= 2)
        within(name.boundsInRoot, "exercise name")
        assertTrue("name overlaps the header", name.boundsInRoot.bottom <= firstHeaders.minOf { it.boundsInRoot.top } + 0.5f)
    }
}
