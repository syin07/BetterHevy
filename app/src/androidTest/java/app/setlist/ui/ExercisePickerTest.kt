package app.setlist.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The exercise picker: choosing, searching, filtering, creating and managing exercises. */
@RunWith(AndroidJUnit4::class)
class ExercisePickerTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container

    @Before
    fun setUp() {
        TestSupport.resetApp()
        runBlocking { container.workouts.startWorkout() }
    }

    private fun create(name: String, category: Category = Category.OTHER): Long = runBlocking {
        container.writes.run {
            container.exercises.create(name, category, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        }
    }

    /** Logs one done set of [exerciseId] in a finished workout, then starts a new active one. */
    private fun useInFinishedWorkout(exerciseId: Long) = runBlocking {
        container.writes.run {
            val workouts = container.workouts
            val active = workouts.getActiveWorkout()!!
            workouts.addExercise(active.id, exerciseId)
            val set = workouts.getWorkout(active.id)!!.exercises.single().sets.single()
            workouts.setField(set.id, FieldType.WEIGHT, 10.0)
            workouts.setField(set.id, FieldType.REPS, 5.0)
            workouts.setDone(set.id, true)
            workouts.finishWorkout(active.id)
            workouts.startWorkout()
        }
    }

    private fun openPicker() {
        compose.onNodeWithTag(TestTags.START_WORKOUT).performClick() // reads "Resume workout"
        compose.waitForTag(TestTags.ADD_EXERCISE)
        compose.onNodeWithTag(TestTags.ADD_EXERCISE).performClick()
        compose.waitForTag(TestTags.PICKER_SCREEN)
    }

    private fun search(text: String) {
        compose.onNodeWithTag(TestTags.PICKER_SEARCH).performTextInput(text)
    }

    private fun openMenu(name: String) {
        compose.waitForTag(TestTags.pickerMenu(name))
        compose.onNodeWithTag(TestTags.pickerMenu(name)).performClick()
    }

    private fun chip(key: String) {
        compose.onNodeWithTag(TestTags.PICKER_CHIPS).performScrollToNode(hasTestTag(TestTags.pickerChip(key)))
        compose.onNodeWithTag(TestTags.pickerChip(key)).performClick()
    }

    private fun item(name: String) = compose.onNodeWithTag(TestTags.pickerItem(name))

    private fun launchPicker(block: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            openPicker()
            block()
        }
    }

    @Test
    fun pickingAnExerciseAddsItToTheWorkout() {
        launchPicker {
            compose.waitForTag(TestTags.pickerItem("Bench Press"))
            item("Bench Press").performClick()
            compose.waitForTag(TestTags.setField(0, 0, "WEIGHT"))
            compose.onNodeWithText("Bench Press").assertIsDisplayed()
        }
        runBlocking {
            container.writes.drain()
            val id = container.workouts.getActiveWorkout()!!.id
            val cards = container.workouts.getWorkout(id)!!.exercises
            assertEquals(1, cards.size)
        }
    }

    @Test
    fun anExerciseUsedBeforeIsListedFirst() {
        val used = create("Zzz Used")
        useInFinishedWorkout(used)
        launchPicker {
            compose.waitForTag(TestTags.pickerItem("Zzz Used"))
            val firstItem = SemanticsMatcher("first picker item") { node ->
                node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("picker_item_") == true
            }
            val tag = compose.onAllNodes(firstItem).onFirst().fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.TestTag)
            assertEquals(TestTags.pickerItem("Zzz Used"), tag)
        }
    }

    @Test
    fun searchNarrowsTheListIgnoringCase() {
        create("Zzz Alpha")
        create("Zzz Beta")
        launchPicker {
            search("zZZ")
            compose.waitForTag(TestTags.pickerItem("Zzz Beta"))
            search(" aLPHA")
            compose.waitUntilGone(hasTestTag(TestTags.pickerItem("Zzz Beta")))
            item("Zzz Alpha").assertIsDisplayed()
        }
    }

    @Test
    fun anEmptySearchShowsAMessageAndTheNewExerciseAction() {
        launchPicker {
            search("qqqq no such")
            compose.waitForTag(TestTags.PICKER_EMPTY)
            compose.onNodeWithTag(TestTags.PICKER_NEW).assertIsDisplayed()
        }
    }

    @Test
    fun aCategoryChipNarrowsTheListAndAllRestoresIt() {
        create("Zzz Cardio", Category.CARDIO)
        create("Zzz Chest", Category.CHEST)
        launchPicker {
            search("Zzz")
            compose.waitForTag(TestTags.pickerItem("Zzz Chest"))
            chip("CARDIO")
            compose.waitUntilGone(hasTestTag(TestTags.pickerItem("Zzz Chest")))
            item("Zzz Cardio").assertIsDisplayed()
            chip("ALL")
            compose.waitForTag(TestTags.pickerItem("Zzz Chest"))
            item("Zzz Cardio").assertIsDisplayed()
        }
    }

    @Test
    fun creatingARunExerciseAddsAndPicksIt() {
        launchPicker {
            compose.onNodeWithTag(TestTags.PICKER_NEW).performClick()
            compose.waitForTag(TestTags.FORM_NAME)
            compose.onNodeWithTag(TestTags.FORM_NAME).performTextInput("Hill Sprint")
            compose.onNodeWithTag(TestTags.formCategory("CARDIO")).performClick()
            compose.onNodeWithTag(TestTags.preset("Run")).performClick()
            compose.onNodeWithTag(TestTags.FORM_SAVE).performClick()
            compose.waitForTag(TestTags.setField(0, 0, "SPEED"))
            compose.onNodeWithTag(TestTags.setField(0, 0, "DISTANCE")).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.setField(0, 0, "DURATION")).assertIsDisplayed()
        }
        runBlocking {
            container.writes.drain()
            val created = container.exercises.findByName("Hill Sprint")!!
            assertEquals(Category.CARDIO, created.category)
            assertEquals(listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED), created.columns)
        }
    }

    @Test
    fun columnsCanBeReorderedRemovedAndAdded() {
        launchPicker {
            compose.onNodeWithTag(TestTags.PICKER_NEW).performClick()
            compose.waitForTag(TestTags.FORM_NAME)
            compose.onNodeWithTag(TestTags.FORM_NAME).performTextInput("Odd Lift")
            // Starts as Weight, Reps: move Reps up, add RPE, remove Weight.
            compose.onNodeWithTag(TestTags.columnUp("REPS")).performClick()
            compose.onNodeWithTag(TestTags.columnAdd("RPE")).performClick()
            compose.onNodeWithTag(TestTags.columnRemove("WEIGHT")).performClick()
            compose.onNodeWithTag(TestTags.FORM_SAVE).performClick()
            compose.waitForTag(TestTags.setField(0, 0, "RPE"))
        }
        runBlocking {
            container.writes.drain()
            assertEquals(
                listOf(FieldType.REPS, FieldType.RPE),
                container.exercises.findByName("Odd Lift")!!.columns,
            )
        }
    }

    @Test
    fun aBlankOrDuplicateNameIsRefused() {
        launchPicker {
            compose.onNodeWithTag(TestTags.PICKER_NEW).performClick()
            compose.waitForTag(TestTags.FORM_NAME)
            compose.onNodeWithTag(TestTags.FORM_SAVE).performClick()
            compose.waitFor(hasText("Enter a name"))

            compose.onNodeWithTag(TestTags.FORM_NAME).performTextInput("bench PRESS")
            compose.onNodeWithTag(TestTags.FORM_SAVE).performClick()
            compose.waitFor(hasText("An exercise with this name already exists"))
            compose.onNodeWithTag(TestTags.PICKER_SCREEN).assertIsDisplayed()
        }
        runBlocking {
            container.writes.drain()
            val all = container.exercises.exercises.first()
            assertEquals(1, all.count { it.name.equals("bench press", ignoreCase = true) })
        }
    }

    @Test
    fun renameAndChangeCategoryShowInTheList() {
        create("Zzz Old")
        launchPicker {
            search("Zzz")
            openMenu("Zzz Old")
            compose.onNodeWithTag(TestTags.MENU_EDIT).performClick()
            compose.waitForTag(TestTags.FORM_NAME)
            compose.onNodeWithTag(TestTags.FORM_NAME).performTextReplacement("Zzz New")
            compose.onNodeWithTag(TestTags.formCategory("LEGS")).performClick()
            compose.onNodeWithTag(TestTags.FORM_SAVE).performClick()
            compose.waitForTag(TestTags.pickerItem("Zzz New"))
            item("Zzz New").assertTextContains("Legs", substring = true)
            item("Zzz Old").assertDoesNotExist()
        }
    }

    @Test
    fun archivingHidesAnExerciseUntilShowArchivedAndUnarchiveBringsItBack() {
        create("Zzz Arch")
        launchPicker {
            search("Zzz")
            openMenu("Zzz Arch")
            compose.onNodeWithTag(TestTags.MENU_ARCHIVE).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.pickerItem("Zzz Arch")))

            compose.onNodeWithTag(TestTags.PICKER_SHOW_ARCHIVED).performClick()
            compose.waitForTag(TestTags.pickerItem("Zzz Arch"))
            item("Zzz Arch").assertTextContains("Archived", substring = true)
            // An archived exercise cannot be picked.
            item("Zzz Arch").performClick()
            compose.onNodeWithTag(TestTags.PICKER_SCREEN).assertIsDisplayed()
            assertEquals(0, activeCardCount())

            openMenu("Zzz Arch")
            compose.onNodeWithText("Unarchive").performClick()
            runBlocking { container.writes.drain() }
            compose.onNodeWithTag(TestTags.PICKER_SHOW_ARCHIVED).performClick()
            compose.waitForTag(TestTags.pickerItem("Zzz Arch"))
            item("Zzz Arch").performClick()
            compose.waitForTag(TestTags.setField(0, 0, "WEIGHT"))
        }
    }

    @Test
    fun anExerciseWithoutHistoryCanBeDeletedAfterConfirming() {
        create("Zzz Gone")
        launchPicker {
            search("Zzz")
            openMenu("Zzz Gone")
            compose.onNodeWithTag(TestTags.MENU_DELETE).performClick()
            compose.waitFor(hasText("Delete Zzz Gone? This cannot be undone."))
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            item("Zzz Gone").assertIsDisplayed()

            openMenu("Zzz Gone")
            compose.onNodeWithTag(TestTags.MENU_DELETE).performClick()
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.pickerItem("Zzz Gone")))
        }
        runBlocking {
            container.writes.drain()
            assertNull(container.exercises.findByName("Zzz Gone"))
        }
    }

    @Test
    fun anExerciseWithHistoryOffersNoDelete() {
        val used = create("Zzz Used")
        useInFinishedWorkout(used)
        launchPicker {
            openMenu("Zzz Used")
            compose.waitForTag(TestTags.MENU_EDIT)
            compose.onNodeWithTag(TestTags.MENU_ARCHIVE).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.MENU_DELETE).assertDoesNotExist()
        }
        runBlocking { assertNotNull(container.exercises.findByName("Zzz Used")) }
    }

    private fun activeCardCount(): Int = runBlocking {
        container.writes.drain()
        val id = container.workouts.getActiveWorkout()!!.id
        container.workouts.getWorkout(id)!!.exercises.size
    }

    @Test
    fun aDoubleTapOnARowAddsTheExerciseOnce() {
        launchPicker {
            compose.waitForTag(TestTags.pickerItem("Bench Press"))
            item("Bench Press").performTouchInput {
                click()
                click()
            }
            compose.waitForTag(TestTags.setField(0, 0, "WEIGHT"))
            assertEquals(1, activeCardCount())
        }
    }

    @Test
    fun aNotificationTapWithThePickerOpenShowsTheWorkoutAndBackGoesHome() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openPicker()
            scenario.onActivity { activity ->
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(
                    activity,
                    android.content.Intent(activity.intent)
                        .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_WORKOUT),
                )
            }
            compose.waitForTag(TestTags.WORKOUT_SCREEN)
            compose.waitUntilGone(hasTestTag(TestTags.PICKER_SCREEN))
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForTag(TestTags.START_WORKOUT)
            compose.onNodeWithTag(TestTags.PICKER_SCREEN).assertDoesNotExist()
        }
    }
}
