package app.setlist.ui.workout

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.setlist.core.FieldType
import app.setlist.ui.common.TestTags
import app.setlist.ui.exercises.ColumnsEditor

/** The card menu's "Edit columns" (PRD 4.5): the shared [ColumnsEditor] with Save and Cancel. */
@Composable
internal fun EditColumnsDialog(
    exerciseName: String,
    columns: List<FieldType>,
    onSave: (List<FieldType>) -> Unit,
    onCancel: () -> Unit,
    /** An optional line of explanation above the columns. */
    note: String? = null,
) {
    // Saved as constant names so the draft survives the activity being recreated.
    var draftNames by rememberSaveable { mutableStateOf(columns.map { it.name }) }
    val draft = draftNames.map { FieldType.valueOf(it) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Columns for $exerciseName") },
        text = { EditColumnsContent(draft, { draftNames = it.map { f -> f.name } }, note) },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }, modifier = Modifier.testTag(TestTags.CONFIRM)) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag(TestTags.DISMISS)) { Text("Cancel") }
        },
    )
}

/** The dialog's scrolling content, apart from its window so a test can measure it at any font scale. */
@Composable
internal fun EditColumnsContent(columns: List<FieldType>, onChange: (List<FieldType>) -> Unit, note: String?) {
    if (note == null) {
        ColumnsEditor(
            columns = columns,
            onChange = onChange,
            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
        )
    } else {
        // The note stays put; only the list scrolls, so the note and the buttons are always visible.
        Column {
            Text(note, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp))
            ColumnsEditor(
                columns = columns,
                onChange = onChange,
                modifier = Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            )
        }
    }
}
