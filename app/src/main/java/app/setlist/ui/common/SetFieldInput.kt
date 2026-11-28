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
 * The text being typed is the source of truth while the user types. A stored value
 * coming back from the database replaces the text only when it is a real outside
 * change (tick-fill, auto-calculation, unit change), never when it is a late echo of
 * the field's own earlier writes. That is what `sent` tracks: without it, typing "60"
 * quickly could be overwritten by the echo of "6".
 *
 * @param placeholder greyed text shown while empty (the previous workout's value).
 * @param calculated shows the value in italics (auto-calculated, PRD 4.5).
 */
@Composable
fun SetFieldInput(
    field: FieldType,
    value: Double?,
    units: UnitPrefs,
    onValueChange: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    calculated: Boolean = false,
    enabled: Boolean = true,
    testTag: String? = null,
    description: String? = null,
) {
    fun display(si: Double?, u: UnitPrefs): String = si?.let { FieldCodec.format(field, it, u) } ?: ""

    val state = rememberTextFieldState(display(value, units))
    val storedValue by rememberUpdatedState(value)
    val currentUnits by rememberUpdatedState(units)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    // Values written by this field that the database has not yet echoed back.
    val sent = remember { mutableListOf<Double?>() }
    var focused by remember { mutableStateOf(false) }

    // Text -> database: write every valid edit that differs from what is stored
    // (or, while writes are in flight, from the last one sent).
    LaunchedEffect(state, field) {
        snapshotFlow { state.text.toString() }.drop(1).collect { text ->
            val parsed = FieldCodec.parse(field, text, currentUnits)
            if (parsed == ParseResult.Invalid) return@collect
            val typed = (parsed as? ParseResult.Value)?.si
            val baseline = if (sent.isNotEmpty()) sent.last() else storedValue
            if (!FieldCodec.sameDisplay(field, typed, baseline, currentUnits)) {
                sent.add(typed)
                currentOnValueChange(typed)
            }
        }
    }

    // Database -> text: only for outside changes.
    LaunchedEffect(value, units) {
        val parsed = FieldCodec.parse(field, state.text.toString(), units)
        val typedValid = parsed != ParseResult.Invalid
        val typed = (parsed as? ParseResult.Value)?.si
        when {
            typedValid && FieldCodec.sameDisplay(field, typed, value, units) -> sent.clear()
            sent.any { FieldCodec.sameDisplay(field, it, value, units) } -> Unit // late echo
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
            keyboardType = when {
                FieldCodec.isClock(field) -> KeyboardType.Text
                field == FieldType.REPS -> KeyboardType.Number
                else -> KeyboardType.Decimal
            },
            imeAction = ImeAction.Next,
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .onFocusChanged { focusState ->
                if (focused && !focusState.isFocused) {
                    // Leaving the field: drop half-typed input and normalise the text.
                    val parsed = FieldCodec.parse(field, state.text.toString(), currentUnits)
                    val normalised = when (parsed) {
                        is ParseResult.Value -> display(parsed.si, currentUnits)
                        ParseResult.Empty -> ""
                        ParseResult.Invalid -> display(storedValue, currentUnits)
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
                    .padding(horizontal = 6.dp, vertical = 12.dp),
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
