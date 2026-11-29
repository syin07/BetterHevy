package app.setlist.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.setlist.core.AutoCalc
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineExercise
import app.setlist.data.model.RoutineSet
import app.setlist.ui.common.TestTags
import app.setlist.ui.workout.CellGutter
import app.setlist.ui.workout.DoneWidth
import app.setlist.ui.workout.SetNumberWidth
import app.setlist.ui.workout.headerLines
import app.setlist.ui.workout.rememberCellStyle
import kotlinx.coroutines.launch

/** What a workout started from this routine will be pre-filled with, read-only, with Edit and Start pinned below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoutineSheet(
    routine: Routine,
    units: UnitPrefs,
    workoutActive: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onStart: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag(TestTags.ROUTINE_SHEET),
    ) {
        RoutineSheetContent(
            routine = routine,
            units = units,
            workoutActive = workoutActive,
            onEdit = {
                // Slide the sheet away first, then navigate, so it never lingers over the editor.
                // Home keeps its sheet id, so the sheet is back when Home returns.
                if (!leaving) {
                    leaving = true
                    scope.launch { sheetState.hide() }.invokeOnCompletion { onEdit() }
                }
            },
            onStart = onStart,
        )
    }
}

/** The sheet's body: title, the scrolling sets, and the pinned Edit and Start row. */
@Composable
internal fun RoutineSheetContent(
    routine: Routine,
    units: UnitPrefs,
    workoutActive: Boolean,
    onEdit: () -> Unit,
    onStart: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(routine.name, style = MaterialTheme.typography.titleLarge)
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (routine.exercises.isEmpty()) {
                Text(
                    "No exercises yet. Edit the routine to add some.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(TestTags.ROUTINE_SHEET_EMPTY),
                )
            }
            routine.exercises.forEachIndexed { index, exercise ->
                ExerciseBlock(index, exercise, units)
            }
        }
        if (workoutActive) {
            Text(
                "Finish or discard your current workout to start a routine.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(TestTags.ROUTINE_START_NOTE),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = onEdit,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag(TestTags.ROUTINE_EDIT),
            ) { Text("Edit", style = MaterialTheme.typography.titleMedium) }
            Button(
                onClick = onStart,
                enabled = !workoutActive,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag(TestTags.ROUTINE_START),
            ) { Text("Start", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun ExerciseBlock(index: Int, exercise: RoutineExercise, units: UnitPrefs) {
    Column(modifier = Modifier.fillMaxWidth().testTag(TestTags.routineSheetExercise(index))) {
        Text(
            exercise.name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // The sheet table has no Done cell, so its width is given back to the columns.
            val style = rememberCellStyle(maxWidth + DoneWidth, exercise.columns, units)
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HeaderCell("Set", "", style.labelSize, Modifier.width(SetNumberWidth))
                    exercise.columns.forEach { field ->
                        HeaderCell(
                            field.label,
                            headerLines(field, units).getOrElse(1) { "" },
                            style.labelSize,
                            Modifier.weight(1f).padding(horizontal = CellGutter),
                        )
                    }
                }
                exercise.sets.forEachIndexed { setIndex, set ->
                    SetLine(index, setIndex, exercise.columns, set, units, style.valueSize)
                }
            }
        }
    }
}

@Composable
private fun HeaderCell(name: String, unit: String, size: TextUnit, modifier: Modifier) {
    val style = MaterialTheme.typography.labelMedium.copy(fontSize = size)
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = style, maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(unit.ifEmpty { " " }, style = style, maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SetLine(
    exerciseIndex: Int,
    setIndex: Int,
    columns: List<FieldType>,
    set: RoutineSet,
    units: UnitPrefs,
    valueSize: TextUnit,
) {
    val description = setDescription(setIndex, columns, set, units)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .testTag(TestTags.routineSheetSet(exerciseIndex, setIndex))
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        Text(
            "${setIndex + 1}",
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(SetNumberWidth),
        )
        columns.forEach { field ->
            val text = planned(field, set, units)
            val textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = valueSize)
            Text(
                text ?: EMPTY_VALUE,
                style = if (text != null && AutoCalc.isAuto(set.autoMask, field)) {
                    textStyle.copy(fontStyle = FontStyle.Italic)
                } else {
                    textStyle
                },
                color = if (text == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f).padding(horizontal = CellGutter),
            )
        }
    }
}

private const val EMPTY_VALUE = "–"

/** "Set 1: Weight 60 kg, Reps 8", or "Set 2: nothing planned". */
internal fun setDescription(setIndex: Int, columns: List<FieldType>, set: RoutineSet, units: UnitPrefs): String {
    val parts = columns.mapNotNull { field ->
        val text = planned(field, set, units) ?: return@mapNotNull null
        val unit = headerLines(field, units).getOrNull(1)?.let { " $it" }.orEmpty()
        val calculated = if (AutoCalc.isAuto(set.autoMask, field)) " (calculated)" else ""
        "${field.label} $text$unit$calculated"
    }
    return "Set ${setIndex + 1}: " + if (parts.isEmpty()) "nothing planned" else parts.joinToString(", ")
}

/** The formatted planned value of [field], or null when there is none (or it has no display form). */
private fun planned(field: FieldType, set: RoutineSet, units: UnitPrefs): String? =
    set.values[field]?.let { FieldCodec.format(field, it, units) }?.ifEmpty { null }
