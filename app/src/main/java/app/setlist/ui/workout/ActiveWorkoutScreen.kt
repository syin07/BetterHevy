package app.setlist.ui.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.setlist.R
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.core.formatClock
import app.setlist.data.model.WorkoutDetail
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appContainer
import app.setlist.ui.common.appViewModel
import app.setlist.ui.common.rememberElapsedSeconds

/**
 * The active workout, full-screen above the tabs (PRD 4.1, 4.3).
 *
 * @param onClose leave the screen; the workout keeps running.
 * @param onFinished the workout was finished.
 */
@Composable
fun ActiveWorkoutScreen(onClose: () -> Unit, onAddExercise: () -> Unit, onFinished: () -> Unit) {
    val vm = appViewModel { ActiveWorkoutViewModel(it.workouts, it.writes, it.exercises, it.settings, it.restTimer) }
    val state by vm.state.collectAsStateWithLifecycle()
    val finishPrompt by vm.finishPrompt.collectAsStateWithLifecycle()
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    // Confetti and the haptic tick: only for ticks made while this screen is resumed.
    val bursts = remember { CelebrationBursts() }
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(vm, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.celebrations.collect { event ->
                performCelebrationTick(view)
                Celebrations.testSink?.onHaptic()
                if (animationsEnabled(view.context)) {
                    bursts.start(event.setId)
                    Celebrations.testSink?.onConfetti(event.setId)
                }
            }
        }
    }

    when (val s = state) {
        ActiveWorkoutState.Loading -> Box(Modifier.fillMaxSize())
        ActiveWorkoutState.None -> LaunchedEffect(Unit) { onClose() }
        is ActiveWorkoutState.Active -> CompositionLocalProvider(LocalCelebrationBursts provides bursts) { WorkoutContent(
            detail = s.detail,
            version = s.version,
            units = s.units,
            onMoveExercise = vm::moveExercise,
            onRemoveExercise = vm::removeExercise,
            onDeleteSet = vm::deleteSet,
            onRename = vm::renameWorkout,
            onDiscard = { confirmDiscard = true },
            onClose = onClose,
            onFinish = vm::requestFinish,
            onAddExercise = onAddExercise,
            onAddSet = vm::addSet,
            onSetField = vm::setField,
            onSetDone = vm::setDone,
            onWorkoutNote = vm::setWorkoutNote,
            onExerciseNote = vm::setExerciseNote,
            onEditColumns = vm::setColumns,
        ) }
    }

    when (val prompt = finishPrompt) {
        null -> Unit
        is FinishPrompt.Confirm -> AlertDialog(
            onDismissRequest = vm::dismissFinishPrompt,
            title = { Text("Finish workout?") },
            text = {
                Text(
                    when (prompt.discardedSets) {
                        0 -> "All sets are ticked."
                        1 -> "1 set that is not ticked will be discarded."
                        else -> "${prompt.discardedSets} sets that are not ticked will be discarded."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.confirmFinish(onFinished) },
                    modifier = Modifier.testTag(TestTags.CONFIRM),
                ) { Text("Finish") }
            },
            dismissButton = {
                TextButton(
                    onClick = vm::dismissFinishPrompt,
                    modifier = Modifier.testTag(TestTags.DISMISS),
                ) { Text("Cancel") }
            },
        )
        FinishPrompt.NothingToFinish -> AlertDialog(
            onDismissRequest = vm::dismissFinishPrompt,
            title = { Text("Nothing to finish yet") },
            text = { Text("Tick at least one set before finishing.") },
            confirmButton = {
                TextButton(
                    onClick = vm::dismissFinishPrompt,
                    modifier = Modifier.testTag(TestTags.CONFIRM),
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        vm.dismissFinishPrompt()
                        confirmDiscard = true
                    },
                    modifier = Modifier.testTag(TestTags.FINISH_DISCARD),
                ) { Text("Discard workout") }
            },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard workout?") },
            text = { Text("Everything logged in it will be deleted.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        vm.discardWorkout()
                    },
                    modifier = Modifier.testTag(TestTags.CONFIRM),
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDiscard = false },
                    modifier = Modifier.testTag(TestTags.DISMISS),
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun RenameDialog(currentName: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Workout name") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag(TestTags.RENAME_FIELD),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(text.trim()) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag(TestTags.CONFIRM),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag(TestTags.DISMISS)) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutContent(
    detail: WorkoutDetail,
    version: Long,
    units: UnitPrefs,
    onMoveExercise: (from: Int, to: Int) -> Long,
    onRemoveExercise: (workoutExerciseId: Long) -> Unit,
    onDeleteSet: (setId: Long) -> Unit,
    onRename: (String) -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
    onFinish: () -> Unit,
    onAddExercise: () -> Unit,
    onAddSet: (workoutExerciseId: Long) -> Unit,
    onSetField: (setId: Long, field: FieldType, value: Double?) -> Long,
    onSetDone: (setId: Long, done: Boolean) -> Unit,
    onWorkoutNote: (String) -> Long = { 0L },
    onExerciseNote: (workoutExerciseId: Long, note: String) -> Long = { _, _ -> 0L },
    onEditColumns: (exerciseId: Long, columns: List<FieldType>) -> Unit = { _, _ -> },
) {
    val writes = appContainer().writes
    val elapsed by rememberElapsedSeconds(detail.workout.startedAt)
    val listState = rememberLazyListState()
    val reorder = remember(listState) { CardReorderState(listState, headerItems = 1) }
    val shown = reorder.shown(detail.exercises)
    val storedIds = detail.exercises.map { it.id }
    SideEffect {
        reorder.onSnapshot(version, storedIds)
        reorder.applyPendingPin()
    }
    val shownIds by rememberUpdatedState(shown.map { it.id })
    val moveCard by rememberUpdatedState(onMoveExercise)
    // A card that disappears while it is held (for example removed elsewhere) ends the drag.
    LaunchedEffect(shownIds) {
        reorder.draggedId?.let { if (it !in shownIds) reorder.cancel(it) }
    }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var overflowOpen by rememberSaveable { mutableStateOf(false) }
    if (renaming) {
        RenameDialog(
            currentName = detail.workout.name,
            onSave = {
                renaming = false
                onRename(it)
            },
            onCancel = { renaming = false },
        )
    }

    Scaffold(
        modifier = Modifier.testTag(TestTags.WORKOUT_SCREEN),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.testTag(TestTags.WORKOUT_CLOSE)) {
                        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = "Close workout view")
                    }
                },
                title = {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 48.dp)
                            .heightIn(min = 48.dp)
                            .clickable(onClickLabel = "Rename workout") { renaming = true }
                            .testTag(TestTags.WORKOUT_TITLE),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            detail.workout.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            formatClock(elapsed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag(TestTags.WORKOUT_TIMER),
                        )
                    }
                },
                actions = {
                    Button(
                        onClick = onFinish,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.WORKOUT_FINISH),
                    ) { Text("Finish", maxLines = 1) }
                    Box {
                        IconButton(
                            onClick = { overflowOpen = true },
                            modifier = Modifier.size(48.dp).testTag(TestTags.WORKOUT_OVERFLOW),
                        ) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
                        }
                        DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Discard workout") },
                                onClick = {
                                    overflowOpen = false
                                    onDiscard()
                                },
                                modifier = Modifier.testTag(TestTags.MENU_DISCARD_WORKOUT),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = { RestTimerBar() },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "workout_note") {
                NoteField(
                    stored = detail.workout.note,
                    version = version,
                    placeholder = "Workout note",
                    onChange = onWorkoutNote,
                    writeSeqNow = { writes.posted },
                    testTag = TestTags.WORKOUT_NOTE,
                )
            }
            itemsIndexed(shown, key = { _, exercise -> exercise.id }) { index, exercise ->
                val dragged = reorder.draggedId == exercise.id
                val dragHandle = Modifier.pointerInput(exercise.id) {
                    try {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // Consuming the press keeps the list from also scrolling with the finger.
                            down.consume()
                            if (!reorder.start(exercise.id, shownIds)) {
                                // Another handle owns the drag: this finger does nothing.
                                waitForUpOrCancellation()
                                return@awaitEachGesture
                            }
                            val finished = drag(down.id) { change ->
                                reorder.drag(exercise.id, change.positionChangeIgnoreConsumed().y)
                                change.consume()
                            }
                            if (finished) {
                                reorder.end(exercise.id, shownIds)
                                    ?.let { (from, to) -> reorder.moveQueued(moveCard(from, to)) }
                            } else {
                                reorder.cancel(exercise.id)
                            }
                        }
                    } finally {
                        // The card left the composition mid-gesture: do not leave a drag behind.
                        reorder.cancel(exercise.id)
                    }
                }
                ExerciseCard(
                    exerciseIndex = index,
                    exerciseCount = shown.size,
                    exercise = exercise,
                    dragHandleModifier = dragHandle,
                    modifier = (if (dragged) Modifier.zIndex(1f) else Modifier.animateItem())
                        .graphicsLayer { translationY = reorder.translationOf(exercise.id) },
                    onDeleteSet = onDeleteSet,
                    onMove = { from, to -> onMoveExercise(from, to) },
                    onRemove = { onRemoveExercise(exercise.id) },
                    version = version,
                    units = units,
                    onAddSet = { onAddSet(exercise.id) },
                    onSetField = onSetField,
                    onSetDone = onSetDone,
                    onNote = { onExerciseNote(exercise.id, it) },
                    onEditColumns = { onEditColumns(exercise.exerciseId, it) },
                )
            }
            item(key = "add_exercise") {
                OutlinedButton(
                    onClick = onAddExercise,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(TestTags.ADD_EXERCISE),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("Add exercise", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
