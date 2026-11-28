package app.setlist.ui.progress

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.setlist.R
import app.setlist.ui.common.EmptyState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen() {
    Scaffold(topBar = { TopAppBar(title = { Text("Progress") }) }) { padding ->
        EmptyState(
            iconRes = R.drawable.ic_chart,
            title = "No progress to show yet",
            message = "Graphs of your workouts and exercises will appear here.",
            modifier = Modifier.padding(padding),
        )
    }
}
