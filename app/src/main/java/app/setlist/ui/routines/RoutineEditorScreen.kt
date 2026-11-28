package app.setlist.ui.routines

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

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
                        onClick = { vm.save(onDone) },
                        enabled = ready != null && !ready.saving && ready.draft.name.isNotBlank(),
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
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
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
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.EDITOR_NAME),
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
                        modifier = Modifier.testTag(TestTags.EDITOR_ERROR),
                    )
                }
            }
            itemsIndexed(draft.exercises) { index, exercise ->
                ExerciseRow(
                    index = index,
                    count = draft.exercises.size,
                    exercise = exercise,
                    onSetCount = { vm.setCount(index, it) },
                    onMove = { vm.move(index, it) },
                    onRemove = { vm.remove(index) },
                )
            }
            item(key = "add") {
                OutlinedButton(
                    onClick = onPickExercise,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(TestTags.EDITOR_ADD_EXERCISE),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    Text("Add exercise", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseRow(
    index: Int,
    count: Int,
    exercise: DraftExercise,
    onSetCount: (Int) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().testTag(TestTags.editorRow(index))) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)) {
            Text(
                exercise.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp),
            )
            FlowRow(
                verticalArrangement = Arrangement.Center,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { onSetCount(exercise.setCount - 1) },
                    enabled = exercise.setCount > MIN_SETS,
                    modifier = Modifier.testTag(TestTags.editorMinus(index)),
                ) {
                    Text("−", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    "${exercise.setCount} ${if (exercise.setCount == 1) "set" else "sets"}",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .widthIn(min = 64.dp)
                        .testTag(TestTags.editorSets(index))
                        .semantics { contentDescription = "${exercise.setCount} sets for ${exercise.name}" },
                )
                IconButton(
                    onClick = { onSetCount(exercise.setCount + 1) },
                    enabled = exercise.setCount < MAX_SETS,
                    modifier = Modifier.testTag(TestTags.editorPlus(index)),
                ) {
                    Text("+", style = MaterialTheme.typography.titleLarge)
                }
                Row {
                    IconButton(
                        onClick = { onMove(-1) },
                        enabled = index > 0,
                        modifier = Modifier.testTag(TestTags.editorUp(index)),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_expand_more),
                            contentDescription = "Move ${exercise.name} up",
                            modifier = Modifier.rotate(180f),
                        )
                    }
                    IconButton(
                        onClick = { onMove(1) },
                        enabled = index < count - 1,
                        modifier = Modifier.testTag(TestTags.editorDown(index)),
                    ) {
                        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = "Move ${exercise.name} down")
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.testTag(TestTags.editorRemove(index))) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = "Remove ${exercise.name}")
                    }
                }
            }
        }
    }
}
