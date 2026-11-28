package app.setlist.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.core.effectiveRestSeconds
import app.setlist.core.formatClock
import app.setlist.data.ExerciseRepository
import app.setlist.data.SettingsRepository
import app.setlist.ui.common.TestTags
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * One exercise's rest setting. [own] is its stored value (null = default, 0 = Off);
 * [defaultSeconds] is what "Default" means for it (Off for exercises without Weight and Reps).
 */
data class RestSetting(val own: Int?, val defaultSeconds: Int) {
    val effective: Int get() = own ?: defaultSeconds
}

fun restLabel(seconds: Int): String = if (seconds <= 0) "Off" else formatClock(seconds.toLong())

/** The rest settings of every exercise, and the write that changes one. */
class RestSettingsViewModel(
    private val exercises: ExerciseRepository,
    settings: SettingsRepository,
    private val writes: WriteQueue,
) : ViewModel() {
    val settings: StateFlow<Map<Long, RestSetting>> =
        combine(exercises.exercises, settings.defaultRestSeconds) { list, default ->
            list.associate { e ->
                e.id to RestSetting(e.restSeconds, effectiveRestSeconds(null, e.columns, default))
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** [seconds]: null for Default, 0 for Off. */
    fun setRestSeconds(exerciseId: Long, seconds: Int?) {
        writes.post { exercises.setRestSeconds(exerciseId, seconds) }
    }
}

private const val MIN_SECONDS = 15
private const val MAX_SECONDS = 600
private const val STEP = 15
private const val CHOICE_DEFAULT = 0
private const val CHOICE_OFF = 1
private const val CHOICE_TIME = 2

/** Default, Off, or a time from 0:15 to 10:00 in steps of 15 s (PRD 4.3). */
@Composable
internal fun RestTimeDialog(setting: RestSetting, onSave: (Int?) -> Unit, onCancel: () -> Unit) {
    var choice by rememberSaveable {
        mutableIntStateOf(
            when (setting.own) {
                null -> CHOICE_DEFAULT
                0 -> CHOICE_OFF
                else -> CHOICE_TIME
            },
        )
    }
    var seconds by rememberSaveable {
        val start = setting.own?.takeIf { it > 0 } ?: setting.defaultSeconds.takeIf { it > 0 } ?: 90
        mutableIntStateOf(start.coerceIn(MIN_SECONDS, MAX_SECONDS))
    }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag(TestTags.REST_DIALOG),
        title = { Text("Rest time") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ChoiceRow("Default (${restLabel(setting.defaultSeconds)})", choice == CHOICE_DEFAULT, TestTags.REST_DIALOG_DEFAULT) {
                    choice = CHOICE_DEFAULT
                }
                ChoiceRow("Off", choice == CHOICE_OFF, TestTags.REST_DIALOG_OFF) { choice = CHOICE_OFF }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(choice == CHOICE_TIME, role = Role.RadioButton) { choice = CHOICE_TIME }
                        .testTag(TestTags.REST_DIALOG_TIME),
                ) {
                    RadioButton(selected = choice == CHOICE_TIME, onClick = null)
                    Text(
                        formatClock(seconds.toLong()),
                        modifier = Modifier.weight(1f).padding(start = 12.dp).testTag(TestTags.REST_DIALOG_VALUE),
                    )
                    TextButton(
                        onClick = {
                            choice = CHOICE_TIME
                            seconds = (seconds - STEP).coerceAtLeast(MIN_SECONDS)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).testTag(TestTags.REST_DIALOG_MINUS),
                    ) { Text("−15 s", maxLines = 1) }
                    TextButton(
                        onClick = {
                            choice = CHOICE_TIME
                            seconds = (seconds + STEP).coerceAtMost(MAX_SECONDS)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).testTag(TestTags.REST_DIALOG_PLUS),
                    ) { Text("+15 s", maxLines = 1) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        when (choice) {
                            CHOICE_DEFAULT -> null
                            CHOICE_OFF -> 0
                            else -> seconds
                        },
                    )
                },
                modifier = Modifier.testTag(TestTags.REST_DIALOG_SAVE),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag(TestTags.REST_DIALOG_CANCEL)) { Text("Cancel") }
        },
    )
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, tag: String, onSelect: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .testTag(tag),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}
