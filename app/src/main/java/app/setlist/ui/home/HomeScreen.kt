package app.setlist.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.Workout
import app.setlist.platform.rememberNotificationPermissionGate
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(
    private val workouts: WorkoutRepository,
    private val writes: WriteQueue,
) : ViewModel() {
    val activeWorkout: StateFlow<Workout?> =
        workouts.activeWorkout.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Starts an empty timed workout (or returns to the active one), then calls [onStarted]. */
    fun startOrResume(onStarted: () -> Unit) {
        // Through the write queue: it cannot be cut short by leaving the screen.
        writes.post(write = { workouts.startWorkout() }, then = { onStarted() })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenWorkout: () -> Unit) {
    val vm = appViewModel { HomeViewModel(it.workouts, it.writes) }
    val active by vm.activeWorkout.collectAsStateWithLifecycle()
    val askNotificationPermission =
        rememberNotificationPermissionGate(onResumeAfterRecreation = { vm.startOrResume(onOpenWorkout) })

    Scaffold(topBar = { TopAppBar(title = { Text("Setlist") }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Routines", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Saved routines will appear here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
