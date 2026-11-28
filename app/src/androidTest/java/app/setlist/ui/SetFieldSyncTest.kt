package app.setlist.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.ui.common.TestTags
import app.setlist.waitForTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The round trip between a set field and the database (decision 0005): what is typed
 * is what gets stored, and a change made elsewhere always shows up in the field.
 */
@RunWith(AndroidJUnit4::class)
class SetFieldSyncTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container
    private val weightTag = TestTags.setField(0, 0, "WEIGHT")
    private var setId = 0L

    @Before
    fun setUp() {
        TestSupport.resetApp()
        runBlocking {
            val bench = container.exercises.findByName("Bench Press")!!
            val workoutId = container.workouts.startWorkout()
            container.workouts.addExercise(workoutId, bench.id)
            setId = container.workouts.getWorkout(workoutId)!!.exercises.single().sets.single().id
        }
    }

    private fun fieldText(): String =
        compose.onNodeWithTag(weightTag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun storedWeight(): Double? = runBlocking {
        container.writes.drain()
        container.database.workoutDao().getSet(setId)!!.weightKg
    }

    private fun waitForFieldText(expected: String) {
        compose.waitUntil(5_000) { fieldText() == expected }
    }

    @Test
    fun aNotificationTapOpensTheActiveWorkout() {
        val intent = android.content.Intent(TestSupport.app, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_WORKOUT)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            compose.waitForTag(weightTag)
        }
    }

    @Test
    fun aNotificationTapWhileTheAppIsOpenOpensTheWorkout() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForTag(TestTags.START_WORKOUT)
            // The app is running on Home; the tap arrives as a new intent.
            // Delivered the way the system delivers it to a running singleTask activity.
            scenario.onActivity { activity ->
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(
                    activity,
                    // A copy of the launch intent plus the extra: MainActivity keeps the
                    // new intent, and ActivityScenario recognises its activity by intent.
                    android.content.Intent(activity.intent)
                        .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_WORKOUT),
                )
            }
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            compose.waitForTag(weightTag)
        }
    }

    private fun openWorkout() {
        compose.onNodeWithTag(TestTags.START_WORKOUT).performClick() // reads "Resume workout"
        compose.waitForTag(weightTag)
    }

    @Test
    fun typingOneCharacterAtATimeStoresTheFinalValue() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val field = compose.onNodeWithTag(weightTag)
            field.performTextInput("6")
            field.performTextInput("0")
            field.performTextInput(".")
            field.performTextInput("5")
            compose.waitForIdle()
            assertEquals(60.5, storedWeight()!!, 0.0)
            waitForFieldText("60.5")

            // Delete and retype: the late echoes of 60.5 and of "empty" must not win.
            field.performTextClearance()
            field.performTextInput("7")
            field.performTextInput("2")
            compose.waitForIdle()
            assertEquals(72.0, storedWeight()!!, 0.0)
            waitForFieldText("72")
        }
    }

    @Test
    fun anOutsideChangeShowsEvenIfThatValueWasTypedAndDeletedBefore() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val field = compose.onNodeWithTag(weightTag)
            // Type 8 and delete it again: the field has now "sent" 8 and empty.
            field.performTextInput("8")
            field.performTextClearance()
            compose.waitForIdle()
            assertNull(storedWeight())
            waitForFieldText("")

            // Something else writes 8 (as tick-fill will). The field must show it.
            container.writes.post { container.workouts.setField(setId, FieldType.WEIGHT, 8.0) }
            waitForFieldText("8")

            // And a different outside value replaces what the field shows.
            container.writes.post { container.workouts.setField(setId, FieldType.WEIGHT, 70.0) }
            waitForFieldText("70")
            assertEquals(70.0, storedWeight()!!, 0.0)

            // Typing still works afterwards and is what ends up stored.
            field.performTextClearance()
            field.performTextInput("7")
            field.performTextInput("5")
            compose.waitForIdle()
            assertEquals(75.0, storedWeight()!!, 0.0)
            waitForFieldText("75")
        }
    }
}
