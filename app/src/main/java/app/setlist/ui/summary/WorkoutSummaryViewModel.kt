package app.setlist.ui.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.core.Comparison
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.RecordType
import app.setlist.core.Records
import app.setlist.core.SetValues
import app.setlist.core.TotalsSet
import app.setlist.core.UnitPrefs
import app.setlist.core.WorkoutTotals
import app.setlist.core.formatClock
import app.setlist.core.formatDurationShort
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.WorkoutDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** What the summary shows, already formatted in the user's units. Null rows are left out. */
data class SummaryData(
    val name: String,
    val duration: String,
    val sets: Int,
    val volume: String?,
    val distance: String?,
    val records: List<String>,
    val comparison: String?,
)

sealed interface SummaryState {
    data object Loading : SummaryState
    data object Missing : SummaryState
    data class Loaded(val data: SummaryData) : SummaryState
}

/** Read-only: follows the workout and the unit settings. Writes nothing. */
class WorkoutSummaryViewModel(
    workouts: WorkoutRepository,
    settings: SettingsRepository,
    workoutId: Long,
) : ViewModel() {
    val state: StateFlow<SummaryState> =
        combine(workouts.observeWorkout(workoutId), settings.unitPrefs) { detail, units ->
            if (detail == null) SummaryState.Missing else SummaryState.Loaded(build(detail, units))
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SummaryState.Loading)
}

internal fun build(detail: WorkoutDetail, units: UnitPrefs): SummaryData {
    val w = detail.workout
    val totals = WorkoutTotals.of(
        detail.exercises.flatMap { card ->
            val showsDistance = FieldType.DISTANCE in card.columns
            card.sets.map { TotalsSet(it.done, it.values, showsDistance) }
        },
    )
    val records = detail.exercises.flatMap { card ->
        card.sets.filter { it.done }.mapNotNull { set ->
            val type = set.prType?.let { n -> RecordType.entries.firstOrNull { it.name == n } }
                ?: return@mapNotNull null
            recordLine(card.name, type, set.values, units)
        }
    }
    return SummaryData(
        name = w.name,
        duration = formatDurationShort(((w.finishedAt ?: w.startedAt) - w.startedAt) / 1000),
        sets = totals.setsCompleted,
        volume = totals.volumeKg.takeIf { it > 0.0 }?.let {
            FieldCodec.format(FieldType.WEIGHT, it, units) + " " + units.weight.symbol
        },
        distance = totals.distanceM.takeIf { it > 0.0 }?.let {
            FieldCodec.format(FieldType.DISTANCE, it, units) + " " + units.distance.symbol
        },
        records = records,
        comparison = Comparison.line(totals.volumeKg, totals.distanceM),
    )
}

internal fun recordLine(exercise: String, type: RecordType, values: SetValues, units: UnitPrefs): String {
    val label = type.label.replaceFirstChar { it.lowercase() }
    val v = Records.bests(listOf(values))[type] ?: return "$exercise: $label"
    val text = when (type) {
        RecordType.HEAVIEST_WEIGHT, RecordType.BEST_1RM ->
            FieldCodec.format(FieldType.WEIGHT, v, units) + " " + units.weight.symbol
        RecordType.MOST_REPS -> FieldCodec.format(FieldType.REPS, v, units) + " reps"
        RecordType.LONGEST_DISTANCE ->
            FieldCodec.format(FieldType.DISTANCE, v, units) + " " + units.distance.symbol
        RecordType.BEST_SPEED ->
            FieldCodec.format(FieldType.SPEED, v, units) + " " + FieldCodec.header(FieldType.SPEED, units)
        RecordType.LONGEST_DURATION -> formatClock(Math.round(v))
    }
    return "$exercise: $label, $text"
}
