package app.setlist.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import app.setlist.data.model.Workout
import app.setlist.data.model.WorkoutDetail
import app.setlist.data.model.WorkoutExercise
import app.setlist.data.model.WorkoutSet
import app.setlist.ui.common.TestTags
import app.setlist.ui.theme.SetlistTheme
import app.setlist.ui.workout.WorkoutContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Five columns of realistic values at 130% font scale (PRD 5): every header and value is
 * fully visible, nothing overlaps, the checkbox is on the right edge, targets are 48 dp.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutFiveColumnsTest {
    @get:Rule
    val compose = createComposeRule()

    private val columns = listOf(
        FieldType.DISTANCE,
        FieldType.DURATION,
        FieldType.SPEED,
        FieldType.INCLINE,
        FieldType.RPE,
    )
    private val expected = listOf("12.34", "1:23:45", "10.5", "12.5", "9.5")

    private val detail = WorkoutDetail(
        workout = Workout(1, "Treadmill", System.currentTimeMillis(), null, "", null),
        exercises = listOf(
            WorkoutExercise(
                id = 1,
                exerciseId = 1,
                name = "Treadmill run",
                position = 0,
                note = "",
                columns = columns,
                sets = listOf(
                    WorkoutSet(
                        id = 1,
                        position = 0,
                        done = false,
                        values = SetValues(
                            distanceM = 12_340.0,
                            durationS = 5_025.0,
                            speedMps = 10.5 / 3.6,
                            inclinePct = 12.5,
                            rpe = 9.5,
                        ),
                        autoMask = 0,
                        prType = null,
                    ),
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
    fun fiveColumnsFitOneLineAtLargeFontScale() {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                SetlistTheme {
                    WorkoutContent(
                        detail = detail,
                        version = 0,
                        units = UnitPrefs.METRIC,
                        onMoveExercise = { _, _ -> 0L },
                        onRemoveExercise = {},
                        onDeleteSet = {},
                        onRename = {},
                        onDiscard = {},
                        onClose = {},
                        onFinish = {},
                        onAddExercise = {},
                        onAddSet = {},
                        onSetField = { _, _, _ -> 0L },
                        onSetDone = { _, _ -> },
                    )
                }
            }
        }
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val density = compose.onRoot().fetchSemanticsNode().layoutInfo.density.density
        val report = StringBuilder("root ${root.width / density} dp wide\n")

        val cells = columns.map { node(TestTags.setField(0, 0, it.name)).boundsInRoot }
        val headers = columns.map { node(TestTags.columnHeader(0, it.name)).boundsInRoot }
        val done = node(TestTags.setDone(0, 0)).boundsInRoot

        columns.forEachIndexed { i, field ->
            val cell = node(TestTags.setField(0, 0, field.name))
            // The value is the one we put in, displayed whole.
            assertEquals(
                expected[i],
                cell.config.getOrNull(SemanticsProperties.EditableText)?.text,
            )
            val layout = layoutOf(cell)
            val textWidth = layout.getLineRight(0) - layout.getLineLeft(0)
            assertEquals("${field.name} wraps", 1, layout.lineCount)
            assertFalse("${field.name} is clipped", layout.hasVisualOverflow)
            // The text must fit inside its cell with room for the cell's own padding.
            val cellWidth = cells[i].width
            assertTrue(
                "${field.name} text ${textWidth / density} dp does not fit cell ${cellWidth / density} dp",
                textWidth + 2 * 2 * density <= cellWidth,
            )
            report.append("${field.name}: value ${textWidth / density} dp in cell ${cellWidth / density} dp\n")

            // Header: both lines fit the header cell.
            val tag = TestTags.columnHeader(0, field.name)
            val unmerged = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            unmerged.children.forEach { child ->
                val text = child.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
                if (text.isBlank()) return@forEach
                val l = layoutOf(child)
                val w = l.getLineRight(0) - l.getLineLeft(0)
                assertFalse("header '$text' is clipped", l.hasVisualOverflow)
                assertTrue("header '$text' ${w / density} dp wider than ${headers[i].width / density} dp", w <= headers[i].width)
                report.append("  header '$text': ${w / density} dp in ${headers[i].width / density} dp\n")
            }
        }
        println(report)

        // Nothing overlaps: cells are in order, apart, and left of the checkbox.
        for (i in 0 until cells.size - 1) {
            assertTrue("cell $i overlaps cell ${i + 1}", cells[i].right <= cells[i + 1].left + 0.5f)
        }
        assertTrue("last cell overlaps the checkbox", cells.last().right <= done.left + 0.5f)
        // The checkbox is on the right edge: only the card and list padding is to its right.
        assertTrue("checkbox not on the right edge: ${root.right - done.right}", root.right - done.right <= 16 * density + 1f)
        // Every touch target is at least 48 dp.
        val min = 48 * density - 0.5f
        cells.forEach { assertTrue("cell $it under 48 dp high", it.height >= min) }
        assertTrue("checkbox $done under 48 dp", done.width >= min && done.height >= min)
        within(root, done)
        cells.forEach { within(root, it) }
        headers.forEach { within(root, it) }
    }

    private fun within(root: Rect, r: Rect) = assertTrue(
        "$r outside root $root",
        r.left >= root.left - 0.5f && r.right <= root.right + 0.5f,
    )
}
