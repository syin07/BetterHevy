package app.setlist.ui.workout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.setlist.R
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.data.model.WorkoutExercise
import app.setlist.ui.common.TestTags

// One exercise of the active workout: title row (drag handle, name, menu), column headers,
// set rows, Add set.

internal val SetNumberWidth = 36.dp
internal val DoneWidth = 48.dp

@Composable
internal fun ExerciseCard(
    exerciseIndex: Int,
    exerciseCount: Int,
    exercise: WorkoutExercise,
    version: Long,
    units: UnitPrefs,
    onAddSet: () -> Unit,
    onSetField: (setId: Long, field: FieldType, value: Double?) -> Long,
    onSetDone: (setId: Long, done: Boolean) -> Unit,
    onDeleteSet: (setId: Long) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: () -> Unit,
    dragHandleModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    val doneSets = exercise.sets.count { it.done }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${exercise.name}?") },
            text = {
                Text("Its $doneSets completed ${if (doneSets == 1) "set" else "sets"} will be deleted.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        onRemove()
                    },
                    modifier = Modifier.testTag(TestTags.CONFIRM),
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmRemove = false },
                    modifier = Modifier.testTag(TestTags.DISMISS),
                ) { Text("Cancel") }
            },
        )
    }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .then(dragHandleModifier)
                        .testTag(TestTags.dragHandle(exerciseIndex)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_drag_handle),
                        contentDescription = "Drag to reorder ${exercise.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag(TestTags.exerciseTitle(exerciseIndex)),
                )
                ExerciseMenu(
                    exerciseName = exercise.name,
                    exerciseIndex = exerciseIndex,
                    canMoveUp = exerciseIndex > 0,
                    canMoveDown = exerciseIndex < exerciseCount - 1,
                    onMoveUp = { onMove(exerciseIndex, exerciseIndex - 1) },
                    onMoveDown = { onMove(exerciseIndex, exerciseIndex + 1) },
                    onRemove = { if (doneSets > 0) confirmRemove = true else onRemove() },
                )
            }
            Column(modifier = Modifier.padding(start = 8.dp)) {
                // Header row: one label per configured column (PRD 4.5).
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HeaderCell("Set", Modifier.width(SetNumberWidth))
                    exercise.columns.forEach { field ->
                        HeaderCell(headerLabel(field, units), Modifier.weight(1f).padding(horizontal = 4.dp))
                    }
                    HeaderCell("Done", Modifier.width(DoneWidth))
                }
                exercise.sets.forEachIndexed { setIndex, set ->
                    // Keyed by id: each row keeps its own text state when a row above it is deleted.
                    key(set.id) {
                        SetRow(
                            exerciseIndex = exerciseIndex,
                            setIndex = setIndex,
                            columns = exercise.columns,
                            set = set,
                            version = version,
                            units = units,
                            onSetField = onSetField,
                            onSetDone = onSetDone,
                            onDelete = { onDeleteSet(set.id) },
                        )
                    }
                }
                TextButton(
                    onClick = onAddSet,
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.addSet(exerciseIndex)),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Add set", modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

private fun headerLabel(field: FieldType, units: UnitPrefs): String = when (field) {
    FieldType.WEIGHT, FieldType.DISTANCE -> "${field.label} (${FieldCodec.header(field, units)})"
    FieldType.SPEED, FieldType.PACE -> FieldCodec.header(field, units)
    else -> field.label
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
