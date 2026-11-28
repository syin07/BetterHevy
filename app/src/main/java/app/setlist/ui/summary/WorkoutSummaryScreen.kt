package app.setlist.ui.summary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel

/** The summary shown after a workout is finished (PRD 4.8). [onDone] leaves for Home. */
@Composable
fun WorkoutSummaryScreen(workoutId: Long, onDone: () -> Unit) {
    val vm = appViewModel(key = "summary_$workoutId") {
        WorkoutSummaryViewModel(it.workouts, it.settings, workoutId)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onDone)
    LaunchedEffect(state) {
        if (state is SummaryState.Missing) onDone()
    }

    Scaffold(
        modifier = Modifier.testTag(TestTags.SUMMARY_SCREEN),
        bottomBar = {
            Button(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .heightIn(min = 56.dp)
                    .testTag(TestTags.SUMMARY_DONE),
            ) { Text("Done") }
        },
    ) { padding ->
        val loaded = state as? SummaryState.Loaded
        if (loaded != null) {
            SummaryContent(loaded.data, Modifier.padding(padding))
        }
    }
}

@Composable
private fun SummaryContent(data: SummaryData, modifier: Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Workout complete",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            data.name,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag(TestTags.SUMMARY_NAME),
        )
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StatRow("Duration", data.duration, TestTags.SUMMARY_DURATION)
                StatRow("Sets", data.sets.toString(), TestTags.SUMMARY_SETS)
                data.volume?.let { StatRow("Volume", it, TestTags.SUMMARY_VOLUME) }
                data.distance?.let { StatRow("Distance", it, TestTags.SUMMARY_DISTANCE) }
            }
        }
        if (data.records.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().testTag(TestTags.SUMMARY_RECORDS),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Records (${data.records.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag(TestTags.SUMMARY_RECORD_COUNT),
                )
                data.records.forEachIndexed { i, line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag(TestTags.summaryRecord(i)),
                    )
                }
            }
        }
        data.comparison?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag(TestTags.SUMMARY_COMPARISON),
            )
        }
    }
}

@Composable
private fun StatRow(label: String, value: String, tag: String) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
        )
    }
}
