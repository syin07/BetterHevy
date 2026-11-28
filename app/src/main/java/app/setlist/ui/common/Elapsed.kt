package app.setlist.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import app.setlist.core.Clock
import kotlinx.coroutines.delay

/**
 * Seconds elapsed since [startedAtMillis], updated every second. It is always
 * computed from the stored start time, so it is right after the app was killed
 * (PRD 4.3).
 */
@Composable
fun rememberElapsedSeconds(startedAtMillis: Long, clock: Clock = Clock.SYSTEM): State<Long> =
    produceState(
        initialValue = elapsedSeconds(startedAtMillis, clock),
        startedAtMillis,
        clock,
    ) {
        while (true) {
            value = elapsedSeconds(startedAtMillis, clock)
            val untilNextSecond = 1000 - ((clock.nowMillis() - startedAtMillis).mod(1000L))
            delay(untilNextSecond.coerceIn(50, 1000))
        }
    }

private fun elapsedSeconds(startedAtMillis: Long, clock: Clock): Long =
    ((clock.nowMillis() - startedAtMillis) / 1000).coerceAtLeast(0)
