package app.setlist.ui.history

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The finished workouts of one calendar month, newest first. */
data class MonthGroup(val key: String, val label: String, val workouts: List<WorkoutSummary>)

private val MonthLabelFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val RowDateFormat = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH)

/** Groups [list] (newest first) by the month each workout started in, keeping the order. */
fun groupByMonth(list: List<WorkoutSummary>, zone: ZoneId = ZoneId.systemDefault()): List<MonthGroup> {
    val groups = LinkedHashMap<String, Pair<String, MutableList<WorkoutSummary>>>()
    for (w in list) {
        val date = Instant.ofEpochMilli(w.startedAt).atZone(zone)
        val key = "${date.year}-${date.monthValue}"
        groups.getOrPut(key) { date.format(MonthLabelFormat) to mutableListOf() }.second += w
    }
    return groups.map { (key, value) -> MonthGroup(key, value.first, value.second) }
}

class HistoryViewModel(workouts: WorkoutRepository) : ViewModel() {
    /** Null until the first load, then the months, newest first. */
    val months: StateFlow<List<MonthGroup>?> = workouts.finishedWorkouts
        .map { groupByMonth(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(onOpenWorkout: (Long) -> Unit = {}) {
    val vm = appViewModel { HistoryViewModel(it.workouts) }
    val months by vm.months.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("History") }) }) { padding ->
        val list = months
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
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                list.forEach { month ->
                    stickyHeader(key = "month_${month.key}") { MonthHeader(month.label) }
                    items(month.workouts, key = { it.id }) { workout ->
                        HistoryItem(workout, onClick = { onOpenWorkout(workout.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthHeader(label: String) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .semantics { heading() }
                .testTag(TestTags.historyMonth(label)),
        )
    }
}

@Composable
private fun HistoryItem(workout: WorkoutSummary, onClick: () -> Unit) {
    val date = remember(workout.startedAt) {
        Instant.ofEpochMilli(workout.startedAt).atZone(ZoneId.systemDefault()).format(RowDateFormat)
    }
    val exercises = if (workout.exerciseCount == 1) "1 exercise" else "${workout.exerciseCount} exercises"
    val details = buildString {
        append(formatDurationShort(workout.durationSeconds))
        append(" · ").append(exercises)
        if (workout.prCount > 0) {
            append(" · ").append(if (workout.prCount == 1) "1 record" else "${workout.prCount} records")
        }
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clickable(onClick = onClick)
                .testTag(TestTags.HISTORY_ITEM)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(workout.name, style = MaterialTheme.typography.titleMedium)
            Text(date, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(details, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
