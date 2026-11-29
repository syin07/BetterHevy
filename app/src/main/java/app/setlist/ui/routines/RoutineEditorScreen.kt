package app.setlist.ui.routines

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.setlist.R
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appContainer
import app.setlist.ui.workout.EditColumnsDialog

/**
 * Full-screen editor for a new or existing routine (PRD 4.2).
 *
 * @param routineId the routine to edit, or null for a new one.
 * @param onDone the editor is finished (saved, cancelled or the routine is gone).
 * @param onPickExercise open the exercise picker; the choice comes back through [pickedExercise].
 * @param pickedExercise an exercise id the picker handed back, or null. [onPickedConsumed] is
 *   called once it has been added to the draft.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineEditorScreen(
    routineId: Long?,
    onDone: () -> Unit,
    onPickExercise: () -> Unit,
    pickedExercise: Long? = null,
    onPickedConsumed: () -> Unit = {},
) {
    val container = appContainer()
    val vm: RoutineEditorViewModel = viewModel(
        key = "routine_editor_${routineId ?: "new"}",
        factory = viewModelFactory {
            initializer {
                RoutineEditorViewModel(
                    routineId, container.routines, container.exercises, container.writes, createSavedStateHandle(),
                )
            }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val unitsFlow = remember { container.settings.unitPrefs }
    val unitsState by unitsFlow.collectAsStateWithLifecycle(initialValue = null)
    val units = unitsState
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    // The card whose Edit columns dialog is open, by the exercise row's key.
    var columnsFor by rememberSaveable { mutableStateOf<Long?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.dropMissingExercises() }
    // A pick that arrives before the routine has loaded waits; it is consumed once the editor is ready.
    val isReady = state is EditorState.Ready
    LaunchedEffect(pickedExercise, isReady) {
        if (pickedExercise != null && isReady) {
            vm.addExercise(pickedExercise)
            onPickedConsumed()
        }
    }
    LaunchedEffect(state) {
        if (state is EditorState.Missing) onDone()
    }

    val ready = state as? EditorState.Ready
    // Leaving counts once: the screen still takes taps while it animates away.
    val leave = {
        if (ready?.dirty == true) confirmDiscard = true else onDone()
    }
    BackHandler(onBack = leave)

    Scaffold(
        modifier = Modifier.testTag(TestTags.EDITOR_SCREEN),
        topBar = {
            TopAppBar(
                title = { Text(if (routineId == null) "New routine" else "Edit routine") },
                navigationIcon = {
                    IconButton(onClick = leave, modifier = Modifier.testTag(TestTags.EDITOR_CANCEL)) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "Cancel")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            // Resolves an unfinished entry in a focused cell before the draft is saved.
                            focusManager.clearFocus()
                            vm.save(onDone)
                        },
                        enabled = ready != null && !ready.saving && !ready.columnsPending && ready.draft.name.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.EDITOR_SAVE),
                    ) { Text("Save") }
                },
            )
        },
    ) { padding ->
        if (ready == null) return@Scaffold
        val draft = ready.draft
        // Typed text is held here and mirrored to the view model, so the cursor never jumps.
        var nameText by remember { mutableStateOf(draft.name) }
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize().imePadding(),
            // Cards keep the workout screen's 8 dp side padding (five columns at 130% font need it).
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "name") {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = {
                        nameText = it
                        vm.setName(it)
                    },
                    singleLine = true,
                    label = { Text("Routine name") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag(TestTags.EDITOR_NAME),
                )
            }
            if (ready.error) {
                item(key = "error") {
                    Text(
                        if (draft.name.isBlank()) {
                            "Give the routine a name, then try again."
                        } else {
                            "This routine or one of its exercises no longer exists."
                        },
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 8.dp).testTag(TestTags.EDITOR_ERROR),
                    )
                }
            }
            if (units != null) {
                itemsIndexed(draft.exercises, key = { _, e -> e.key }) { index, exercise ->
                    RoutineExerciseCard(
                        index = index,
                        count = draft.exercises.size,
                        exercise = exercise,
                        version = ready.version,
                        units = units,
                        onSetField = { setKey, field, value -> vm.setField(exercise.key, setKey, field, value) },
                        editSeqNow = { vm.editSeq },
                        onAddSet = { vm.addSet(exercise.key) },
                        onRemoveSet = { vm.removeSet(exercise.key, it) },
                        onMove = { vm.move(exercise.key, it) },
                        onRemove = { vm.remove(exercise.key) },
                        onEditColumns = {
                            // Resolves an unfinished entry in a focused cell into the draft first.
                            focusManager.clearFocus()
                            columnsFor = exercise.key
                        },
                        enabled = !ready.saving,
                        editColumnsEnabled = !ready.columnsPending,
                    )
                }
            }
            item(key = "add") {
                OutlinedButton(
                    onClick = onPickExercise,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 48.dp).testTag(TestTags.EDITOR_ADD_EXERCISE),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    Text("Add exercise", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }

    val columnsExercise = ready?.draft?.exercises?.firstOrNull { it.key == columnsFor }
    if (columnsExercise != null) {
        EditColumnsDialog(
            exerciseName = columnsExercise.name,
            columns = columnsExercise.columns,
            onSave = { columns ->
                vm.setColumns(columnsExercise.key, columns)
                columnsFor = null
            },
            onCancel = { columnsFor = null },
            note = "Applies to this exercise everywhere right away, without waiting for the routine's Save.",
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your changes to this routine have not been saved.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onDone()
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.CONFIRM),
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDiscard = false },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DISMISS),
                ) { Text("Keep editing") }
            },
        )
    }
}
