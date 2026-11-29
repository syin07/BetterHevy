package app.setlist.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.SetValues
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A routine's planned values show as placeholders, a tick logs them, and History has them (SAN-195). */
@RunWith(AndroidJUnit4::class)
class RoutinePlanWorkoutUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
    }

    private fun text(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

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

    private fun waitForText(tag: String, expected: String) {
        try {
            compose.waitUntil(5_000) { text(tag) == expected }
        } catch (e: Throwable) {
            throw AssertionError("$tag shows '${text(tag)}', expected '$expected'", e)
        }
    }

    @Test
    fun plannedValuesShowAsPlaceholdersATickLogsThemAndHistoryHasThem() {
        runBlocking {
            container.writes.run {
                val bench = container.exercises.findByName("Bench Press")!!.id
                container.routines.create(
                    "Push",
                    listOf(
                        RoutineEntry(
                            bench,
                            listOf(
                                RoutineSet(values = SetValues(weightKg = 60.0, reps = 8)),
                                RoutineSet(values = SetValues(weightKg = 70.0, reps = 6)),
                            ),
                        ),
                    ),
                )!!
            }
        }
        val weight = { set: Int -> TestTags.setField(0, set, "WEIGHT") }
        val reps = { set: Int -> TestTags.setField(0, set, "REPS") }

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.routineCard("Push"))
            compose.onNodeWithTag(TestTags.routineCard("Push")).performClick()
            compose.waitForTag(TestTags.ROUTINE_START)
            compose.onNodeWithTag(TestTags.ROUTINE_START).performClick()
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            compose.waitForTag(weight(1))

            waitForPlaceholder(weight(0), "60")
            waitForPlaceholder(reps(0), "8")
            waitForPlaceholder(weight(1), "70")
            waitForPlaceholder(reps(1), "6")
            assertEquals("", text(weight(0)))

            // Tick the first row: the planned values are logged.
            compose.onNodeWithTag(TestTags.setDone(0, 0)).performClick()
            waitForText(weight(0), "60")
            waitForText(reps(0), "8")
            assertNull(placeholder(weight(0)))

            // Finish; the second row is still unticked and is discarded.
            compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(TestTags.SUMMARY_DONE)
            compose.onNodeWithTag(TestTags.SUMMARY_DONE).performClick()

            compose.waitForTag(TestTags.TAB_HISTORY)
            compose.onNodeWithTag(TestTags.TAB_HISTORY).performClick()
            compose.waitFor(hasTestTag(TestTags.HISTORY_ITEM))
            compose.onNodeWithTag(TestTags.HISTORY_ITEM).performClick()
            compose.waitForTag(TestTags.DETAIL_SCREEN)
            compose.waitForTag(weight(0))
            waitForText(weight(0), "60")
            waitForText(reps(0), "8")
            assertEquals(
                0,
                compose.onAllNodes(hasTestTag(weight(1))).fetchSemanticsNodes().size,
            )
        }
    }
}
