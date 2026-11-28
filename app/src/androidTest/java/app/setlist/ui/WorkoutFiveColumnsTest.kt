package app.setlist.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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

    private val allColumns = listOf(
        FieldType.DISTANCE,
        FieldType.DURATION,
        FieldType.SPEED,
        FieldType.INCLINE,
        FieldType.RPE,
    )
    private val shown = mapOf(
        FieldType.DISTANCE to "12.34",
        FieldType.DURATION to "1:23:45",
        FieldType.SPEED to "10.5",
        FieldType.INCLINE to "12.5",
        FieldType.RPE to "9.5",
    )

    private fun detailWith(columns: List<FieldType>, withBadge: Boolean = false) = WorkoutDetail(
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
                        done = withBadge,
                        values = SetValues(
                            distanceM = 12_340.0,
                            durationS = 5_025.0,
                            speedMps = 10.5 / 3.6,
                            inclinePct = 12.5,
                            rpe = 9.5,
                        ),
                        autoMask = 0,
                        prType = if (withBadge) "LONGEST_DISTANCE" else null,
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

    /** The padding SetRow gives a cell's text at each value size. */
    private fun paddingFor(sizeSp: Float) = when (sizeSp) {
        16f -> 6f
        14f -> 4f
        else -> 2f
    }

    /** Renders [count] columns at [fontScale] in a fixed 411 dp wide frame; returns the value size in sp. */
    private fun check(fontScale: Float, count: Int, withBadge: Boolean = false): Float {
        val columns = allColumns.take(count)
        val detail = detailWith(columns, withBadge)
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
                SetlistTheme {
                    Box(Modifier.width(411.dp).testTag("frame")) {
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
        }
        compose.waitForIdle()
        val frame = node("frame").boundsInRoot
        val density = node("frame").layoutInfo.density.density
        val report = StringBuilder("$count columns at font scale $fontScale, frame ${frame.width / density} dp\n")

        val cells = columns.map { node(TestTags.setField(0, 0, it.name)).boundsInRoot }
        val headers = columns.map { node(TestTags.columnHeader(0, it.name)).boundsInRoot }
        val done = node(TestTags.setDone(0, 0)).boundsInRoot
        var valueSp = 0f

        columns.forEachIndexed { i, field ->
            val cell = node(TestTags.setField(0, 0, field.name))
            assertEquals(shown[field], cell.config.getOrNull(SemanticsProperties.EditableText)?.text)
            val layout = layoutOf(cell)
            valueSp = layout.layoutInput.style.fontSize.value
            val textWidth = layout.getLineRight(0) - layout.getLineLeft(0)
            assertEquals("${field.name} wraps", 1, layout.lineCount)
            val spare = (cells[i].width - textWidth - 2 * paddingFor(valueSp) * density) / density
            report.append("${field.name}: value ${textWidth / density} dp at $valueSp sp, $spare dp spare in a ${cells[i].width / density} dp cell\n")
            assertTrue("${field.name} value has only $spare dp to spare", spare >= 1f)

            val tag = TestTags.columnHeader(0, field.name)
            val unmerged = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            unmerged.children.forEach { child ->
                val text = child.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
                if (text.isBlank()) return@forEach
                val l = layoutOf(child)
                val w = l.getLineRight(0) - l.getLineLeft(0)
                val headerSpare = (headers[i].width - w) / density
                report.append("  header '$text': ${w / density} dp at ${l.layoutInput.style.fontSize.value} sp, $headerSpare dp spare\n")
                assertTrue("header '$text' has only $headerSpare dp to spare", headerSpare >= 1f)
            }
        }
        println(report)
        android.util.Log.i("FiveColumns", report.toString())

        for (i in 0 until cells.size - 1) {
            assertTrue("cell $i overlaps cell ${i + 1}", cells[i].right <= cells[i + 1].left + 0.5f)
        }
        assertTrue("last cell overlaps the checkbox", cells.last().right <= done.left + 0.5f)
        assertTrue("checkbox not on the right edge: ${frame.right - done.right}", frame.right - done.right <= 16 * density + 1f)
        val min = 48 * density - 0.5f
        cells.forEach { assertTrue("cell $it under 48 dp high", it.height >= min) }
        assertTrue("checkbox $done under 48 dp", done.width >= min && done.height >= min)
        (cells + headers + done).forEach { within(frame, it) }
        if (withBadge) {
            val badge = node(TestTags.prBadge(0, 0))
            val layout = layoutOf(badge)
            // Every line fits inside the badge's own bounds, wrapped or not.
            val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
            assertTrue("badge text wider than its box: $widest vs ${badge.boundsInRoot.width}", widest <= badge.boundsInRoot.width + 0.5f)
            assertTrue("badge text taller than its box", layout.multiParagraph.height <= badge.boundsInRoot.height + 0.5f)
            within(frame, badge.boundsInRoot)
            assertTrue("badge overlaps the cells", badge.boundsInRoot.top >= cells.maxOf { it.bottom } - 0.5f)
        }
        return valueSp
    }

    @Test
    fun fiveColumnsFitOneLineAtLargeFontScale() {
        assertEquals(12f, check(1.3f, 5), 0f)
    }

    @Test
    fun fiveColumnsWithABadgeStillShowEveryValueAtLargeFontScale() {
        assertEquals(12f, check(1.3f, 5, withBadge = true), 0f)
    }

    @Test
    fun fiveColumnsUseALargerSizeAtNormalFontScale() {
        assertEquals(14f, check(1.0f, 5), 0f)
    }

    @Test
    fun fourColumnsAtNormalFontScale() {
        assertEquals(16f, check(1.0f, 4), 0f)
    }

    @Test
    fun fourColumnsAtLargeFontScale() {
        // 14 sp leaves under 1 dp beside "1:23:45" at 130%, so the next size down is used.
        assertEquals(12f, check(1.3f, 4), 0f)
    }

    @Test
    fun threeColumnsAtNormalFontScale() {
        assertEquals(16f, check(1.0f, 3), 0f)
    }

    @Test
    fun threeColumnsAtLargeFontScale() {
        assertEquals(16f, check(1.3f, 3), 0f)
    }

    private fun within(root: Rect, r: Rect) = assertTrue(
        "$r outside root $root",
        r.left >= root.left - 0.5f && r.right <= root.right + 0.5f,
    )
}
