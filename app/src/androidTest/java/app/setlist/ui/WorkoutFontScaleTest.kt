package app.setlist.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The workout screen at 130% font scale with long names: nothing overlaps or leaves the screen (PRD 5). */
@RunWith(AndroidJUnit4::class)
class WorkoutFontScaleTest {
    @get:Rule
    val compose = createComposeRule()

    private fun set(id: Long, position: Int, done: Boolean) = WorkoutSet(
        id = id,
        position = position,
        done = done,
        values = SetValues(weightKg = 102.5, reps = 12),
        autoMask = 0,
        prType = null,
    )

    private val detail = WorkoutDetail(
        workout = Workout(
            id = 1,
            name = "Saturday morning full body strength session with a very long name",
            startedAt = System.currentTimeMillis(),
            finishedAt = null,
            note = "",
            routineId = null,
        ),
        exercises = listOf(
            WorkoutExercise(
                id = 1,
                exerciseId = 1,
                name = "Dumbbell Incline Bulgarian Split Squat With A Long Name",
                position = 0,
                note = "",
                columns = listOf(FieldType.WEIGHT, FieldType.REPS),
                sets = listOf(set(1, 0, true), set(2, 1, false)),
            ),
        ),
    )

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun topBarAndRowsFitAt130PercentFontScale() {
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
        fun within(name: String, r: Rect) = assertTrue(
            "$name $r outside root $root",
            r.left >= root.left - 0.5f && r.right <= root.right + 0.5f && r.top >= root.top - 0.5f &&
                r.bottom <= root.bottom + 0.5f,
        )
        fun apart(a: String, b: String) {
            val ra = bounds(a)
            val rb = bounds(b)
            assertTrue("$a $ra overlaps $b $rb", ra.right <= rb.left + 0.5f || rb.right <= ra.left + 0.5f)
        }

        val close = bounds(TestTags.WORKOUT_CLOSE)
        val title = bounds(TestTags.WORKOUT_TITLE)
        val finish = bounds(TestTags.WORKOUT_FINISH)
        val overflow = bounds(TestTags.WORKOUT_OVERFLOW)
        within("close", close)
        within("title", title)
        within("finish", finish)
        within("overflow", overflow)
        apart(TestTags.WORKOUT_CLOSE, TestTags.WORKOUT_TITLE)
        apart(TestTags.WORKOUT_TITLE, TestTags.WORKOUT_FINISH)
        apart(TestTags.WORKOUT_FINISH, TestTags.WORKOUT_OVERFLOW)

        within("exercise title", bounds(TestTags.exerciseTitle(0)))
        apart(TestTags.dragHandle(0), TestTags.exerciseTitle(0))
        apart(TestTags.exerciseTitle(0), TestTags.exerciseMenu(0))
        for (i in 0..1) {
            within("done $i", bounds(TestTags.setDone(0, i)))
            within("weight $i", bounds(TestTags.setField(0, i, "WEIGHT")))
            within("reps $i", bounds(TestTags.setField(0, i, "REPS")))
            apart(TestTags.setField(0, i, "REPS"), TestTags.setDone(0, i))
        }
    }
}
