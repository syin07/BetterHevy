package app.setlist.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val MAX_NOTE_LENGTH = 2_000

/** Further typing is ignored once a note has [MAX_NOTE_LENGTH] characters. */
private val NoteLimit = InputTransformation {
    if (length > MAX_NOTE_LENGTH) revertAllChanges()
}

/**
 * A free-text note (PRD 4.3), saved through [onChange] at every edit (decision 0005).
 *
 * The note is read from the database once: the field is seeded from the first snapshot
 * that includes every write posted when the field was created ([version] at least
 * `writeSeqNow()` then). After that it keeps its own text and never follows [stored], so
 * an older stored note can never replace newer typed text. Until it is seeded the field
 * is read-only. The text and the seeded flag survive the activity being recreated.
 */
@Composable
internal fun NoteField(
    stored: String,
    version: Long,
    placeholder: String,
    onChange: (String) -> Long,
    writeSeqNow: () -> Long,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val needed = remember { writeSeqNow() }
    var seeded by rememberSaveable { mutableStateOf(version >= needed) }
    val state = rememberTextFieldState(if (seeded) stored else "")
    // The text the database holds or is about to hold, as far as this field knows.
    var lastSent by remember { mutableStateOf(state.text.toString()) }
    val currentOnChange by rememberUpdatedState(onChange)

    LaunchedEffect(version, stored, seeded) {
        if (!seeded && version >= needed) {
            lastSent = stored
            state.setTextAndPlaceCursorAtEnd(stored)
            seeded = true
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            if (text != lastSent) {
                lastSent = text
                currentOnChange(text)
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val textStyle = LocalTextStyle.current.merge(
        MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
    )
    BasicTextField(
        state = state,
        readOnly = !seeded,
        inputTransformation = NoteLimit,
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
        textStyle = textStyle,
        cursorBrush = SolidColor(colors.primary),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .semantics { contentDescription = placeholder }
            .testTag(testTag),
        decorator = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (state.text.isEmpty()) {
                    Text(placeholder, style = textStyle.copy(color = colors.onSurfaceVariant.copy(alpha = 0.6f)))
                }
                innerTextField()
            }
        },
    )
}
