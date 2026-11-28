package app.setlist.ui.workout

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.setlist.core.FieldCodec
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs

internal val SetNumberWidth = 28.dp
internal val DoneWidth = 48.dp
internal val CellGutter = 1.dp

/**
 * Text sizes and padding of a card's cells (PRD 5: nothing clipped up to 130% font scale).
 * The card's width, the system font scale and its columns decide which of three tiers is used
 * ([rememberCellStyle]): text does not shrink unless it has to.
 */
internal data class CellStyle(val valueSize: TextUnit, val labelSize: TextUnit, val textPadding: Dp)

/** Largest first. */
private val Tiers = listOf(
    CellStyle(16.sp, 12.sp, 6.dp),
    CellStyle(14.sp, 11.sp, 4.dp),
    CellStyle(12.sp, 10.sp, 2.dp),
)

/** Space kept free beside the widest text of a cell. The tests require 1 dp; this is a little more. */
private const val SLACK_DP = 1.5f

/** The widest value a column realistically holds (tabular digits, so any digits measure the same). */
private fun sampleValue(field: FieldType): String = when (field) {
    FieldType.DURATION -> "8:88:88"
    FieldType.PACE -> "88:88"
    FieldType.WEIGHT -> "888.8"
    FieldType.DISTANCE -> "88.88"
    FieldType.REPS -> "888"
    FieldType.SPEED, FieldType.INCLINE -> "88.8"
    FieldType.RPE -> "8.8"
}

/** The two header lines of [field]: its name, and its unit where it has one. */
internal fun headerLines(field: FieldType, units: UnitPrefs): List<String> = when (field) {
    FieldType.WEIGHT, FieldType.DISTANCE, FieldType.SPEED, FieldType.PACE, FieldType.INCLINE ->
        listOf(field.label, FieldCodec.header(field, units))
    else -> listOf(field.label)
}

private fun TextMeasurer.widthPx(text: String, style: TextStyle): Float {
    val result = measure(text, style, softWrap = false, maxLines = 1)
    return result.getLineRight(0) - result.getLineLeft(0)
}

private fun fits(
    tier: CellStyle,
    columns: List<FieldType>,
    units: UnitPrefs,
    cellDp: Float,
    measurer: TextMeasurer,
    density: Density,
    valueStyle: TextStyle,
    headerStyle: TextStyle,
): Boolean = with(density) {
    val value = valueStyle.copy(fontSize = tier.valueSize)
    val header = headerStyle.copy(fontSize = tier.labelSize)
    columns.all { field ->
        val valueDp = measurer.widthPx(sampleValue(field), value).toDp().value
        val headerDp = headerLines(field, units).maxOf { measurer.widthPx(it, header).toDp().value }
        valueDp + 2 * tier.textPadding.value + SLACK_DP <= cellDp && headerDp + SLACK_DP <= cellDp
    }
}

/**
 * The largest tier whose widest value and header text fit a cell of this card with the slack
 * to spare, measured with the real text styles at the current font scale. [rowWidth] is the
 * width of the header row, including the set number and done cells.
 */
@Composable
internal fun rememberCellStyle(rowWidth: Dp, columns: List<FieldType>, units: UnitPrefs): CellStyle {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val valueStyle = MaterialTheme.typography.bodyLarge
    val headerStyle = MaterialTheme.typography.labelMedium
    return remember(rowWidth, columns, units, measurer, density, valueStyle, headerStyle) {
        val cellDp = (rowWidth - SetNumberWidth - DoneWidth).value / columns.size.coerceAtLeast(1) -
            2 * CellGutter.value
        Tiers.firstOrNull { fits(it, columns, units, cellDp, measurer, density, valueStyle, headerStyle) }
            ?: Tiers.last()
    }
}
