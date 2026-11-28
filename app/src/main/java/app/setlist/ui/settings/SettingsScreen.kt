package app.setlist.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.setlist.BuildConfig
import app.setlist.R
import app.setlist.ui.common.EmptyState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        EmptyState(
            iconRes = R.drawable.ic_settings,
            title = "Settings",
            message = "Units, rest time, celebrations and backup will live here.\nSetlist ${BuildConfig.VERSION_NAME}",
            modifier = Modifier.padding(padding),
        )
    }
}
