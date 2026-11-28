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
import app.setlist.core.formatDurationShort
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.WorkoutDetail
import app.setlist.ui.progress.formatKind
import app.setlist.ui.progress.recordKind
import app.setlist.ui.progress.recordLabel
import app.setlist.ui.progress.formatKind
import app.setlist.ui.progress.recordKind
import app.setlist.ui.progress.recordLabel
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
            recordLine(card.name, type, set.values, card.columns, units)
        }
    }
    return SummaryData(
        name = w.name,
        duration = formatDurationShort(((w.finishedAt ?: w.startedAt) - w.startedAt) / 1000),
        sets = totals.setsCompleted,
        volume = totals.volumeKg.takeIf { it > 0.0 }?.let {
            groupThousands(FieldCodec.format(FieldType.WEIGHT, it, units)) + " " + units.weight.symbol
        },
        distance = totals.distanceM.takeIf { it > 0.0 }?.let {
            groupThousands(FieldCodec.format(FieldType.DISTANCE, it, units)) + " " + units.distance.symbol
        },
        records = records,
        comparison = Comparison.line(totals.volumeKg, totals.distanceM),
    )
}

/** Inserts "," between thousands in the integer part of a formatted number ("12345.5" gives "12,345.5"). */
internal fun groupThousands(text: String): String {
    val dot = text.indexOf('.').let { if (it < 0) text.length else it }
    val int = text.substring(0, dot)
    val digitsStart = if (int.startsWith("-")) 1 else 0
    val digits = int.substring(digitsStart)
    val grouped = digits.reversed().chunked(3).joinToString(",").reversed()
    return int.substring(0, digitsStart) + grouped + text.substring(dot)
}

internal fun recordLine(
    exercise: String,
    type: RecordType,
    values: SetValues,
    columns: List<FieldType>,
    units: UnitPrefs,
): String {
    val label = recordLabel(type, columns).replaceFirstChar { it.lowercase() }
    val v = Records.bests(listOf(values))[type] ?: return "$exercise: $label"
    val text = when (type) {
        RecordType.MOST_REPS -> FieldCodec.format(FieldType.REPS, v, units) + " reps"
        // Weight, distance, speed (as pace for pace exercises) and duration, as the Progress screens show them.
        else -> formatKind(recordKind(type), v, columns, units)
    }
    return "$exercise: $label, $text"
}
