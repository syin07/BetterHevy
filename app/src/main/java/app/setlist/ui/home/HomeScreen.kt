package app.setlist.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.setlist.R
import app.setlist.WriteQueue
import app.setlist.core.Clock
import app.setlist.core.formatDurationShort
import app.setlist.core.weeklyStreak
import app.setlist.data.RoutineRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.Routine
import app.setlist.data.model.Workout
import app.setlist.data.model.WorkoutSummary
import app.setlist.platform.rememberNotificationPermissionGate
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class HomeViewModel(
    private val workouts: WorkoutRepository,
    private val routineRepo: RoutineRepository,
    private val writes: WriteQueue,
    private val clock: Clock,
) : ViewModel() {
    val activeWorkout: StateFlow<Workout?> =
        workouts.activeWorkout.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null until the first load. */
    val routines: StateFlow<List<Routine>?> =
        routineRepo.routines.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Consecutive weeks with a finished workout; null until the first load. */
    private val today = MutableStateFlow(currentDate())

    /** Re-reads the date; called when Home resumes so the streak is right after midnight. */
    fun refreshToday() {
        today.value = currentDate()
    }

    private fun currentDate(): LocalDate =
        Instant.ofEpochMilli(clock.nowMillis()).atZone(ZoneId.systemDefault()).toLocalDate()

    val streak: StateFlow<Int?> = combine(workouts.finishedWorkouts, today) { list, todayDate ->
            val zone = ZoneId.systemDefault()
            weeklyStreak(list.map { Instant.ofEpochMilli(it.finishedAt).atZone(zone).toLocalDate() }, todayDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null until loaded; [LastWorkout.None] when there is no finished workout. */
    val lastWorkout: StateFlow<LastWorkout?> = workouts.lastFinishedWorkout
        .map { if (it == null) LastWorkout.None else LastWorkout.Some(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var routineStartPending = false

    /** Starts an empty timed workout (or returns to the active one), then calls [onStarted]. */
    fun startOrResume(onStarted: () -> Unit) {
        // Through the write queue: it cannot be cut short by leaving the screen.
        writes.post(write = { workouts.startWorkout() }, then = { onStarted() })
    }

    /** Starts a workout from a routine, then calls [onStarted]. A second tap before it is done does nothing. */
    fun startFromRoutine(routineId: Long, onStarted: () -> Unit) {
        if (routineStartPending) return
        routineStartPending = true
        writes.post(
            write = {
                try {
                    workouts.startFromRoutine(routineId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Reported to the user; returning null lets `then` reset the pending flag.
                    writes.report(e)
                    null
                }
            },
            then = { id ->
                routineStartPending = false
                if (id != null) onStarted()
            },
        )
    }

    fun duplicate(routineId: Long) {
        writes.post { routineRepo.duplicate(routineId) }
    }

    fun delete(routineId: Long) {
        writes.post { routineRepo.delete(routineId) }
    }
}

sealed interface LastWorkout {
    data object None : LastWorkout
    data class Some(val workout: WorkoutSummary) : LastWorkout
}

private val LastDateFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

internal fun streakText(weeks: Int): String = when (weeks) {
    0 -> "No streak yet"
    1 -> "1 week streak"
    else -> "$weeks week streak"
}

internal fun lastWorkoutText(w: WorkoutSummary): String {
    val date = Instant.ofEpochMilli(w.startedAt).atZone(ZoneId.systemDefault()).format(LastDateFormat)
    val exercises = if (w.exerciseCount == 1) "1 exercise" else "${w.exerciseCount} exercises"
    return "Last: ${w.name} · $date · ${formatDurationShort(w.durationSeconds)} · $exercises"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenWorkout: () -> Unit, onEditRoutine: (routineId: Long?) -> Unit = {}) {
    val vm = appViewModel { HomeViewModel(it.workouts, it.routines, it.writes, it.clock) }
    val active by vm.activeWorkout.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    val streak by vm.streak.collectAsStateWithLifecycle()
    val last by vm.lastWorkout.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshToday() }

    // Which routine's sheet or delete dialog is open (0 = none). Survives recreation.
    var sheetId by rememberSaveable { mutableLongStateOf(0L) }
    var deleteId by rememberSaveable { mutableLongStateOf(0L) }
    // The routine waiting for the notification permission dialog, if the activity is recreated under it.
    var pendingRoutine by rememberSaveable { mutableLongStateOf(0L) }

    val askNotificationPermission = rememberNotificationPermissionGate(
        onResumeAfterRecreation = {
            val id = pendingRoutine
            pendingRoutine = 0L
            if (id != 0L) {
                vm.startFromRoutine(id) {
                    sheetId = 0L
                    onOpenWorkout()
                }
            } else {
                vm.startOrResume(onOpenWorkout)
            }
        },
    )

    Scaffold(topBar = { TopAppBar(title = { Text("Setlist") }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Button(
                onClick = {
                    // Only starting a new workout asks; resuming goes straight in.
                    if (active == null) {
                        askNotificationPermission { vm.startOrResume(onOpenWorkout) }
                    } else {
                        vm.startOrResume(onOpenWorkout)
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag(TestTags.START_WORKOUT),
            ) {
                Text(
                    if (active == null) "Start workout" else "Resume workout",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                streak?.let {
                    Text(
                        streakText(it),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.testTag(TestTags.HOME_STREAK),
                    )
                }
                when (val l = last) {
                    null -> Unit
                    LastWorkout.None -> Text(
                        "No workouts yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(TestTags.HOME_LAST_WORKOUT),
                    )
                    is LastWorkout.Some -> Text(
                        lastWorkoutText(l.workout),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(TestTags.HOME_LAST_WORKOUT),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Routines", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = { onEditRoutine(null) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.ROUTINE_NEW),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    Text("New routine", modifier = Modifier.padding(start = 8.dp))
                }
            }
            val list = routines
            if (list != null && list.isEmpty()) {
                Text(
                    "Save the workouts you repeat as routines.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(TestTags.ROUTINES_HELP),
                )
            }
            list?.forEach { routine ->
                RoutineCard(
                    routine = routine,
                    onOpen = { sheetId = routine.id },
                    onEdit = { onEditRoutine(routine.id) },
                    onDuplicate = { vm.duplicate(routine.id) },
                    onDelete = { deleteId = routine.id },
                )
            }
        }
    }

    val sheetRoutine = routines?.firstOrNull { it.id == sheetId }
    if (sheetRoutine != null) {
        RoutineSheet(
            routine = sheetRoutine,
            workoutActive = active != null,
            onDismiss = { sheetId = 0L },
            onStart = {
                pendingRoutine = sheetRoutine.id
                askNotificationPermission {
                    pendingRoutine = 0L
                    vm.startFromRoutine(sheetRoutine.id) {
                        sheetId = 0L
                        onOpenWorkout()
                    }
                }
            },
        )
    }
    val deleteRoutine = routines?.firstOrNull { it.id == deleteId }
    if (deleteRoutine != null) {
        AlertDialog(
            onDismissRequest = { deleteId = 0L },
            title = { Text("Delete routine?") },
            text = { Text("\"${deleteRoutine.name}\" will be deleted. Workouts you already did are not affected.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteId = 0L
                        vm.delete(deleteRoutine.id)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.CONFIRM),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteId = 0L },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.DISMISS),
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun RoutineCard(
    routine: Routine,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .clickable(onClickLabel = "Open ${routine.name}", onClick = onOpen)
                    .testTag(TestTags.routineCard(routine.name))
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    routine.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (routine.exercises.isEmpty()) "No exercises" else routine.exercises.joinToString(", ") { it.name },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.testTag(TestTags.routineMenu(routine.name)),
                ) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More for ${routine.name}")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        onClick = { menuOpen = false; onEdit() },
                        modifier = Modifier.testTag(TestTags.ROUTINE_MENU_EDIT),
                    )
                    DropdownMenuItem(
                        text = { Text("Duplicate") },
                        onClick = { menuOpen = false; onDuplicate() },
                        modifier = Modifier.testTag(TestTags.ROUTINE_MENU_DUPLICATE),
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        onClick = { menuOpen = false; onDelete() },
                        modifier = Modifier.testTag(TestTags.ROUTINE_MENU_DELETE),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutineSheet(
    routine: Routine,
    workoutActive: Boolean,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(TestTags.ROUTINE_SHEET),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(routine.name, style = MaterialTheme.typography.titleLarge)
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (routine.exercises.isEmpty()) {
                    Text("No exercises yet. Edit the routine to add some.", style = MaterialTheme.typography.bodyMedium)
                }
                routine.exercises.forEach {
                    Text(
                        "${it.name} · ${it.setCount} ${if (it.setCount == 1) "set" else "sets"}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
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
            Button(
                onClick = onStart,
                enabled = !workoutActive,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(TestTags.ROUTINE_START),
            ) { Text("Start", style = MaterialTheme.typography.titleMedium) }
        }
    }
}
