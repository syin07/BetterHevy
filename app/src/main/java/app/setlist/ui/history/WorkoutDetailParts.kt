package app.setlist.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.setlist.R
import app.setlist.core.AutoCalc
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.RecordType
import app.setlist.core.UnitPrefs
import app.setlist.data.model.WorkoutExercise
import app.setlist.data.model.WorkoutSet
import app.setlist.ui.common.SetFieldInput
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appContainer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SetNumberWidth = 40.dp
private val ActionWidth = 48.dp
private const val MAX_NAME_LENGTH = 60

/** One exercise of a finished workout: name, menu, note, column headers, editable set rows, Add set. */
@Composable
internal fun DetailExerciseCard(
    exerciseIndex: Int,
    exercise: WorkoutExercise,
    version: Long,
    units: UnitPrefs,
    onNoteChange: (String) -> Unit,
    onAddSet: () -> Unit,
    onSetField: (setId: Long, field: FieldType, value: Double?, done: Boolean) -> Long,
    onDeleteSet: (setId: Long) -> Unit,
    onRemove: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().testTag(TestTags.detailCard(exerciseIndex))) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                )
                CardMenu(exerciseIndex, onRemove)
            }
            NoteField(
                initial = exercise.note,
                placeholder = "Exercise note",
                onChange = onNoteChange,
                modifier = Modifier.padding(end = 8.dp, bottom = 8.dp).testTag(TestTags.detailExerciseNote(exerciseIndex)),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeaderCell("Set", Modifier.width(SetNumberWidth))
                exercise.columns.forEach { field ->
                    HeaderCell(headerLabel(field, units), Modifier.weight(1f).padding(horizontal = 4.dp))
                }
                Box(Modifier.width(ActionWidth))
            }
            exercise.sets.forEachIndexed { setIndex, set ->
                // Keyed by id: each row keeps its own text state when a row above it is deleted.
                key(set.id) {
                    DetailSetRow(exerciseIndex, setIndex, exercise.columns, set, version, units, onSetField, onDeleteSet)
                }
            }
            TextButton(
                onClick = onAddSet,
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.detailAddSet(exerciseIndex)),
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Add set", modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun CardMenu(exerciseIndex: Int, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag(TestTags.detailExerciseMenu(exerciseIndex))) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Exercise options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Remove exercise") },
                onClick = {
                    open = false
                    onRemove()
                },
                modifier = Modifier.testTag(TestTags.DETAIL_REMOVE_EXERCISE),
            )
        }
    }
}

@Composable
private fun DetailSetRow(
    exerciseIndex: Int,
    setIndex: Int,
    columns: List<FieldType>,
    set: WorkoutSet,
    version: Long,
    units: UnitPrefs,
    onSetField: (setId: Long, field: FieldType, value: Double?, done: Boolean) -> Long,
    onDeleteSet: (setId: Long) -> Unit,
) {
    val writes = appContainer().writes
    val record = set.prType?.let { name -> RecordType.entries.firstOrNull { it.name == name } }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Column(modifier = Modifier.width(SetNumberWidth), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${setIndex + 1}", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            if (record != null) {
                Text(
                    "PR",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .semantics { contentDescription = "Personal record: ${record.label}" }
                        .testTag(TestTags.detailPr(exerciseIndex, setIndex)),
                )
            }
        }
        columns.forEach { field ->
            // Keyed by field: a cell keeps its own text state when columns are reordered.
            key(field) {
                SetFieldInput(
                    field = field,
                    value = set.values[field],
                    version = version,
                    units = units,
                    onValueChange = { onSetField(set.id, field, it, set.done) },
                    writeSeqNow = { writes.posted },
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    calculated = AutoCalc.isAuto(set.autoMask, field),
                    testTag = TestTags.setField(exerciseIndex, setIndex, field.name),
                    description = "${field.label}, set ${setIndex + 1}",
                )
            }
        }
        IconButton(
            onClick = { onDeleteSet(set.id) },
            modifier = Modifier.size(ActionWidth).testTag(TestTags.detailDeleteSet(exerciseIndex, setIndex)),
        ) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete set ${setIndex + 1}")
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

/** A dialog with one text field (at most 60 characters); Save is disabled while it is blank. */
@Composable
internal fun NameDialog(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial.take(MAX_NAME_LENGTH)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_NAME_LENGTH) },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag(TestTags.DETAIL_NAME_FIELD),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DETAIL_NAME_SAVE),
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DISMISS),
            ) { Text("Cancel") }
        },
    )
}

private val DateButtonFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
private val TimeButtonFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

private const val PICK_NONE = 0
private const val PICK_START_DATE = 1
private const val PICK_START_TIME = 2
private const val PICK_END_DATE = 3
private const val PICK_END_TIME = 4

/**
 * Start and end of a workout, each as a date and a time (Material 3 pickers).
 * [onSave] is given the chosen instants and a callback for a refusal message.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditTimesDialog(
    initialStart: Long,
    initialEnd: Long,
    onSave: (start: Long, end: Long, onResult: (TimesResult) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    var start by rememberSaveable { mutableLongStateOf(initialStart) }
    var end by rememberSaveable { mutableLongStateOf(initialEnd) }
    var picking by rememberSaveable { mutableIntStateOf(PICK_NONE) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit times") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text("Start", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { picking = PICK_START_DATE },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(TestTags.DETAIL_TIMES_START_DATE),
                    ) { Text(local(start).format(DateButtonFormat), maxLines = 2) }
                    OutlinedButton(
                        onClick = { picking = PICK_START_TIME },
                        modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DETAIL_TIMES_START_TIME),
                    ) { Text(local(start).format(TimeButtonFormat)) }
                }
                Text("End", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { picking = PICK_END_DATE },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(TestTags.DETAIL_TIMES_END_DATE),
                    ) { Text(local(end).format(DateButtonFormat), maxLines = 2) }
                    OutlinedButton(
                        onClick = { picking = PICK_END_TIME },
                        modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DETAIL_TIMES_END_TIME),
                    ) { Text(local(end).format(TimeButtonFormat)) }
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag(TestTags.DETAIL_TIMES_ERROR),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(start, end) { error = it.message } },
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DETAIL_TIMES_SAVE),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DISMISS),
            ) { Text("Cancel") }
        },
    )

    when (picking) {
        PICK_START_DATE, PICK_END_DATE -> {
            val ms = if (picking == PICK_START_DATE) start else end
            val state = rememberDatePickerState(
                initialSelectedDateMillis = local(ms).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            )
            DatePickerDialog(
                onDismissRequest = { picking = PICK_NONE },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val picked = state.selectedDateMillis
                            if (picked != null) {
                                val date = Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate()
                                val moved = withDate(ms, date, zone)
                                if (picking == PICK_START_DATE) start = moved else end = moved
                                error = null
                            }
                            picking = PICK_NONE
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("OK") }
                },
                dismissButton = {
                    TextButton(onClick = { picking = PICK_NONE }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
                },
            ) { DatePicker(state) }
        }
        PICK_START_TIME, PICK_END_TIME -> {
            val ms = if (picking == PICK_START_TIME) start else end
            val current = local(ms)
            val state = rememberTimePickerState(
                initialHour = current.hour,
                initialMinute = current.minute,
                is24Hour = true,
            )
            AlertDialog(
                onDismissRequest = { picking = PICK_NONE },
                text = { Box(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state) } },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val moved = withTime(ms, LocalTime.of(state.hour, state.minute), zone)
                            if (picking == PICK_START_TIME) start = moved else end = moved
                            error = null
                            picking = PICK_NONE
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("OK") }
                },
                dismissButton = {
                    TextButton(onClick = { picking = PICK_NONE }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
                },
            )
        }
    }
}

/** [ms] moved to [date], keeping its time of day. */
private fun withDate(ms: Long, date: LocalDate, zone: ZoneId): Long =
    Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().atDate(date).atZone(zone).toInstant().toEpochMilli()

/** [ms] moved to [time] on the same day; seconds restart at zero. */
private fun withTime(ms: Long, time: LocalTime, zone: ZoneId): Long =
    time.atDate(Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()).atZone(zone).toInstant().toEpochMilli()
