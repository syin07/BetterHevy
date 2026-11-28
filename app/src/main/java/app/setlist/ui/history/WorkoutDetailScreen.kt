package app.setlist.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.setlist.R
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.core.formatClock
import app.setlist.core.formatDurationShort
import app.setlist.data.model.WorkoutDetail
import app.setlist.platform.rememberNotificationPermissionGate
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FullDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
private val TimeOfDay = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val DateAndTime = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH)

// Which dialog is open. Kept with rememberSaveable so a rotation does not close it.
private const val DIALOG_NONE = 0
private const val DIALOG_RENAME = 1
private const val DIALOG_TIMES = 2
private const val DIALOG_ROUTINE = 3
private const val DIALOG_DELETE = 4

/**
 * A finished workout in full: every exercise and set, editable in place, with rename,
 * time editing, delete, Save as routine and Repeat workout.
 *
 * @param onBack closes the screen (back arrow, and after the workout is deleted).
 * @param onOpenActiveWorkout opens the workout screen once Repeat workout has started one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutDetailScreen(workoutId: Long, onBack: () -> Unit, onOpenActiveWorkout: () -> Unit) {
    val vm = appViewModel(key = "workout_detail_$workoutId") {
        WorkoutDetailViewModel(workoutId, it.workouts, it.routines, it.settings, it.writes, it.clock)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val units by vm.units.collectAsStateWithLifecycle()
    val workoutActive by vm.workoutActive.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable { mutableIntStateOf(DIALOG_NONE) }
    var removeCardId by rememberSaveable { mutableLongStateOf(0L) }
    var pendingRepeat by rememberSaveable { mutableStateOf(false) }

    val askNotificationPermission = rememberNotificationPermissionGate(
        onResumeAfterRecreation = {
            if (pendingRepeat) {
                pendingRepeat = false
                vm.repeat()
            }
        },
    )
    // The latest callback, also after the activity was recreated while Repeat was starting.
    val openActive by rememberUpdatedState(onOpenActiveWorkout)
    LaunchedEffect(vm) { vm.repeatStarted.collect { openActive() } }

    val ready = state as? DetailState.Ready
    val currentUnits = units

    if (state is DetailState.Gone) {
        LaunchedEffect(Unit) { onBack() }
    }

    Scaffold(
        modifier = Modifier.testTag(TestTags.DETAIL_SCREEN),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag(TestTags.DETAIL_BACK)) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        ready?.detail?.workout?.name ?: "",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    if (ready != null) {
                        DetailMenu(
                            workoutActive = workoutActive,
                            onRename = { dialog = DIALOG_RENAME },
                            onEditTimes = { dialog = DIALOG_TIMES },
                            onSaveAsRoutine = { dialog = DIALOG_ROUTINE },
                            onRepeat = {
                                pendingRepeat = true
                                askNotificationPermission {
                                    pendingRepeat = false
                                    vm.repeat()
                                }
                            },
                            onDelete = { dialog = DIALOG_DELETE },
                        )
                    }
                },
            )
        },
    ) { padding ->
        if (ready == null || currentUnits == null) {
            Box(Modifier.fillMaxSize().padding(padding))
        } else {
            DetailContent(
                detail = ready.detail,
                version = ready.version,
                units = currentUnits,
                vm = vm,
                onRemoveExercise = { removeCardId = it },
                modifier = Modifier.padding(padding),
            )
        }
    }

    val detail = ready?.detail ?: return
    val workout = detail.workout
    when (dialog) {
        DIALOG_RENAME -> NameDialog(
            title = "Rename workout",
            label = "Workout name",
            initial = workout.name,
            confirmLabel = "Save",
            onConfirm = { name ->
                dialog = DIALOG_NONE
                vm.rename(name)
            },
            onDismiss = { dialog = DIALOG_NONE },
        )
        DIALOG_ROUTINE -> NameDialog(
            title = "Save as routine",
            label = "Routine name",
            initial = workout.name,
            confirmLabel = "Save",
            onConfirm = { name ->
                dialog = DIALOG_NONE
                vm.saveAsRoutine(name) { id ->
                    scope.launch {
                        snackbar.showSnackbar(
                            if (id != null) "Routine saved" else "This workout has no exercises to save.",
                        )
                    }
                }
            },
            onDismiss = { dialog = DIALOG_NONE },
        )
        DIALOG_TIMES -> EditTimesDialog(
            initialStart = workout.startedAt,
            initialEnd = workout.finishedAt ?: workout.startedAt,
            onSave = { start, end, onResult ->
                vm.saveTimes(start, end) { result ->
                    if (result == TimesResult.Saved) dialog = DIALOG_NONE
                    onResult(result)
                }
            },
            onDismiss = { dialog = DIALOG_NONE },
        )
        DIALOG_DELETE -> AlertDialog(
            onDismissRequest = { dialog = DIALOG_NONE },
            title = { Text("Delete workout?") },
            text = {
                Text("Delete this workout? Its sets, records and graph points are removed. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        dialog = DIALOG_NONE
                        vm.deleteWorkout()
                    },
                    modifier = Modifier.testTag(TestTags.CONFIRM),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(
                    onClick = { dialog = DIALOG_NONE },
                    modifier = Modifier.testTag(TestTags.DISMISS),
                ) { Text("Cancel") }
            },
        )
    }

    val removeCard = detail.exercises.firstOrNull { it.id == removeCardId }
    if (removeCard != null) {
        AlertDialog(
            onDismissRequest = { removeCardId = 0L },
            title = { Text("Remove exercise?") },
            text = { Text("Remove ${removeCard.name} from this workout?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        removeCardId = 0L
                        vm.removeExercise(removeCard.id)
                    },
                    modifier = Modifier.testTag(TestTags.CONFIRM),
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(
                    onClick = { removeCardId = 0L },
                    modifier = Modifier.testTag(TestTags.DISMISS),
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun DetailMenu(
    workoutActive: Boolean,
    onRename: () -> Unit,
    onEditTimes: () -> Unit,
    onSaveAsRoutine: () -> Unit,
    onRepeat: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag(TestTags.DETAIL_MENU)) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Rename") },
                onClick = { open = false; onRename() },
                modifier = Modifier.testTag(TestTags.DETAIL_MENU_RENAME),
            )
            DropdownMenuItem(
                text = { Text("Edit times") },
                onClick = { open = false; onEditTimes() },
                modifier = Modifier.testTag(TestTags.DETAIL_MENU_TIMES),
            )
            DropdownMenuItem(
                text = { Text("Save as routine") },
                onClick = { open = false; onSaveAsRoutine() },
                modifier = Modifier.testTag(TestTags.DETAIL_MENU_ROUTINE),
            )
            DropdownMenuItem(
                text = {
                    Column {
                        Text("Repeat workout")
                        if (workoutActive) {
                            Text(
                                "Finish your current workout first",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
                enabled = !workoutActive,
                onClick = { open = false; onRepeat() },
                modifier = Modifier.testTag(TestTags.DETAIL_MENU_REPEAT),
            )
            DropdownMenuItem(
                text = { Text("Delete workout") },
                onClick = { open = false; onDelete() },
                modifier = Modifier.testTag(TestTags.DETAIL_MENU_DELETE),
            )
        }
    }
}

@Composable
private fun DetailContent(
    detail: WorkoutDetail,
    version: Long,
    units: UnitPrefs,
    vm: WorkoutDetailViewModel,
    onRemoveExercise: (workoutExerciseId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DetailHeader(detail, units)
        NoteField(
            initial = detail.workout.note,
            placeholder = "Workout note",
            onChange = vm::setWorkoutNote,
            modifier = Modifier.testTag(TestTags.DETAIL_NOTE),
        )
        detail.exercises.forEachIndexed { index, exercise ->
            androidx.compose.runtime.key(exercise.id) {
                DetailExerciseCard(
                    exerciseIndex = index,
                    exercise = exercise,
                    version = version,
                    units = units,
                    onNoteChange = { vm.setExerciseNote(exercise.id, it) },
                    onAddSet = { vm.addSet(exercise.id) },
                    onSetField = { setId, field, value, done -> vm.setField(setId, field, value, done) },
                    onDeleteSet = vm::deleteSet,
                    onRemove = { onRemoveExercise(exercise.id) },
                )
            }
        }
    }
}

@Composable
private fun DetailHeader(detail: WorkoutDetail, units: UnitPrefs) {
    val workout = detail.workout
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(workout.startedAt).atZone(zone)
    val end = workout.finishedAt?.let { Instant.ofEpochMilli(it).atZone(zone) }
    val totals = remember(detail) { WorkoutTotals.of(detail) }
    val seconds = ((workout.finishedAt ?: workout.startedAt) - workout.startedAt) / 1000
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            start.format(FullDate),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag(TestTags.DETAIL_DATE),
        )
        Text(
            "Started ${start.format(TimeOfDay)}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(TestTags.DETAIL_START),
        )
        if (end != null) {
            // The date is added when the workout ended on another day.
            val endText = if (end.toLocalDate() == start.toLocalDate()) end.format(TimeOfDay) else end.format(DateAndTime)
            Text(
                "Ended $endText",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(TestTags.DETAIL_END),
            )
        }
        Text(
            "Duration ${formatDurationShort(seconds)}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(TestTags.DETAIL_DURATION),
        )
        Text(
            if (totals.sets == 1) "1 set" else "${totals.sets} sets",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(TestTags.DETAIL_SETS),
        )
        totals.volumeKg?.let {
            Text(
                "Volume " + FieldCodec.format(FieldType.WEIGHT, it, units) + " " + units.weight.symbol,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(TestTags.DETAIL_VOLUME),
            )
        }
        totals.distanceM?.let {
            Text(
                "Distance " + FieldCodec.format(FieldType.DISTANCE, it, units) + " " + units.distance.symbol,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(TestTags.DETAIL_DISTANCE),
            )
        }
        totals.durationS?.let {
            Text(
                "Time " + formatClock(Math.round(it)),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(TestTags.DETAIL_TIME),
            )
        }
    }
}

/** A multi-line note whose every change is saved at once; it never follows the stored text. */
@Composable
internal fun NoteField(
    initial: String,
    placeholder: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        placeholder = { Text(placeholder) },
        minLines = 1,
        modifier = modifier.fillMaxWidth(),
    )
}
