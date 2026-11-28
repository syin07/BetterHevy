package app.setlist.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.ParseResult
import app.setlist.core.UnitPrefs
import kotlinx.coroutines.flow.drop

private const val MAX_INPUT_LENGTH = 9

/** Only characters a set field can contain, and not too many of them. */
private val SetFieldFilter = InputTransformation {
    val typed = asCharSequence()
    val allowed = typed.length <= MAX_INPUT_LENGTH &&
        typed.all { it.isDigit() || it == '.' || it == ',' || it == ':' }
    if (!allowed) revertAllChanges()
}

/**
 * One cell of a set row: shows the stored SI [value] in the user's units and reports
 * every valid edit at once through [onValueChange] (PRD 2.3: typed values are written
 * immediately, not on "finish").
 *
 * The hard part is the round trip. Each edit is written through the WriteQueue and
 * comes back later in a new snapshot, possibly after the user has typed more. So:
 *
 * - [onValueChange] returns the sequence number of the write it queued.
 * - [version] says how many queued writes the snapshot holding [value] includes.
 * - While `version` is below this field's newest write, the snapshot is older than
 *   what was typed and is ignored. From then on the stored value is the truth: if it
 *   differs from the text, something else changed it (tick-fill, auto-calculation, a
 *   unit change) or the write failed, and the text follows.
 *
 * @param writeSeqNow the newest sequence number the write queue has handed out
 *   (`WriteQueue.posted`). A field that comes back with saved text (after the activity
 *   is recreated, or a card scrolls out and in) uses it to wait for a snapshot that
 *   includes whatever it wrote before.
 * @param placeholder greyed text shown while empty (the previous workout's value).
 * @param calculated the value was auto-calculated, not typed (PRD 4.5): it is shown in
 *   italics, and an abandoned edit hands the cell back to the calculation instead of
 *   writing the old number back as if it had been typed.
 * @param fontSize overrides the text size (rows with many columns use a smaller one).
 * @param horizontalPadding space between the cell's edge and its text.
 */
@Composable
fun SetFieldInput(
    field: FieldType,
    value: Double?,
    version: Long,
    units: UnitPrefs,
    onValueChange: (Double?) -> Long,
    writeSeqNow: () -> Long,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    calculated: Boolean = false,
    enabled: Boolean = true,
    testTag: String? = null,
    description: String? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    horizontalPadding: Dp = 6.dp,
) {
    fun display(si: Double?, u: UnitPrefs): String = si?.let { FieldCodec.format(field, it, u) } ?: ""

    val state = rememberTextFieldState(display(value, units))
    val storedValue by rememberUpdatedState(value)
    val storedVersion by rememberUpdatedState(version)
    val currentUnits by rememberUpdatedState(units)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    // This field's newest write: its sequence number and the value it carried. A field
    // restored with saved text may have a write still in flight from before, so it
    // starts by waiting for a snapshot that includes everything posted so far.
    val initialText = remember { state.text.toString() }
    val restoredTyped = remember {
        (FieldCodec.parse(field, initialText, units) as? ParseResult.Value)?.si
    }
    val restoredDiffers = remember {
        FieldCodec.parse(field, initialText, units) != ParseResult.Invalid &&
            !FieldCodec.sameDisplay(field, restoredTyped, value, units)
    }
    var lastWriteSeq by remember { mutableLongStateOf(if (restoredDiffers) writeSeqNow() else 0L) }
    var lastWritten by remember { mutableStateOf(if (restoredDiffers) restoredTyped else null) }
    // The text the collector below has dealt with. While the field's text is ahead of
    // it, an edit is still waiting to be posted and the stored value must not replace it.
    var processedText by remember { mutableStateOf(initialText) }
    var focused by remember { mutableStateOf(false) }
    // The value the field had when it last gained focus: what an abandoned edit goes back to.
    var valueAtFocus by remember { mutableStateOf(value) }
    var calculatedAtFocus by remember { mutableStateOf(calculated) }
    val currentCalculated by rememberUpdatedState(calculated)
    var writeSeqAtFocus by remember { mutableLongStateOf(0L) }

    /** What the database holds, or will hold once this field's pending write lands. */
    fun expected(): Double? = if (lastWriteSeq > storedVersion) lastWritten else storedValue

    // Text -> database: write every valid edit that differs from the expected value.
    LaunchedEffect(state, field) {
        snapshotFlow { state.text.toString() }.drop(1).collect { text ->
            val parsed = FieldCodec.parse(field, text, currentUnits)
            if (parsed != ParseResult.Invalid) {
                val typed = (parsed as? ParseResult.Value)?.si
                if (!FieldCodec.sameDisplay(field, typed, expected(), currentUnits)) {
                    lastWritten = typed
                    lastWriteSeq = currentOnValueChange(typed)
                }
            }
            processedText = text
        }
    }

    // Database -> text, once the snapshot includes this field's newest write.
    LaunchedEffect(value, version, units, processedText) {
        if (version < lastWriteSeq) return@LaunchedEffect
        val text = state.text.toString()
        if (text != processedText) return@LaunchedEffect // an edit is waiting to be posted
        val parsed = FieldCodec.parse(field, text, units)
        val typedValid = parsed != ParseResult.Invalid
        val typed = (parsed as? ParseResult.Value)?.si
        when {
            typedValid && FieldCodec.sameDisplay(field, typed, value, units) -> Unit
            focused && !typedValid -> Unit // mid-edit, for example "5:" in a duration
            else -> state.setTextAndPlaceCursorAtEnd(display(value, units))
        }
    }

    val colors = MaterialTheme.colorScheme
    val textStyle = LocalTextStyle.current.merge(
        MaterialTheme.typography.bodyLarge.copy(
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            fontStyle = if (calculated) FontStyle.Italic else FontStyle.Normal,
            fontSize = if (fontSize != TextUnit.Unspecified) fontSize else MaterialTheme.typography.bodyLarge.fontSize,
        ),
    )

    BasicTextField(
        state = state,
        enabled = enabled,
        inputTransformation = SetFieldFilter,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = textStyle,
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(
            // Durations and paces are typed as digits on the numeric keypad (130 is
            // 1:30); a colon typed on another keyboard is accepted too.
            keyboardType = when {
                FieldCodec.isClock(field) || field == FieldType.REPS -> KeyboardType.Number
                else -> KeyboardType.Decimal
            },
            imeAction = ImeAction.Next,
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .onFocusChanged { focusState ->
                if (!focused && focusState.isFocused) {
                    valueAtFocus = expected()
                    // Same source as valueAtFocus: while this field's own write is
                    // still on its way, the snapshot's flag is out of date. A pending
                    // typed value is typed; a pending clear ends calculated or empty,
                    // and restoring a clear is right for both.
                    calculatedAtFocus =
                        if (lastWriteSeq > storedVersion) lastWritten == null else currentCalculated
                    writeSeqAtFocus = writeSeqNow()
                }
                if (focused && !focusState.isFocused) {
                    // Leaving the field: normalise valid text. If the text is not a
                    // valid entry, the whole edit is dropped and the value the field
                    // had when it got focus is put back, in the database too. Without
                    // that, a valid first keystroke of an abandoned entry ("6" on the
                    // way to "6:0") would silently replace the old value.
                    val parsed = FieldCodec.parse(field, state.text.toString(), currentUnits)
                    val normalised = when (parsed) {
                        is ParseResult.Value -> display(parsed.si, currentUnits)
                        ParseResult.Empty -> ""
                        ParseResult.Invalid -> {
                            // Put the old value back only if this field wrote during
                            // this focus and its last write is still what is (or is
                            // about to be) stored. If something else has written the
                            // cell since (tick-fill, auto-calculation), that value
                            // stands and is simply shown.
                            val wroteDuringFocus = lastWriteSeq > writeSeqAtFocus
                            val ownWriteStands = lastWriteSeq > storedVersion ||
                                FieldCodec.sameDisplay(field, storedValue, lastWritten, currentUnits)
                            if (wroteDuringFocus && ownWriteStands) {
                                // A value that was calculated when the edit began is
                                // not written back as a typed number: clearing the
                                // cell lets the calculation fill it again.
                                val restore = if (calculatedAtFocus) null else valueAtFocus
                                if (!FieldCodec.sameDisplay(field, restore, expected(), currentUnits)) {
                                    lastWritten = restore
                                    lastWriteSeq = currentOnValueChange(restore)
                                }
                                display(restore, currentUnits)
                            } else {
                                display(expected(), currentUnits)
                            }
                        }
                    }
                    if (normalised != state.text.toString()) state.setTextAndPlaceCursorAtEnd(normalised)
                }
                focused = focusState.isFocused
            }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        decorator = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surface)
                    .padding(horizontal = horizontalPadding, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (state.text.isEmpty() && placeholder != null) {
                    Text(
                        placeholder,
                        style = textStyle.copy(color = colors.onSurfaceVariant.copy(alpha = 0.6f)),
                        maxLines = 1,
                    )
                }
                innerTextField()
            }
        },
    )
}
