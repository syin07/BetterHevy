package app.setlist.ui.exercises

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.setlist.core.BuiltInExercises
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.ui.common.TestTags

private val ColumnsSaver = listSaver<List<FieldType>, String>(
    save = { list -> list.map { it.name } },
    restore = { names -> names.map { FieldType.valueOf(it) } },
)

private data class Preset(val label: String, val columns: List<FieldType>)

private val Presets = listOf(
    Preset("Strength", BuiltInExercises.STRENGTH),
    Preset("Bodyweight", BuiltInExercises.BODYWEIGHT),
    Preset("Run", BuiltInExercises.RUN),
    Preset("Distance and time", BuiltInExercises.DISTANCE_TIME),
    Preset("Timed hold", BuiltInExercises.TIMED_HOLD),
)

/**
 * Create or edit form: name, category and (for create) the columns.
 *
 * [onSubmit] is called with the entered values and a callback to show a refusal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseFormDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialCategory: Category,
    showColumns: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (name: String, category: Category, columns: List<FieldType>, onError: (NameError) -> Unit) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var category by rememberSaveable { mutableStateOf(initialCategory) }
    var columns by rememberSaveable(stateSaver = ColumnsSaver) { mutableStateOf(BuiltInExercises.STRENGTH) }
    var error by remember { mutableStateOf<NameError?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { e -> { Text(e.message) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.FORM_NAME),
                )
                Text("Category", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Category.entries.forEach { c ->
                        FilterChip(
                            selected = category == c,
                            onClick = { category = c },
                            label = { Text(c.label) },
                            modifier = Modifier.testTag(TestTags.formCategory(c.name)),
                        )
                    }
                }
                if (showColumns) {
                    Text("Start from", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Presets.forEach { p ->
                            AssistChip(
                                onClick = { columns = p.columns },
                                label = { Text(p.label) },
                                modifier = Modifier.testTag(TestTags.preset(p.label)),
                            )
                        }
                    }
                    Text("Columns", style = MaterialTheme.typography.labelLarge)
                    ColumnsEditor(columns = columns, onChange = { columns = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmit(name, category, columns) { error = it } },
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.FORM_SAVE),
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.FORM_CANCEL),
            ) { Text("Cancel") }
        },
    )
}

@Composable
fun DeleteExerciseDialog(name: String, error: String?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete exercise?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Delete $name? This cannot be undone.")
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(TestTags.DELETE_ERROR))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.CONFIRM)) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DISMISS)) {
                Text("Cancel")
            }
        },
    )
}
