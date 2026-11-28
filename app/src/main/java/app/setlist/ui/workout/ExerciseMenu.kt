package app.setlist.ui.workout

import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.setlist.R
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The three-dots menu of an exercise card. Later issues add more entries here. */
@Composable
internal fun ExerciseMenu(
    exerciseId: Long,
    exerciseName: String,
    exerciseIndex: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEditColumns: () -> Unit,
    onRemove: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val rest = appViewModel { RestSettingsViewModel(it.exercises, it.settings, it.writes) }
    val restSettings by rest.settings.collectAsStateWithLifecycle()
    val restSetting = restSettings[exerciseId]
    var restDialog by rememberSaveable { mutableStateOf(false) }
    if (restDialog && restSetting != null) {
        RestTimeDialog(
            setting = restSetting,
            onSave = {
                restDialog = false
                rest.setRestSeconds(exerciseId, it)
            },
            onCancel = { restDialog = false },
        )
    }
    IconButton(
        onClick = { open = true },
        modifier = Modifier.size(48.dp).testTag(TestTags.exerciseMenu(exerciseIndex)),
    ) {
        Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Menu for $exerciseName")
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(
            text = { Text("Move up") },
            enabled = canMoveUp,
            onClick = {
                open = false
                onMoveUp()
            },
            modifier = Modifier.testTag(TestTags.MENU_MOVE_UP),
        )
        DropdownMenuItem(
            text = { Text("Move down") },
            enabled = canMoveDown,
            onClick = {
                open = false
                onMoveDown()
            },
            modifier = Modifier.testTag(TestTags.MENU_MOVE_DOWN),
        )
        DropdownMenuItem(
            text = { Text("Edit columns") },
            onClick = {
                open = false
                onEditColumns()
            },
            modifier = Modifier.testTag(TestTags.MENU_EDIT_COLUMNS),
        )
        DropdownMenuItem(
            text = { Text(if (restSetting == null) "Rest time" else "Rest time: ${restLabel(restSetting.effective)}") },
            enabled = restSetting != null,
            onClick = {
                open = false
                restDialog = true
            },
            modifier = Modifier.testTag(TestTags.MENU_REST_TIME),
        )
        DropdownMenuItem(
            text = { Text("Remove exercise") },
            onClick = {
                open = false
                onRemove()
            },
            modifier = Modifier.testTag(TestTags.MENU_REMOVE_EXERCISE),
        )
    }
}
