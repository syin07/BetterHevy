package app.setlist.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.setlist.R
import app.setlist.core.AutoCalc
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.data.model.WorkoutSet
import app.setlist.ui.common.SetFieldInput
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appContainer
import kotlinx.coroutines.delay

// One set of an exercise card: set number, one cell per column, done checkbox.
// Swiping the row from right to left deletes it.

@Composable
internal fun SetRow(
    exerciseIndex: Int,
    setIndex: Int,
    columns: List<FieldType>,
    set: WorkoutSet,
    version: Long,
    units: UnitPrefs,
    style: CellStyle,
    onSetField: (setId: Long, field: FieldType, value: Double?) -> Long,
    onSetDone: (setId: Long, done: Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    // A row can be ticked when it has a value, or a placeholder that ticking would fill in.
    val canTick = columns.any { set.values[it] != null || set.placeholder?.get(it) != null }
    val writes = appContainer().writes
    val dismissState = rememberSwipeToDismissBoxState()
    val currentOnDelete by rememberUpdatedState(onDelete)
    // Only right-to-left is enabled, so EndToStart is the one way to get here.
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            currentOnDelete()
            // If the row is still here after a while (the delete failed), bring it back.
            delay(2_000)
            dismissState.reset()
        }
    }
    // A ticked row is tinted; the tint is light, so text keeps its contrast.
    val card = MaterialTheme.colorScheme.surfaceContainerHighest
    val rowColor = if (set.done) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f).compositeOver(card)
    } else {
        card
    }
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        modifier = Modifier
            .testTag(TestTags.setRow(exerciseIndex, setIndex))
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Delete set") {
                        currentOnDelete()
                        true
                    },
                )
            },
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.error)
                    .padding(end = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = "Delete set ${setIndex + 1}",
                    tint = MaterialTheme.colorScheme.onError,
                )
            }
        },
    ) {
        val burst = LocalCelebrationBursts.current.active[set.id]
        val prName = if (set.done) prName(set.prType, columns) else null
        Box(modifier = Modifier.fillMaxWidth().background(rowColor)) {
        Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        ) {
            Text(
                "${setIndex + 1}",
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(SetNumberWidth),
            )
            columns.forEach { field ->
                // Keyed by field: a cell keeps its own text state when columns are reordered.
                key(field) {
                    // A placeholder that stands for a value calculated last time is not "calculated":
                    // this cell is empty, so it shows the placeholder greyed and upright.
                    val calculated = set.values[field] != null && AutoCalc.isAuto(set.autoMask, field)
                    SetFieldInput(
                        field = field,
                        value = set.values[field],
                        version = version,
                        units = units,
                        onValueChange = { onSetField(set.id, field, it) },
                        writeSeqNow = { writes.posted },
                        placeholder = set.placeholder?.get(field)?.let { FieldCodec.format(field, it, units) },
                        calculated = calculated,
                        fontSize = style.valueSize,
                        horizontalPadding = style.textPadding,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = CellGutter)
                            .semantics { if (calculated) stateDescription = "calculated" },
                        testTag = TestTags.setField(exerciseIndex, setIndex, field.name),
                        description = "${field.label}, set ${setIndex + 1}",
                    )
                }
            }
            // The done checkbox sits on the right edge for one-handed use (PRD 5).
            Checkbox(
                checked = set.done,
                onCheckedChange = { onSetDone(set.id, it) },
                // A row with no values and no placeholders cannot be ticked (PRD 4.3).
                enabled = set.done || canTick,
                modifier = Modifier
                    .size(DoneWidth)
                    .testTag(TestTags.setDone(exerciseIndex, setIndex))
                    .semantics {
                        contentDescription = if (set.done || canTick) {
                            "Set ${setIndex + 1} done"
                        } else {
                            "Set ${setIndex + 1}: enter a value first"
                        }
                    },
            )
        }
        if (prName != null) {
            PrBadge(prName, TestTags.prBadge(exerciseIndex, setIndex), SetNumberWidth)
        }
        }
        if (burst != null) {
            val bursts = LocalCelebrationBursts.current
            ConfettiBurst(
                burst = burst,
                onDone = { bursts.end(set.id, burst) },
                modifier = Modifier.matchParentSize().testTag(TestTags.confetti(exerciseIndex, setIndex)),
            )
        }
        }
    }
}
