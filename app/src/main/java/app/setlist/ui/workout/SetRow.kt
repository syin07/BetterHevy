package app.setlist.ui.workout

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.data.model.WorkoutSet
import app.setlist.ui.common.SetFieldInput
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appContainer

// One set of an exercise card: set number, one cell per column, done checkbox.

@Composable
internal fun SetRow(
    exerciseIndex: Int,
    setIndex: Int,
    columns: List<FieldType>,
    set: WorkoutSet,
    version: Long,
    units: UnitPrefs,
    onSetField: (setId: Long, field: FieldType, value: Double?) -> Long,
    onSetDone: (setId: Long, done: Boolean) -> Unit,
) {
    val hasAnyValue = columns.any { set.values[it] != null }
    val writes = appContainer().writes
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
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
                SetFieldInput(
                    field = field,
                    value = set.values[field],
                    version = version,
                    units = units,
                    onValueChange = { onSetField(set.id, field, it) },
                    writeSeqNow = { writes.posted },
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    testTag = TestTags.setField(exerciseIndex, setIndex, field.name),
                    description = "${field.label}, set ${setIndex + 1}",
                )
            }
        }
        // The done checkbox sits on the right edge for one-handed use (PRD 5).
        Checkbox(
            checked = set.done,
            onCheckedChange = { onSetDone(set.id, it) },
            // A row with no values cannot be ticked (PRD 4.3). Placeholders arrive in M1.
            enabled = set.done || hasAnyValue,
            modifier = Modifier
                .size(DoneWidth)
                .testTag(TestTags.setDone(exerciseIndex, setIndex))
                .semantics { contentDescription = "Set ${setIndex + 1} done" },
        )
    }
}
