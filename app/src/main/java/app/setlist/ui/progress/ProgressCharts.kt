package app.setlist.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.setlist.ui.common.TestTags
import kotlin.math.abs

/** The plotted values of a chart, oldest first, for tests and accessibility tooling. */
val ChartValues = SemanticsPropertyKey<List<Double>>("ChartValues")
var SemanticsPropertyReceiver.chartValues by ChartValues

/** One point of a [LineChart]. */
data class ChartPoint(val timeMs: Long, val value: Double)

/**
 * Bars for [values] (oldest first). The tallest bar carries its value; [barLabels] are drawn
 * under every third bar, counting back from the newest, so they stay readable.
 */
@Composable
fun BarChart(
    values: List<Double>,
    barLabels: List<String>,
    valueLabel: (Double) -> String,
    description: String,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val bar = MaterialTheme.colorScheme.primary
    val base = MaterialTheme.colorScheme.outlineVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.labelSmall
    Canvas(
        modifier
            .fillMaxWidth()
            .height(180.dp)
            .testTag(testTag)
            .semantics {
                contentDescription = description
                chartValues = values
            },
    ) {
        if (values.isEmpty()) return@Canvas
        val labelH = measurer.measure("0", small).size.height.toFloat()
        val topPad = labelH + 4.dp.toPx()
        val bottomPad = labelH + 8.dp.toPx()
        val plotH = size.height - topPad - bottomPad
        val slot = size.width / values.size
        val barW = slot * 0.6f
        val baseY = topPad + plotH
        val max = values.max()
        drawLine(base, Offset(0f, baseY), Offset(size.width, baseY), strokeWidth = 1.dp.toPx())
        var tallest = -1
        values.forEachIndexed { i, v ->
            if (v > 0.0 && (tallest < 0 || v > values[tallest])) tallest = i
            if (max > 0.0 && v > 0.0) {
                val h = (v / max * plotH).toFloat().coerceAtLeast(2.dp.toPx())
                drawRect(bar, Offset(i * slot + (slot - barW) / 2, baseY - h), Size(barW, h))
            }
        }
        fun label(text: String, centerX: Float, y: Float, style: TextStyle, color: Color) {
            val layout = measurer.measure(text, style.copy(color = color))
            val x = (centerX - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
            drawText(layout, topLeft = Offset(x, y))
        }
        if (tallest >= 0) {
            val h = (values[tallest] / max * plotH).toFloat().coerceAtLeast(2.dp.toPx())
            label(valueLabel(values[tallest]), tallest * slot + slot / 2, baseY - h - labelH - 2.dp.toPx(), small, onSurface)
        }
        barLabels.forEachIndexed { i, text ->
            if ((values.size - 1 - i) % 3 == 0) label(text, i * slot + slot / 2, baseY + 4.dp.toPx(), small, muted)
        }
    }
}

/** A small trend line with no axes. */
@Composable
fun Sparkline(values: List<Double>, modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.primary
    Canvas(
        modifier
            .width(72.dp)
            .height(32.dp)
            .semantics {
                contentDescription = "Trend, ${values.size} workouts"
                chartValues = values
            },
    ) {
        if (values.isEmpty()) return@Canvas
        val pad = 4.dp.toPx()
        val lo = values.min()
        val hi = values.max()
        fun x(i: Int) = if (values.size == 1) size.width / 2 else pad + i * (size.width - 2 * pad) / (values.size - 1)
        fun y(v: Double) =
            if (hi == lo) size.height / 2 else (size.height - pad - ((v - lo) / (hi - lo)) * (size.height - 2 * pad)).toFloat()
        if (values.size > 1) {
            val path = Path()
            values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
            drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawCircle(line, 3.dp.toPx(), Offset(x(values.lastIndex), y(values.last())))
    }
}

/**
 * Points (oldest first) placed by date and joined by a line, with a light grid, value labels,
 * the first and last date, and a selectable point. A tap picks the point nearest to it
 * horizontally, so every point has the full chart height as its touch area. The selected
 * point's date and value are written under the chart.
 */
@Composable
fun LineChart(
    points: List<ChartPoint>,
    valueLabel: (Double) -> String,
    dateLabel: (Long) -> String,
    description: String,
    modifier: Modifier = Modifier,
) {
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface
    val small = MaterialTheme.typography.labelSmall
    // The left gutter is as wide as the widest value label, so labels never meet the line.
    val gutterPx = remember(points, small, density) {
        if (points.isEmpty()) {
            0f
        } else {
            val lo = points.minOf { it.value }
            val hi = points.maxOf { it.value }
            val levels = if (hi == lo) listOf(hi) else listOf(hi, (hi + lo) / 2, lo)
            levels.maxOf { measurer.measure(valueLabel(it), small).size.width } + with(density) { 8.dp.toPx() }
        }
    }
    val labelHPx = remember(small) { measurer.measure("0", small).size.height.toFloat() }
    fun geometry(width: Float, height: Float, d: Density) = with(d) {
        LineGeometry(
            points = points,
            width = width,
            height = height,
            leftInset = gutterPx,
            rightInset = 16.dp.toPx(),
            topInset = labelHPx / 2 + 8.dp.toPx(),
            bottomInset = labelHPx + 16.dp.toPx(),
        )
    }
    Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .testTag(TestTags.CHART_LINE)
                .semantics {
                    contentDescription = description
                    chartValues = points.map { it.value }
                }
                .pointerInput(points, gutterPx) {
                    detectTapGestures { tap ->
                        if (points.isEmpty()) return@detectTapGestures
                        val g = geometry(size.width.toFloat(), size.height.toFloat(), this)
                        selected = points.indices.minByOrNull { abs(g.x(it) - tap.x) }
                    }
                },
        ) {
            if (points.isEmpty()) return@Canvas
            val g = geometry(size.width, size.height, this)
            g.gridValues().forEach { v ->
                val y = g.y(v)
                drawLine(grid, Offset(gutterPx, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                drawText(
                    measurer.measure(valueLabel(v), small.copy(color = muted)),
                    topLeft = Offset(4.dp.toPx(), y - labelHPx / 2),
                )
            }
            val first = measurer.measure(dateLabel(points.first().timeMs), small.copy(color = muted))
            val last = measurer.measure(dateLabel(points.last().timeMs), small.copy(color = muted))
            val dateY = size.height - labelHPx - 2.dp.toPx()
            drawText(first, topLeft = Offset(gutterPx, dateY))
            if (points.size > 1) {
                drawText(last, topLeft = Offset((size.width - last.size.width - 4.dp.toPx()).coerceAtLeast(gutterPx), dateY))
                val path = Path()
                points.forEachIndexed { i, p ->
                    if (i == 0) path.moveTo(g.x(i), g.y(p.value)) else path.lineTo(g.x(i), g.y(p.value))
                }
                drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            selected?.let { s ->
                drawLine(line.copy(alpha = 0.4f), Offset(g.x(s), g.top), Offset(g.x(s), g.bottom), strokeWidth = 1.dp.toPx())
            }
            points.forEachIndexed { i, p ->
                if (i == selected) {
                    drawCircle(surface, 9.dp.toPx(), Offset(g.x(i), g.y(p.value)))
                    drawCircle(line, 7.dp.toPx(), Offset(g.x(i), g.y(p.value)))
                } else {
                    drawCircle(line, 3.5.dp.toPx(), Offset(g.x(i), g.y(p.value)))
                }
            }
        }
        val s = selected?.let { points.getOrNull(it) }
        Text(
            text = if (s == null) "Tap a point to see its date and value." else "${dateLabel(s.timeMs)}: ${valueLabel(s.value)}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (s == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(top = 8.dp)
                .testTag(TestTags.CHART_SELECTED),
        )
    }
}

/** Where points sit inside a chart of the given size, all insets in pixels. Points are placed by date. */
private class LineGeometry(
    private val points: List<ChartPoint>,
    private val width: Float,
    height: Float,
    private val leftInset: Float,
    private val rightInset: Float,
    topInset: Float,
    bottomInset: Float,
) {
    private val t0 = points.first().timeMs
    private val t1 = points.last().timeMs
    private val lo = points.minOf { it.value }
    private val hi = points.maxOf { it.value }
    val top = topInset
    val bottom = (height - bottomInset).coerceAtLeast(top + 1f)

    fun x(i: Int): Float {
        val left = leftInset
        val right = width - rightInset
        return if (t1 == t0) (left + right) / 2 else left + (points[i].timeMs - t0).toFloat() / (t1 - t0) * (right - left)
    }

    fun y(v: Double): Float =
        if (hi == lo) (top + bottom) / 2 else (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()

    /** Highest, middle and lowest value, or just the one value when all are equal. */
    fun gridValues(): List<Double> = if (hi == lo) listOf(hi) else listOf(hi, (hi + lo) / 2, lo)
}
