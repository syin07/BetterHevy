package app.setlist.ui.workout

import android.content.Context
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** A tick that left [setId] holding the record named [record] (a `RecordType` name). */
data class CelebrationEvent(val setId: Long, val record: String)

/** Tests count celebrations through this; the real confetti and haptic still happen. */
interface CelebrationSink {
    fun onConfetti(setId: Long)

    fun onHaptic()
}

object Celebrations {
    @Volatile
    var testSink: CelebrationSink? = null
}

/** Which rows are playing a burst right now: set id to a burst number, so a repeat restarts it. */
class CelebrationBursts {
    val active = mutableStateMapOf<Long, Int>()
    private var counter = 0

    fun start(setId: Long) {
        active[setId] = ++counter
    }

    fun end(setId: Long, burst: Int) {
        if (active[setId] == burst) active.remove(setId)
    }
}

internal val LocalCelebrationBursts = staticCompositionLocalOf { CelebrationBursts() }

/** False when the system's animations are switched off (animator duration scale 0). */
internal fun animationsEnabled(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

internal fun performCelebrationTick(view: View) {
    val kind = if (android.os.Build.VERSION.SDK_INT >= 30) {
        HapticFeedbackConstants.CONFIRM
    } else {
        HapticFeedbackConstants.VIRTUAL_KEY
    }
    view.performHapticFeedback(kind)
}

private const val BurstMillis = 1_000
private const val PieceCount = 32

private class Piece(
    val angle: Float,
    val speed: Float,
    val size: Float,
    val spin: Float,
    val colorIndex: Int,
)

/**
 * A short confetti burst from the checkbox side of the row, drawn with Canvas. It has no
 * pointer handling, so touches pass through to the row below.
 */
@Composable
internal fun ConfettiBurst(burst: Int, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val progress = remember(burst) { Animatable(0f) }
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(burst) {
        progress.animateTo(1f, tween(BurstMillis, easing = LinearEasing))
        currentOnDone()
    }
    // A row that leaves composition (scrolled away, deleted) ends its burst: it never replays.
    DisposableEffect(burst) { onDispose { currentOnDone() } }
    val pieces = remember(burst) {
        val random = Random(burst)
        List(PieceCount) {
            Piece(
                // Fan to the left and up from the checkbox.
                angle = (Math.PI * (0.55 + 0.9 * random.nextDouble())).toFloat(),
                speed = 0.5f + random.nextFloat(),
                size = 3f + random.nextFloat() * 3f,
                spin = random.nextFloat() * 720f - 360f,
                colorIndex = it,
            )
        }
    }
    val scheme = MaterialTheme.colorScheme
    val colors = listOf(scheme.primary, scheme.secondary, scheme.tertiary, scheme.error)
    val density = LocalDensity.current
    Canvas(modifier.clipToBounds()) {
        val t = progress.value
        val originX = size.width - with(density) { 24.dp.toPx() }
        val originY = size.height / 2
        val reach = with(density) { 140.dp.toPx() }
        val gravity = with(density) { 90.dp.toPx() }
        val fade = if (t > 0.7f) (1f - t) / 0.3f else 1f
        pieces.forEach { p ->
            val x = originX + cos(p.angle) * p.speed * reach * t
            val y = originY - sin(p.angle) * p.speed * reach * 0.6f * t + gravity * t * t
            val side = with(density) { p.size.dp.toPx() }
            rotate(p.spin * t, pivot = Offset(x, y)) {
                drawRect(
                    color = colors[p.colorIndex % colors.size].copy(alpha = fade),
                    topLeft = Offset(x - side / 2, y - side / 2),
                    size = Size(side, side * 0.6f),
                )
            }
        }
    }
}
