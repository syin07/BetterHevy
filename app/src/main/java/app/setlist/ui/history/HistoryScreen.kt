package app.setlist.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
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
import app.setlist.R
import app.setlist.core.formatDurationShort
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.WorkoutSummary
import app.setlist.ui.common.EmptyState
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class HistoryViewModel(workouts: WorkoutRepository) : ViewModel() {
    /** Null until the first load, then finished workouts, newest first. */
    val workouts: StateFlow<List<WorkoutSummary>?> =
        workouts.finishedWorkouts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

private val DateFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen() {
    val vm = appViewModel { HistoryViewModel(it.workouts) }
    val workouts by vm.workouts.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("History") }) }) { padding ->
        val list = workouts
        when {
            list == null -> Unit
            list.isEmpty() -> EmptyState(
                iconRes = R.drawable.ic_history,
                title = "No workouts yet",
                message = "Finished workouts will show up here.",
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).testTag(TestTags.HISTORY_LIST),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.id }) { workout -> HistoryItem(workout) }
            }
        }
    }
}

@Composable
private fun HistoryItem(workout: WorkoutSummary) {
    val date = Instant.ofEpochMilli(workout.startedAt).atZone(ZoneId.systemDefault()).format(DateFormat)
    val exercises = if (workout.exerciseCount == 1) "1 exercise" else "${workout.exerciseCount} exercises"
    Card(modifier = Modifier.fillMaxWidth().testTag(TestTags.HISTORY_ITEM)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(workout.name, style = MaterialTheme.typography.titleMedium)
            Text(date, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "${formatDurationShort(workout.durationSeconds)} · $exercises",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
