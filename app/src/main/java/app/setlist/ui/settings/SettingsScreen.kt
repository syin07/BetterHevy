package app.setlist.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.setlist.BuildConfig
import app.setlist.core.DistanceUnit
import app.setlist.core.WeightUnit
import app.setlist.core.formatClock
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val vm = appViewModel { SettingsViewModel(it, resolver) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    DisposableEffect(vm) {
        SettingsViewModel.current = vm
        onDispose { if (SettingsViewModel.current === vm) SettingsViewModel.current = null }
    }
    // Collected only while started, so a message is not used up while the app is in the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            vm.messages.collect { snackbar.showSnackbar(it) }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? -> if (uri != null) vm.exportTo(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> if (uri != null) vm.onImportPicked(uri) }

    var restDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!state.loaded) {
            // Nothing interactive until the stored values have arrived.
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(
            Modifier
                .padding(padding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag(TestTags.SETTINGS_LIST),
        ) {
            SectionHeader("Units")
            UnitRow(
                title = "Weight unit",
                options = listOf("kg" to TestTags.SETTINGS_WEIGHT_KG, "lb" to TestTags.SETTINGS_WEIGHT_LB),
                selected = if (state.units.weight == WeightUnit.LB) 1 else 0,
                onSelect = { vm.setWeightUnit(if (it == 1) WeightUnit.LB else WeightUnit.KG) },
            )
            UnitRow(
                title = "Distance unit",
                options = listOf("km" to TestTags.SETTINGS_DISTANCE_KM, "mi" to TestTags.SETTINGS_DISTANCE_MI),
                selected = if (state.units.distance == DistanceUnit.MI) 1 else 0,
                onSelect = { vm.setDistanceUnit(if (it == 1) DistanceUnit.MI else DistanceUnit.KM) },
            )

            SectionHeader("Workout")
            ListItem(
                headlineContent = { Text("Default rest time") },
                trailingContent = {
                    Text(
                        formatClock(state.defaultRestSeconds.toLong()),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                modifier = Modifier
                    .heightIn(min = 56.dp)
                    .clickable { restDialog = true }
                    .testTag(TestTags.SETTINGS_REST_ROW),
            )
            SwitchRow(
                title = "Celebrations",
                supporting = "Confetti and a haptic tick when you set a record",
                checked = state.celebrations,
                onChange = vm::setCelebrations,
                tag = TestTags.SETTINGS_CELEBRATIONS,
            )

            SectionHeader("Reminders")
            SwitchRow(
                title = "Skip-day reminder",
                supporting = "A nudge at 20:00 on days without a workout",
                checked = state.skipDay,
                onChange = vm::setSkipDay,
                tag = TestTags.SETTINGS_SKIP_DAY,
            )

            SectionHeader("Backup")
            ActionRow(
                title = "Export backup",
                supporting = "Save everything to a file",
                busy = state.busy,
                enabled = !state.busy,
                tag = TestTags.SETTINGS_EXPORT,
                onClick = { exportLauncher.launch(vm.suggestedFileName()) },
            )
            ActionRow(
                title = "Import backup",
                supporting = if (state.workoutActive) {
                    "Finish or discard your workout before importing a backup."
                } else {
                    "Replace everything with a backup file"
                },
                busy = state.busy,
                enabled = !state.busy && !state.workoutActive,
                tag = TestTags.SETTINGS_IMPORT,
                supportingTag = TestTags.SETTINGS_IMPORT_NOTE,
                onClick = {
                    importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*"))
                },
            )

            SectionHeader("About")
            ListItem(
                headlineContent = { Text("Setlist") },
                supportingContent = { Text("Version ${BuildConfig.VERSION_NAME}") },
                modifier = Modifier.heightIn(min = 56.dp).testTag(TestTags.SETTINGS_VERSION),
            )
        }
    }

    if (restDialog) {
        RestDialog(
            initialSeconds = state.defaultRestSeconds,
            onSave = {
                vm.setDefaultRestSeconds(it)
                restDialog = false
            },
            onCancel = { restDialog = false },
        )
    }

    if (state.pendingImport != null) {
        AlertDialog(
            onDismissRequest = vm::cancelImport,
            title = { Text("Replace all data?") },
            text = {
                Text(
                    "Importing this backup deletes everything currently in Setlist and replaces it " +
                        "with the backup. This cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = vm::confirmImport,
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.SETTINGS_IMPORT_CONFIRM),
                ) { Text("Replace everything") }
            },
            dismissButton = {
                TextButton(
                    onClick = vm::cancelImport,
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.SETTINGS_IMPORT_CANCEL),
                ) { Text("Cancel") }
            },
            modifier = Modifier.testTag(TestTags.SETTINGS_IMPORT_DIALOG),
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun UnitRow(
    title: String,
    options: List<Pair<String, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            options.forEachIndexed { index, (label, tag) ->
                SegmentedButton(
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
                ) { Text(label) }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    supporting: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    tag: String,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(supporting) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .testTag(tag),
    )
}

@Composable
private fun ActionRow(
    title: String,
    supporting: String,
    busy: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
    supportingTag: String? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(supporting, modifier = if (supportingTag != null) Modifier.testTag(supportingTag) else Modifier)
        },
        trailingContent = {
            if (busy) {
                CircularProgressIndicator(Modifier.size(24.dp).testTag(TestTags.SETTINGS_PROGRESS), strokeWidth = 2.dp)
            }
        },
        modifier = Modifier
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(tag),
        colors = androidx.compose.material3.ListItemDefaults.colors(
            headlineColor = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
        ),
    )
}

@Composable
private fun RestDialog(initialSeconds: Int, onSave: (Int) -> Unit, onCancel: () -> Unit) {
    var seconds by rememberSaveable {
        mutableIntStateOf(
            initialSeconds.coerceIn(SettingsViewModel.MIN_REST_SECONDS, SettingsViewModel.MAX_REST_SECONDS),
        )
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Default rest time") },
        text = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        seconds = (seconds - SettingsViewModel.REST_STEP_SECONDS).coerceAtLeast(SettingsViewModel.MIN_REST_SECONDS)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.SETTINGS_REST_MINUS),
                ) { Text("− 15 s") }
                Text(
                    formatClock(seconds.toLong()),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 8.dp).testTag(TestTags.SETTINGS_REST_DIALOG_VALUE),
                )
                OutlinedButton(
                    onClick = {
                        seconds = (seconds + SettingsViewModel.REST_STEP_SECONDS).coerceAtMost(SettingsViewModel.MAX_REST_SECONDS)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.SETTINGS_REST_PLUS),
                ) { Text("+ 15 s") }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(seconds) },
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.SETTINGS_REST_SAVE),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.heightIn(min = 48.dp).testTag(TestTags.SETTINGS_REST_CANCEL),
            ) { Text("Cancel") }
        },
        modifier = Modifier.testTag(TestTags.SETTINGS_REST_DIALOG),
    )
}
