package app.setlist.ui.workout

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.setlist.R
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.core.formatClock
import app.setlist.data.model.WorkoutDetail
import app.setlist.ui.common.TestTags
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
    val vm = appViewModel { ActiveWorkoutViewModel(it.workouts, it.writes) }
    val state by vm.state.collectAsStateWithLifecycle()
    val finishPrompt by vm.finishPrompt.collectAsStateWithLifecycle()

    BackHandler(onBack = onClose)

    when (val s = state) {
        ActiveWorkoutState.Loading -> Box(Modifier.fillMaxSize())
        ActiveWorkoutState.None -> LaunchedEffect(Unit) { onClose() }
        is ActiveWorkoutState.Active -> WorkoutContent(
            detail = s.detail,
            version = s.version,
            units = UnitPrefs.METRIC,
            onClose = onClose,
            onFinish = vm::requestFinish,
            onAddExercise = onAddExercise,
            onAddSet = vm::addSet,
            onSetField = vm::setField,
            onSetDone = vm::setDone,
        )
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
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutContent(
    detail: WorkoutDetail,
    version: Long,
    units: UnitPrefs,
    onClose: () -> Unit,
    onFinish: () -> Unit,
    onAddExercise: () -> Unit,
    onAddSet: (workoutExerciseId: Long) -> Unit,
    onSetField: (setId: Long, field: FieldType, value: Double?) -> Long,
    onSetDone: (setId: Long, done: Boolean) -> Unit,
) {
    val elapsed by rememberElapsedSeconds(detail.workout.startedAt)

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
                    Column {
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
                        modifier = Modifier.padding(end = 8.dp).heightIn(min = 48.dp).testTag(TestTags.WORKOUT_FINISH),
                    ) { Text("Finish") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(detail.exercises, key = { _, exercise -> exercise.id }) { index, exercise ->
                ExerciseCard(
                    exerciseIndex = index,
                    exercise = exercise,
                    version = version,
                    units = units,
                    onAddSet = { onAddSet(exercise.id) },
                    onSetField = onSetField,
                    onSetDone = onSetDone,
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
