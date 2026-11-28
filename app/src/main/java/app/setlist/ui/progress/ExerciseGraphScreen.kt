package app.setlist.ui.progress

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.setlist.R
import app.setlist.core.Clock
import app.setlist.core.FieldType
import app.setlist.core.Metric
import app.setlist.core.Metrics
import app.setlist.core.RecordType
import app.setlist.core.Records
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import app.setlist.data.ProgressRepository
import app.setlist.data.SettingsRepository
import app.setlist.ui.common.EmptyState
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

enum class GraphRange(val label: String, val days: Int?) {
    ONE_MONTH("1M", 30),
    THREE_MONTHS("3M", 90),
    SIX_MONTHS("6M", 180),
    ONE_YEAR("1Y", 365),
    ALL("All", null),
}

/** The latest workouts' sets of the exercise, for the "Recent sets" list. */
data class RecentWorkoutUi(val workoutId: Long, val startedAt: Long, val sets: List<SetValues>)

data class GraphUiState(
    val name: String,
    val columns: List<FieldType>,
    val units: UnitPrefs,
    /** Metrics.available over all of the exercise's sets; the chips. */
    val metrics: List<Metric>,
    val metric: Metric?,
    val range: GraphRange,
    /** Number of finished workouts that include the exercise. */
    val workoutCount: Int,
    /** The selected metric's value per workout in the selected range, oldest first. */
    val series: List<ChartPoint>,
    /** The selected metric's value in the newest workout, if it has one. */
    val latest: Double?,
    val records: Map<RecordType, Double>,
    val recent: List<RecentWorkoutUi>,
)

/** What the graph screen has: still loading, no such exercise, or the exercise's data. */
sealed interface GraphLoad {
    data object Loading : GraphLoad
    data object Missing : GraphLoad
    data class Ready(val state: GraphUiState) : GraphLoad
}

class ExerciseGraphViewModel(
    exerciseId: Long,
    progress: ProgressRepository,
    settings: SettingsRepository,
    clock: Clock,
) : ViewModel() {
    private val chosenMetric = MutableStateFlow<Metric?>(null)
    private val chosenRange = MutableStateFlow(GraphRange.THREE_MONTHS)

    fun selectMetric(metric: Metric) {
        chosenMetric.value = metric
    }

    fun selectRange(range: GraphRange) {
        chosenRange.value = range
    }

    val state: StateFlow<GraphLoad> = combine(
        progress.exerciseHistory(exerciseId),
        settings.unitPrefs,
        chosenMetric,
        chosenRange,
    ) { history, units, metricChoice, range ->
        history ?: return@combine GraphLoad.Missing
        val allSets = history.points.flatMap { it.sets }
        val metrics = Metrics.available(allSets)
        val metric = metricChoice?.takeIf { it in metrics } ?: metrics.firstOrNull()
        val cutoff = range.days?.let { clock.nowMillis() - it * DAY_MS }
        val all = if (metric == null) {
            emptyList()
        } else {
            history.points.mapNotNull { p -> Metrics.value(metric, p.sets)?.let { ChartPoint(p.startedAt, it) } }
        }
        GraphLoad.Ready(GraphUiState(
            name = history.name,
            columns = history.columns,
            units = units,
            metrics = metrics,
            metric = metric,
            range = range,
            workoutCount = history.points.size,
            series = if (cutoff == null) all else all.filter { it.timeMs >= cutoff },
            latest = metric?.let { m -> history.points.lastOrNull()?.let { Metrics.value(m, it.sets) } },
            records = Records.bests(allSets),
            recent = history.points.takeLast(RECENT_WORKOUTS).reversed()
                .map { RecentWorkoutUi(it.workoutId, it.startedAt, it.sets) },
        ))
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GraphLoad.Loading)

    private companion object {
        const val DAY_MS = 86_400_000L
        const val RECENT_WORKOUTS = 5
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseGraphScreen(exerciseId: Long, onBack: () -> Unit) {
    val vm = appViewModel(key = "graph_$exerciseId") {
        ExerciseGraphViewModel(exerciseId, it.progress, it.settings, it.clock)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val s = (state as? GraphLoad.Ready)?.state

    Scaffold(
        modifier = Modifier.testTag(TestTags.GRAPH_SCREEN),
        topBar = {
            TopAppBar(
                title = { Text(s?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag(TestTags.GRAPH_BACK)) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        when {
            state is GraphLoad.Loading -> Unit
            s == null -> Column(
                Modifier.fillMaxSize().padding(padding).testTag(TestTags.GRAPH_MISSING),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("This exercise no longer exists.", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp)) {
                    Text("Back to Progress")
                }
            }
            s.workoutCount == 0 -> EmptyState(
                iconRes = R.drawable.ic_chart,
                title = "Nothing logged yet",
                message = "Finish a workout with this exercise to see its progress.",
                modifier = Modifier.padding(padding).testTag(TestTags.GRAPH_EMPTY),
            )
            else -> GraphContent(
                s,
                onMetric = vm::selectMetric,
                onRange = vm::selectRange,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun GraphContent(
    s: GraphUiState,
    onMetric: (Metric) -> Unit,
    onRange: (GraphRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metric = s.metric
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (s.workoutCount < 2) {
            SingleValue(s, TestTags.GRAPH_SINGLE, "Log this exercise again to see a trend.", date = null)
        } else if (metric == null) {
            Text(
                "Nothing to chart for this exercise yet.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().testTag(TestTags.GRAPH_NO_METRIC),
            )
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                s.metrics.forEach { m ->
                    FilterChip(
                        selected = m == metric,
                        onClick = { onMetric(m) },
                        label = { Text(metricLabel(m, s.columns), maxLines = 1) },
                        modifier = Modifier.testTag(TestTags.metricChip(m.name)),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GraphRange.entries.forEach { r ->
                    FilterChip(
                        selected = r == s.range,
                        onClick = { onRange(r) },
                        label = { Text(r.label, maxLines = 1) },
                        modifier = Modifier.testTag(TestTags.rangeChip(r.name)),
                    )
                }
            }
            when (s.series.size) {
                0 -> Text(
                    "No workouts in this range.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp).testTag(TestTags.GRAPH_RANGE_EMPTY),
                )
                1 -> SingleValue(
                    s, TestTags.GRAPH_RANGE_SINGLE, "Only one workout in this range.",
                    date = s.series.single().timeMs, value = s.series.single().value,
                )
                else -> LineChart(
                    points = s.series,
                    valueLabel = { formatMetric(metric, it, s.columns, s.units) },
                    dateLabel = { formatLongDate(it) },
                    description = "${metricLabel(metric, s.columns)} for ${s.name}, ${s.series.size} workouts, " +
                        "from ${formatMetric(metric, s.series.first().value, s.columns, s.units)} to " +
                        formatMetric(metric, s.series.last().value, s.columns, s.units),
                )
            }
        }

        if (s.records.isNotEmpty()) {
            SectionTitle("Personal records")
            Column {
                RecordType.entries.filter { it in s.records }.forEach { type ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag(TestTags.recordRow(type.name))
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(recordLabel(type, s.columns), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            formatKind(recordKind(type), s.records.getValue(type), s.columns, s.units),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                    HorizontalDivider()
                }
            }
        }

        SectionTitle("Recent sets")
        Column(Modifier.testTag(TestTags.GRAPH_RECENT), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            s.recent.forEach { w ->
                Column {
                    Text(formatLongDate(w.startedAt), style = MaterialTheme.typography.titleSmall)
                    w.sets.forEach { set ->
                        Text(
                            formatSetLine(set, s.columns, s.units),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** One value, large, with its date when known and a line of explanation. */
@Composable
private fun SingleValue(s: GraphUiState, tag: String, sentence: String, date: Long?, value: Double? = s.latest) {
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val metric = s.metric
        if (metric != null && value != null) {
            Text(metricLabel(metric, s.columns), style = MaterialTheme.typography.titleMedium)
            Text(formatMetric(metric, value, s.columns, s.units), style = MaterialTheme.typography.displaySmall)
            if (date != null) Text(formatLongDate(date), style = MaterialTheme.typography.bodyMedium)
        }
        Text(sentence, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}
