package app.setlist.ui.progress

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.setlist.R
import app.setlist.core.FieldType
import app.setlist.core.Metric
import app.setlist.core.UnitPrefs
import app.setlist.core.WeekTotal
import app.setlist.core.formatDurationShort
import app.setlist.data.ExerciseRepository
import app.setlist.data.ProgressRepository
import app.setlist.data.SettingsRepository
import app.setlist.ui.common.EmptyState
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** One row of the exercise list. */
data class ExerciseRowUi(
    val exerciseId: Long,
    val name: String,
    val metric: Metric?,
    val columns: List<FieldType>,
    val trend: List<Double>,
)

data class ProgressUiState(
    val weeks: List<WeekTotal>,
    val exercises: List<ExerciseRowUi>,
    val units: UnitPrefs,
)

class ProgressViewModel(
    progress: ProgressRepository,
    exercises: ExerciseRepository,
    settings: SettingsRepository,
) : ViewModel() {
    /** Null until the first load. Collected only while the screen is visible. */
    val state: StateFlow<ProgressUiState?> = combine(
        progress.weeklyTotals(),
        progress.loggedExercises,
        exercises.exercises,
        settings.unitPrefs,
    ) { weeks, logged, all, units ->
        val columns = all.associate { it.id to it.columns }
        ProgressUiState(
            weeks = weeks,
            exercises = logged.map {
                ExerciseRowUi(it.exerciseId, it.name, it.defaultMetric, columns[it.exerciseId].orEmpty(), it.trend)
            },
            units = units,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(onOpenExercise: (Long) -> Unit = {}) {
    val vm = appViewModel { ProgressViewModel(it.progress, it.exercises, it.settings) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("Progress") }) }) { padding ->
        val s = state
        when {
            s == null -> Unit
            s.exercises.isEmpty() && s.weeks.none { it.workouts > 0 } -> EmptyState(
                iconRes = R.drawable.ic_chart,
                title = "No progress to show yet",
                message = "Finish a workout and your graphs will appear here.",
                modifier = Modifier.padding(padding).testTag(TestTags.PROGRESS_EMPTY),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).testTag(TestTags.PROGRESS_LIST),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "workouts") {
                    ChartCard("Workouts per week") {
                        BarChart(
                            values = s.weeks.map { it.workouts.toDouble() },
                            barLabels = s.weeks.map { formatWeekDate(it.weekStart) },
                            valueLabel = { it.toInt().toString() },
                            description = "Workouts per week for the last ${s.weeks.size} weeks: " +
                                s.weeks.joinToString { it.workouts.toString() },
                            testTag = TestTags.CHART_WORKOUTS,
                        )
                    }
                }
                item(key = "time") {
                    ChartCard("Time per week") {
                        BarChart(
                            values = s.weeks.map { it.totalSeconds.toDouble() },
                            barLabels = s.weeks.map { formatWeekDate(it.weekStart) },
                            valueLabel = { formatDurationShort(it.toLong()) },
                            description = "Workout time per week for the last ${s.weeks.size} weeks: " +
                                s.weeks.joinToString { formatDurationShort(it.totalSeconds) },
                            testTag = TestTags.CHART_TIME,
                        )
                    }
                }
                item(key = "exercises-title") {
                    Text("Exercises", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                }
                if (s.exercises.isEmpty()) {
                    item(key = "no-exercises") {
                        Text(
                            "No exercise has a completed set yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(s.exercises, key = { it.exerciseId }) { row ->
                    ExerciseRow(row, s.units, onClick = { onOpenExercise(row.exerciseId) })
                }
            }
        }
    }
}

@Composable
private fun ChartCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun ExerciseRow(row: ExerciseRowUi, units: UnitPrefs, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .testTag(TestTags.progressRow(row.name))
                .clickable(role = Role.Button, onClick = onClick)
                .semantics(mergeDescendants = true) {}
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val latest = row.trend.lastOrNull()
                if (row.metric != null && latest != null) {
                    Text(
                        "${metricLabel(row.metric, row.columns)}: ${formatMetric(row.metric, latest, row.columns, units)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Sparkline(row.trend)
        }
        HorizontalDivider()
    }
}
