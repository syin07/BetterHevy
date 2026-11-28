package app.setlist.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.Versioned
import app.setlist.WriteQueue
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.ui.common.SetFieldInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SetFieldInput against a real WriteQueue and a fake store whose writes can be slow
 * or fail. This forces the cases decision 0005 exists for: snapshots older than what
 * has been typed, and writes that never land.
 */
@RunWith(AndroidJUnit4::class)
class SetFieldInputTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = WriteQueue(scope)
    // Never suspends the emitter: a queued write must not wait for the UI to collect,
    // or a test thread blocked in settle() would deadlock with the write queue.
    private val changes = MutableSharedFlow<Unit>(
        replay = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    ).also { it.tryEmit(Unit) }

    @Volatile private var stored: Double? = null
    @Volatile private var writeDelayMillis = 0L
    @Volatile private var failNextWrite = false

    /** When set, the fake store behaves like auto-calculation: a cleared cell is refilled with this. */
    @Volatile private var calculatedValue: Double? = null
    @Volatile private var storedIsCalculated = false

    @After
    fun tearDown() = scope.cancel()

    private fun write(value: Double?): Long = queue.post {
        delay(writeDelayMillis)
        if (failNextWrite) {
            failNextWrite = false
            error("disk full")
        }
        val refill = calculatedValue
        if (value == null && refill != null) {
            stored = refill
            storedIsCalculated = true
        } else {
            stored = value
            storedIsCalculated = false
        }
        changes.tryEmit(Unit)
    }

    private fun showField() {
        // The calculated flag travels in the same snapshot as the value, as autoMask does in the app.
        val snapshots = queue.versioned(changes) { stored to storedIsCalculated }
        compose.setContent {
            val snapshot by snapshots.collectAsState(Versioned(0L, stored to storedIsCalculated))
            val focusManager = LocalFocusManager.current
            Column {
                Button(onClick = { focusManager.clearFocus() }, modifier = Modifier.testTag("leave")) { Text("Leave") }
                SetFieldInput(
                    field = FieldType.WEIGHT,
                    value = snapshot.value.first,
                    version = snapshot.version,
                    units = UnitPrefs.METRIC,
                    onValueChange = ::write,
                    writeSeqNow = { queue.posted },
                    calculated = snapshot.value.second,
                    testTag = "field",
                )
            }
        }
    }

    private fun text(): String =
        compose.onNodeWithTag("field").fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun settle() = runBlocking { queue.drain() }

    @Test
    fun snapshotsOlderThanWhatWasTypedNeverReplaceTheText() {
        showField()
        writeDelayMillis = 250 // every keystroke's write is still queued when the next is typed
        val field = compose.onNodeWithTag("field")
        field.performTextInput("6")
        field.performTextInput("0")
        field.performTextInput("5")
        assertEquals("605", text())
        // While the writes of 6 and 60 land and are read back, the text must stay.
        repeat(8) {
            Thread.sleep(100)
            compose.waitForIdle()
            assertEquals("605", text())
        }
        settle()
        compose.waitForIdle()
        assertEquals(605.0, stored!!, 0.0)
        assertEquals("605", text())
    }

    @Test
    fun aFailedWriteFallsBackToWhatIsStoredAndCanBeTypedAgain() {
        stored = 60.0
        showField()
        compose.waitUntil(5_000) { text() == "60" }

        failNextWrite = true
        compose.onNodeWithTag("field").performTextReplacement("70")
        // The write fails: the field must stop showing 70, which the store does not hold.
        compose.waitUntil(5_000) { text() == "60" }
        assertEquals(60.0, stored!!, 0.0)
        assertEquals("disk full", runBlocking { withTimeout(5_000) { queue.failures.first() } }.message)

        // Typing the same value again is sent again and now lands.
        compose.onNodeWithTag("field").performTextReplacement("70")
        settle()
        compose.waitUntil(5_000) { stored == 70.0 }
        assertEquals("70", text())
    }

    @Test
    fun leavingTheFieldWithInvalidTextPutsBackTheValueItHadOnFocus() {
        stored = 60.0
        showField()
        compose.waitUntil(5_000) { text() == "60" }
        val field = compose.onNodeWithTag("field")

        // "7" is valid and is written; "7.5.5" is not a number.
        field.performTextReplacement("7")
        settle()
        compose.waitUntil(5_000) { stored == 7.0 }
        field.performTextReplacement("7.5.5")
        compose.onNodeWithTag("leave").performClick()

        // The abandoned edit must not leave 7 behind.
        compose.waitUntil(5_000) { text() == "60" }
        settle()
        assertEquals(60.0, stored!!, 0.0)
    }

    @Test
    fun leavingWithInvalidTextDoesNotUndoAnOutsideChange() {
        showField()
        val field = compose.onNodeWithTag("field")
        // The field is focused and holds text that is not a number; it wrote nothing.
        field.performTextReplacement(".")
        // Something else stores 60 meanwhile (as tick-fill will).
        queue.post {
            stored = 60.0
            changes.tryEmit(Unit)
        }
        settle()
        compose.onNodeWithTag("leave").performClick()

        // Leaving must show the outside value, not write the old empty value over it.
        compose.waitUntil(5_000) { text() == "60" }
        settle()
        assertEquals(60.0, stored!!, 0.0)
    }

    @Test
    fun leavingWithInvalidTextAfterAnOutsideChangeOverItsOwnWriteKeepsTheOutsideValue() {
        stored = 60.0
        showField()
        compose.waitUntil(5_000) { text() == "60" }
        val field = compose.onNodeWithTag("field")
        field.performTextReplacement("7") // the field's own write
        settle()
        compose.waitUntil(5_000) { stored == 7.0 }
        field.performTextReplacement("7..") // now invalid
        queue.post { // an outside write lands after the field's own
            stored = 80.0
            changes.tryEmit(Unit)
        }
        settle()
        compose.onNodeWithTag("leave").performClick()

        compose.waitUntil(5_000) { text() == "80" }
        settle()
        assertEquals(80.0, stored!!, 0.0)
    }

    @Test
    fun anAbandonedEditAfterAnEarlierOutsideWriteGoesBackToThatValue() {
        showField()
        // The value arrives from outside (as tick-fill does) before the field is touched.
        queue.post {
            stored = 60.0
            changes.tryEmit(Unit)
        }
        compose.waitUntil(5_000) { text() == "60" }
        val field = compose.onNodeWithTag("field")
        field.performTextReplacement("6") // valid, written
        settle()
        compose.waitUntil(5_000) { stored == 6.0 }
        field.performTextReplacement("6..") // abandoned
        compose.onNodeWithTag("leave").performClick()

        compose.waitUntil(5_000) { text() == "60" }
        settle()
        assertEquals(60.0, stored!!, 0.0)
    }

    @Test
    fun anAbandonedEditOfACalculatedValueGivesTheCellBackToTheCalculation() {
        // The cell shows a calculated 12; the store recalculates whenever it is cleared.
        calculatedValue = 12.0
        stored = 12.0
        storedIsCalculated = true
        showField()
        compose.waitUntil(5_000) { text() == "12" }
        val field = compose.onNodeWithTag("field")

        field.performTextReplacement("5") // a valid first keystroke: stored as typed
        settle()
        compose.waitUntil(5_000) { stored == 5.0 && !storedIsCalculated }
        field.performTextReplacement("5..") // abandoned
        compose.onNodeWithTag("leave").performClick()

        // Not "12 as a typed number": the cell is cleared and the calculation refills it.
        compose.waitUntil(5_000) { text() == "12" }
        settle()
        assertEquals(12.0, stored!!, 0.0)
        assertEquals(true, storedIsCalculated)
    }

    @Test
    fun aTypedValueStillOnItsWayIsNotMistakenForACalculatedOne() {
        calculatedValue = 12.0
        stored = 12.0
        storedIsCalculated = true
        showField()
        compose.waitUntil(5_000) { text() == "12" }
        val field = compose.onNodeWithTag("field")

        // He types 13 over the calculated 12 and leaves; the write is slow.
        writeDelayMillis = 400
        field.performTextReplacement("13")
        compose.onNodeWithTag("leave").performClick()
        // He comes straight back, before the snapshot with 13 has arrived (the cell
        // still reports "calculated"), types on and abandons the edit.
        field.performTextReplacement("14")
        field.performTextReplacement("14..")
        compose.onNodeWithTag("leave").performClick()

        // The committed 13 is what must remain: typed, not recalculated to 12.
        settle()
        compose.waitUntil(5_000) { stored == 13.0 }
        compose.waitUntil(5_000) { text() == "13" }
        assertEquals(false, storedIsCalculated)
    }

    @Test
    fun abandoningACalculatedCellWhoseInputWasClearedLeavesItEmpty() {
        calculatedValue = 12.0
        stored = 12.0
        storedIsCalculated = true
        showField()
        compose.waitUntil(5_000) { text() == "12" }
        val field = compose.onNodeWithTag("field")
        field.performTextReplacement("5")
        settle()
        // Meanwhile an input was cleared elsewhere: nothing can be calculated any more.
        calculatedValue = null
        field.performTextReplacement("5..")
        compose.onNodeWithTag("leave").performClick()

        compose.waitUntil(5_000) { text() == "" }
        settle()
        assertEquals(null, stored)
    }

    @Test
    fun leavingTheFieldWithValidTextKeepsIt() {
        stored = 60.0
        showField()
        compose.waitUntil(5_000) { text() == "60" }
        compose.onNodeWithTag("field").performTextReplacement("62.")
        compose.onNodeWithTag("leave").performClick()
        compose.waitUntil(5_000) { text() == "62" }
        settle()
        assertEquals(62.0, stored!!, 0.0)
    }

    @Test
    fun anOutsideChangeReplacesTheText() {
        showField()
        compose.onNodeWithTag("field").performTextInput("8")
        compose.onNodeWithTag("field").performTextReplacement("")
        settle()
        compose.waitUntil(5_000) { stored == null && text() == "" }

        // Something else stores 8, the value this field typed and deleted before.
        queue.post {
            stored = 8.0
            changes.tryEmit(Unit)
        }
        compose.waitUntil(5_000) { text() == "8" }
    }
}
