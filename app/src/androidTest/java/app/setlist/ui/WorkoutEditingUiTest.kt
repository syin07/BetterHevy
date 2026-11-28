package app.setlist.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.FieldType
import app.setlist.data.model.WorkoutDetail
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Editing a workout in progress: reorder, remove, swipe-delete, untick, rename, discard (SAN-185). */
@RunWith(AndroidJUnit4::class)
class WorkoutEditingUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container
    private var workoutId = 0L

    @Before
    fun setUp() {
        TestSupport.resetApp()
        runBlocking {
            workoutId = container.workouts.startWorkout()
            for (name in listOf("Bench Press", "Squat", "Deadlift")) {
                container.workouts.addExercise(workoutId, container.exercises.findByName(name)!!.id)
            }
        }
    }

    private fun detail(): WorkoutDetail = runBlocking {
        container.writes.drain()
        container.workouts.getWorkout(workoutId)!!
    }

    private fun storedNames() = detail().exercises.map { it.name }

    private fun openWorkout(waitForCards: Boolean = true) {
        compose.onNodeWithTag(TestTags.START_WORKOUT).performClick() // reads "Resume workout"
        compose.waitForTag(TestTags.WORKOUT_SCREEN)
        if (waitForCards) compose.waitForTag(TestTags.exerciseTitle(0))
    }

    private fun titleText(index: Int): String =
        compose.onNodeWithTag(TestTags.exerciseTitle(index)).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun waitForTitles(vararg names: String) {
        try {
            compose.waitUntil(5_000) {
                names.indices.all { i ->
                    compose.onAllNodes(hasTestTag(TestTags.exerciseTitle(i))).fetchSemanticsNodes().isNotEmpty() &&
                        titleText(i) == names[i]
                }
            }
        } catch (e: Throwable) {
            throw AssertionError(
                "expected ${names.toList()}, stored ${storedNames()}; tree:\n" + compose.onRoot().printToString(6),
                e,
            )
        }
    }

    private fun fieldText(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun tickFirstSet(exerciseIndex: Int, weight: Double) = runBlocking {
        val setId = detail().exercises[exerciseIndex].sets.first().id
        container.writes.run {
            container.workouts.setField(setId, FieldType.WEIGHT, weight)
            container.workouts.setDone(setId, true)
        }
    }

    private fun openCardMenu(index: Int) {
        compose.onNodeWithTag(TestTags.exerciseMenu(index)).performClick()
    }

    @Test
    fun moveDownAndMoveUpChangeTheOrder() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            openCardMenu(0)
            compose.onNodeWithTag(TestTags.MENU_MOVE_UP).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.MENU_MOVE_DOWN).assertIsEnabled().performClick()
            waitForTitles("Squat", "Bench Press", "Deadlift")
            assertEquals(listOf("Squat", "Bench Press", "Deadlift"), storedNames())

            openCardMenu(2)
            compose.onNodeWithTag(TestTags.MENU_MOVE_DOWN).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.MENU_MOVE_UP).performClick()
            waitForTitles("Squat", "Deadlift", "Bench Press")
            assertEquals(listOf("Squat", "Deadlift", "Bench Press"), storedNames())
        }
    }

    @Test
    fun draggingTheHandlePastTheNextCardReordersIt() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            compose.onNodeWithTag(TestTags.dragHandle(0)).performTouchInput {
                down(center)
                repeat(16) { moveBy(Offset(0f, 45f)) }
                up()
            }
            waitForTitles("Squat", "Bench Press", "Deadlift")
            assertEquals(listOf("Squat", "Bench Press", "Deadlift"), storedNames())
            // Positions are stored as 0..n-1.
            assertEquals(listOf(0, 1, 2), detail().exercises.map { it.position })
        }
    }

    @Test
    fun removingACardWithTickedSetsAsksFirst() {
        tickFirstSet(0, 60.0)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            openCardMenu(0)
            compose.onNodeWithTag(TestTags.MENU_REMOVE_EXERCISE).performClick()
            compose.onNodeWithText("Remove Bench Press?").assertExists()
            compose.onNodeWithText("Its 1 completed set will be deleted.").assertExists()
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasText("Remove Bench Press?"))
            assertEquals(listOf("Bench Press", "Squat", "Deadlift"), storedNames())

            openCardMenu(0)
            compose.onNodeWithTag(TestTags.MENU_REMOVE_EXERCISE).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            waitForTitles("Squat", "Deadlift")
            assertEquals(listOf("Squat", "Deadlift"), storedNames())
        }
    }

    @Test
    fun removingACardWithoutTickedSetsHappensAtOnce() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")

            openCardMenu(1)
            compose.onNodeWithTag(TestTags.MENU_REMOVE_EXERCISE).performClick()
            waitForTitles("Bench Press", "Deadlift")
            assertEquals(listOf("Bench Press", "Deadlift"), storedNames())
        }
    }

    @Test
    fun swipingARowLeftDeletesItAndTheRowsBelowKeepTheirText() {
        runBlocking {
            val cardId = detail().exercises[0].id
            container.writes.run {
                container.workouts.addSet(cardId)
                container.workouts.addSet(cardId)
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val weight = { set: Int -> TestTags.setField(0, set, "WEIGHT") }
            compose.waitForTag(weight(2))
            compose.onNodeWithTag(weight(0)).performTextInput("10")
            compose.onNodeWithTag(weight(1)).performTextInput("20")
            compose.onNodeWithTag(weight(2)).performTextInput("30")
            compose.waitForIdle()

            compose.onNodeWithTag(TestTags.setRow(0, 1)).performTouchInput { swipeLeft() }
            compose.waitUntilGone(hasTestTag(TestTags.setRow(0, 2)))

            compose.waitUntil(5_000) { fieldText(weight(0)) == "10" && fieldText(weight(1)) == "30" }
            val stored = detail().exercises[0].sets
            assertEquals(2, stored.size)
            assertEquals(listOf(10.0, 30.0), stored.map { it.values[FieldType.WEIGHT] })
            assertEquals(listOf(0, 1), stored.map { it.position })
        }
    }

    @Test
    fun untickingKeepsTheValuesAndATickedRowCanBeEdited() {
        tickFirstSet(0, 50.0)
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            val weight = TestTags.setField(0, 0, "WEIGHT")
            compose.waitForTag(weight)
            compose.waitUntil(5_000) { fieldText(weight) == "50" }

            // Edit while ticked.
            compose.onNodeWithTag(weight).performTextClearance()
            compose.onNodeWithTag(weight).performTextInput("55")
            compose.waitForIdle()
            assertEquals(55.0, detail().exercises[0].sets[0].values[FieldType.WEIGHT]!!, 0.0)
            assertTrue(detail().exercises[0].sets[0].done)

            // Untick: done is off, the value stays.
            compose.onNodeWithTag(TestTags.setDone(0, 0)).performClick()
            compose.waitForIdle()
            val set = detail().exercises[0].sets[0]
            assertFalse(set.done)
            assertEquals(55.0, set.values[FieldType.WEIGHT]!!, 0.0)
            compose.waitUntil(5_000) { fieldText(weight) == "55" }
        }
    }

    @Test
    fun renamingTheWorkoutShowsAndStoresTheNewName() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.onNodeWithTag(TestTags.WORKOUT_TITLE).performClick()
            compose.waitForTag(TestTags.RENAME_FIELD)

            // A blank name cannot be saved.
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextClearance()
            compose.onNodeWithTag(TestTags.CONFIRM).assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextInput("   ")
            compose.onNodeWithTag(TestTags.CONFIRM).assertIsNotEnabled()

            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextClearance()
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextInput("  Push day  ")
            compose.onNodeWithTag(TestTags.CONFIRM).assertIsEnabled().performClick()
            compose.waitFor(hasText("Push day"))
            assertEquals("Push day", detail().workout.name)

            // Cancel leaves the name alone.
            compose.onNodeWithTag(TestTags.WORKOUT_TITLE).performClick()
            compose.waitForTag(TestTags.RENAME_FIELD)
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextClearance()
            compose.onNodeWithTag(TestTags.RENAME_FIELD).performTextInput("Other")
            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.RENAME_FIELD))
            assertEquals("Push day", detail().workout.name)
        }
    }

    @Test
    fun discardingAsksAndThenDeletesTheWorkout() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.onNodeWithTag(TestTags.WORKOUT_OVERFLOW).performClick()
            compose.onNodeWithTag(TestTags.MENU_DISCARD_WORKOUT).performClick()
            compose.onNodeWithText("Discard workout?").assertExists()
            compose.onNodeWithText("Everything logged in it will be deleted.").assertExists()

            compose.onNodeWithTag(TestTags.DISMISS).performClick()
            compose.waitUntilGone(hasText("Discard workout?"))
            assertEquals(3, detail().exercises.size)

            compose.onNodeWithTag(TestTags.WORKOUT_OVERFLOW).performClick()
            compose.onNodeWithTag(TestTags.MENU_DISCARD_WORKOUT).performClick()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitFor(hasText("Start workout"))
            runBlocking {
                container.writes.drain()
                assertNull(container.workouts.getActiveWorkout())
                assertNull(container.workouts.getWorkout(workoutId))
            }
        }
    }

    @Test
    fun finishingWithNothingTickedOffersDiscard() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
            compose.onNodeWithText("Nothing to finish yet").assertExists()
            compose.onNodeWithTag(TestTags.FINISH_DISCARD).performClick()
            compose.onNodeWithText("Discard workout?").assertExists()
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitFor(hasText("Start workout"))
            runBlocking {
                container.writes.drain()
                assertNull(container.workouts.getWorkout(workoutId))
            }
        }
    }

    // ---- Drag reorder with cards of different heights and in a scrolling list (SAN-185 review) ----

    private fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun handleY(index: Int) =
        compose.onNodeWithTag(TestTags.dragHandle(index)).fetchSemanticsNode().boundsInRoot.center.y

    /** Presses the handle of card [index]. */
    private fun pressHandle(index: Int) {
        compose.onNodeWithTag(TestTags.dragHandle(index)).performTouchInput { down(center) }
    }

    /** Moves the held card by [dy] px in steps of at most [stepPx], waiting for idle after each. */
    private fun moveHeld(dy: Float, stepPx: Float = 30f) {
        val steps = (kotlin.math.abs(dy) / stepPx).toInt().coerceAtLeast(1)
        val stepDy = dy / steps
        repeat(steps) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, stepDy)) }
            compose.waitForIdle()
        }
    }

    /** Presses the handle of card [index] and moves it by [dy] px in small steps, then lets go. */
    private fun drag(index: Int, dy: Float, release: Boolean = true) {
        pressHandle(index)
        moveHeld(dy)
        if (release) releaseDrag()
    }

    private val gapPx
        get() = 12f * androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.displayMetrics.density

    private fun assertTitlesNow(vararg names: String) {
        compose.waitForIdle()
        assertEquals(names.toList(), names.indices.map { titleText(it) })
    }

    // The dragged card changes index mid-drag, so move and release through the root.
    private fun releaseDrag() = compose.onRoot().performTouchInput { up() }

    /** The card may still be settling after a swap; it must be on screen within a moment and stay so. */
    private fun waitDisplayed(text: String) {
        try {
            compose.waitUntil(3_000) { runCatching { compose.onNodeWithText(text).assertIsDisplayed() }.isSuccess }
        } catch (e: Throwable) {
            throw AssertionError("$text not displayed; tree:\n" + compose.onRoot().printToString(8), e)
        }
    }

    private fun addSets(exerciseIndex: Int, count: Int) = runBlocking {
        val cardId = detail().exercises[exerciseIndex].id
        container.writes.run { repeat(count) { container.workouts.addSet(cardId) } }
    }

    /**
     * Holds a card in the zone just past a neighbour's midpoint but short of its far edge, nudges
     * it further, and checks the order stays swapped after every nudge. A rule that swaps when the
     * dragged card's centre is inside the neighbour's bounds fails this with cards of unequal height.
     */
    private fun holdInZone(index: Int, dy: Float, nudge: Float, vararg swapped: String) {
        pressHandle(index)
        moveHeld(dy)
        assertTitlesNow(*swapped)
        repeat(5) {
            moveHeld(nudge, stepPx = 10f)
            assertTitlesNow(*swapped)
        }
        releaseDrag()
        waitForTitles(*swapped)
        assertEquals(swapped.toList(), storedNames())
    }

    @Test
    fun draggingCardsOfDifferentHeightsPastEachOtherDoesNotFlipBack() {
        addSets(1, 3) // Squat has four sets, the others one.
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            val g = gapPx
            // Heights of the first and second card, from the distance between title tops.
            fun heights(): Pair<Float, Float> {
                val s = (0..2).map { top(TestTags.exerciseTitle(it)) }
                return (s[1] - s[0] - g) to (s[2] - s[1] - g)
            }

            // Short card down: its bottom edge 20 px past the tall card's midpoint.
            val (_, tall1) = heights()
            holdInZone(0, g + tall1 / 2 + 20f, 10f, "Squat", "Bench Press", "Deadlift")

            // Short card up: its top edge 20 px past the tall card's midpoint.
            val (tall2, _) = heights()
            holdInZone(1, -(tall2 / 2 + g + 20f), -10f, "Bench Press", "Squat", "Deadlift")

            // Tall card down past a short one.
            val (short3, _) = heights()
            holdInZone(1, g + short3 / 2 + 20f, 10f, "Bench Press", "Deadlift", "Squat")

            // Tall card up past a short one.
            val (short4, _) = heights()
            holdInZone(2, -(short4 / 2 + g + 20f), -10f, "Bench Press", "Squat", "Deadlift")
        }
    }

    @Test
    fun oneBigMoveAcrossTwoCardsMovesTheCardTwoPlaces() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            val span = top(TestTags.exerciseTitle(2)) - top(TestTags.exerciseTitle(0))
            pressHandle(0)
            // A single event that crosses both midpoints.
            compose.onRoot().performTouchInput { moveBy(Offset(0f, span + 60f)) }
            compose.waitForIdle()
            releaseDrag()
            waitForTitles("Squat", "Deadlift", "Bench Press")
            assertEquals(listOf("Squat", "Deadlift", "Bench Press"), storedNames())

            // And back up two places in one event.
            val up = top(TestTags.exerciseTitle(2)) - top(TestTags.exerciseTitle(0))
            pressHandle(2)
            compose.onRoot().performTouchInput { moveBy(Offset(0f, -(up + 60f))) }
            compose.waitForIdle()
            releaseDrag()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            assertEquals(listOf("Bench Press", "Squat", "Deadlift"), storedNames())
        }
    }

    private val eight = listOf(
        "Bench Press", "Squat", "Deadlift", "Incline Bench Press",
        "Chest Fly", "Barbell Row", "Lat Pulldown", "Face Pull",
    )

    private fun addFiveMoreCards() = runBlocking {
        container.writes.run {
            for (name in eight.drop(3)) {
                container.workouts.addExercise(workoutId, container.exercises.findByName(name)!!.id)
            }
        }
    }

    @Test
    fun draggingIntoAndOutOfTheFirstPositionInAScrollingListKeepsTheCardInView() {
        addFiveMoreCards()
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            val step = top(TestTags.exerciseTitle(1)) - top(TestTags.exerciseTitle(0))

            // Card 1 up into position 0; Squat must stay on screen while it is held.
            drag(1, -(step * 0.9f), release = false)
            waitDisplayed("Squat")
            releaseDrag()
            waitForTitles("Squat", "Bench Press", "Deadlift")
            assertEquals(eight.take(3).let { listOf(it[1], it[0], it[2]) } + eight.drop(3), storedNames())

            // And out of position 0 again.
            drag(0, step * 0.9f, release = false)
            waitDisplayed("Squat")
            releaseDrag()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            assertEquals(eight, storedNames())
        }
    }

    // ---- Drag follow-ups (SAN-186) ----

    private fun tapHandle(index: Int) {
        compose.onNodeWithTag(TestTags.dragHandle(index)).performTouchInput {
            down(center)
            up()
        }
    }

    @Test
    fun aPlainTapOnAHandleLeavesTheOrderAndTheCardsAlone() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            val tops = (0..2).map { top(TestTags.exerciseTitle(it)) }

            tapHandle(1)
            compose.waitForIdle()

            assertEquals(listOf("Bench Press", "Squat", "Deadlift"), (0..2).map { titleText(it) })
            assertEquals(listOf("Bench Press", "Squat", "Deadlift"), storedNames())
            // No card is lifted or displaced.
            assertEquals(tops, (0..2).map { top(TestTags.exerciseTitle(it)) })
        }
    }

    @Test
    fun aTapOnAHandleWhileAMoveIsBeingSavedKeepsTheNewOrder() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            val step = top(TestTags.exerciseTitle(1)) - top(TestTags.exerciseTitle(0))

            // Hold the write queue, so the move stays unsaved for as long as the test wants.
            val gate = CompletableDeferred<Unit>()
            try {
                container.writes.post { gate.await() }
                drag(0, step * 0.9f)
                compose.waitForIdle()
                assertEquals(listOf("Squat", "Bench Press", "Deadlift"), (0..2).map { titleText(it) })

                tapHandle(2)
                compose.waitForIdle()
                // The move is still unsaved: the tap must not bring the old order back.
                assertEquals(listOf("Squat", "Bench Press", "Deadlift"), (0..2).map { titleText(it) })
            } finally {
                gate.complete(Unit)
            }
            waitForTitles("Squat", "Bench Press", "Deadlift")
            assertEquals(listOf("Squat", "Bench Press", "Deadlift"), storedNames())
            assertEquals(listOf("Squat", "Bench Press", "Deadlift"), (0..2).map { titleText(it) })
        }
    }

    @Test
    fun aSecondFingerOnAnotherHandleDuringADragIsIgnored() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openWorkout()
            waitForTitles("Bench Press", "Squat", "Deadlift")
            val h0 = compose.onNodeWithTag(TestTags.dragHandle(0)).fetchSemanticsNode().boundsInRoot.center
            val h1 = compose.onNodeWithTag(TestTags.dragHandle(1)).fetchSemanticsNode().boundsInRoot.center

            compose.onRoot().performTouchInput {
                down(0, h0)
                updatePointerBy(0, Offset(0f, 10f))
                move()
                // A second finger on the next card's handle, dragged far down.
                down(1, h1)
                repeat(12) {
                    updatePointerBy(1, Offset(0f, 45f))
                    move()
                }
                up(1)
                up(0)
            }
            compose.waitForIdle()
            // Finger 0 only moved 10 px: nothing may have been reordered by finger 1.
            assertEquals(listOf("Bench Press", "Squat", "Deadlift"), (0..2).map { titleText(it) })
            assertEquals(listOf("Bench Press", "Squat", "Deadlift"), storedNames())
        }
    }
}
