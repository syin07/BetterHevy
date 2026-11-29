package app.setlist.ui.routines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.setlist.R
import app.setlist.core.AutoCalc
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.ui.common.SetFieldInput
import app.setlist.ui.common.TestTags
import app.setlist.ui.workout.CellGutter
import app.setlist.ui.workout.DoneWidth
import app.setlist.ui.workout.SetNumberWidth
import app.setlist.ui.workout.headerLines
import app.setlist.ui.workout.rememberCellStyle

/**
 * One exercise of the routine being edited: name with move and remove buttons, then a table
 * like the workout screen's (set number, one cell per column) where the planned values are
 * typed. Where the workout row has its done checkbox, a row here has a remove button.
 *
 * Cells are fed from the draft as `SetFieldInput` expects: [onSetField] applies the edit at
 * once and returns the edit count, [version] is the count the draft includes, and
 * [editSeqNow] reads the newest count.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoutineExerciseCard(
    index: Int,
    count: Int,
    exercise: DraftExercise,
    version: Long,
    units: UnitPrefs,
    onSetField: (setKey: Long, field: FieldType, value: Double?) -> Long,
    editSeqNow: () -> Long,
    onAddSet: () -> Unit,
    onRemoveSet: (setKey: Long) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onEditColumns: () -> Unit,
    modifier: Modifier = Modifier,
    /** False while the routine is being saved: nothing typed then would be stored. */
    enabled: Boolean = true,
    /** False while a column change is being stored: a second dialog would start from old columns. */
    editColumnsEnabled: Boolean = true,
) {
    Card(modifier = modifier.fillMaxWidth().testTag(TestTags.editorRow(index))) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 12.dp, end = 4.dp),
                )
                IconButton(
                    onClick = { onMove(-1) },
                    enabled = enabled && index > 0,
                    modifier = Modifier.size(48.dp).testTag(TestTags.editorUp(index)),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_expand_more),
                        contentDescription = "Move ${exercise.name} up",
                        modifier = Modifier.rotate(180f),
                    )
                }
                IconButton(
                    onClick = { onMove(1) },
                    enabled = enabled && index < count - 1,
                    modifier = Modifier.size(48.dp).testTag(TestTags.editorDown(index)),
                ) {
                    Icon(painterResource(R.drawable.ic_expand_more), contentDescription = "Move ${exercise.name} down")
                }
                IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.size(48.dp).testTag(TestTags.editorRemove(index))) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = "Remove ${exercise.name}")
                }
            }
            BoxWithConstraints {
                val style = rememberCellStyle(maxWidth, exercise.columns, units)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HeaderCell("Set", "", style.labelSize, Modifier.width(SetNumberWidth))
                        exercise.columns.forEach { field ->
                            HeaderCell(
                                field.label,
                                headerLines(field, units).getOrElse(1) { "" },
                                style.labelSize,
                                Modifier.weight(1f).padding(horizontal = CellGutter)
                                    .testTag(TestTags.editorColumnHeader(index, field.name)),
                            )
                        }
                        // No label: "Remove" would not fit 48 dp at large font scales.
                        HeaderCell("", "", style.labelSize, Modifier.width(DoneWidth))
                    }
                    exercise.sets.forEachIndexed { setIndex, set ->
                        // Keyed by the row's own key: removing a row above moves no text.
                        key(set.key) {
                            // What the columns show of the row, as Save stores it.
                            val shown = exercise.view(set)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                    .testTag(TestTags.editorSetRow(index, setIndex)),
                            ) {
                                Text(
                                    "${setIndex + 1}",
                                    style = MaterialTheme.typography.titleSmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.width(SetNumberWidth),
                                )
                                exercise.columns.forEach { field ->
                                    key(field) {
                                        val calculated = shown.values[field] != null && AutoCalc.isAuto(shown.autoMask, field)
                                        SetFieldInput(
                                            field = field,
                                            value = shown.values[field],
                                            enabled = enabled,
                                            version = version,
                                            units = units,
                                            onValueChange = { onSetField(set.key, field, it) },
                                            writeSeqNow = editSeqNow,
                                            calculated = calculated,
                                            fontSize = style.valueSize,
                                            horizontalPadding = style.textPadding,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = CellGutter)
                                                .semantics { if (calculated) stateDescription = "calculated" },
                                            testTag = TestTags.editorSetField(index, setIndex, field.name),
                                            description = "${field.label}, set ${setIndex + 1}",
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onRemoveSet(set.key) },
                                    enabled = enabled && exercise.sets.size > MIN_SETS,
                                    modifier = Modifier.size(DoneWidth)
                                        .testTag(TestTags.editorRemoveSet(index, setIndex)),
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_close),
                                        contentDescription = "Remove set ${setIndex + 1} of ${exercise.name}",
                                    )
                                }
                            }
                        }
                    }
                    // Wraps rather than shrinking the text when both do not fit a row (large fonts).
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        TextButton(
                            onClick = onAddSet,
                            enabled = enabled && exercise.sets.size < MAX_SETS,
                            modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.editorAddSet(index)),
                        ) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Add set", modifier = Modifier.padding(start = 6.dp))
                        }
                        TextButton(
                            onClick = onEditColumns,
                            enabled = enabled && editColumnsEnabled,
                            modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.editorEditColumns(index)),
                        ) { Text("Edit columns") }
                    }
                }
            }
        }
    }
}

/** Two lines, each on one line only (never wrapped or ellipsised, so a clip is detectable). */
@Composable
private fun HeaderCell(name: String, unit: String, size: TextUnit, modifier: Modifier) {
    val style = MaterialTheme.typography.labelMedium.copy(fontSize = size)
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        Text(
            name,
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            unit.ifEmpty { " " },
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}
