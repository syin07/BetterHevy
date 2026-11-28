package app.setlist.ui.workout

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.setlist.core.formatClock
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appContainer
import kotlinx.coroutines.delay

/**
 * The rest countdown at the bottom of the workout screen (PRD 4.3). It shows only while a
 * rest is running. The remaining time comes from the stored end time; while this screen is
 * resumed, the loop below also notices the end and asks the timer to signal it. A rest that
 * is already over when the screen appears is dropped without a signal.
 */
@Composable
internal fun RestTimerBar() {
    val container = appContainer()
    val timer = container.restTimer
    val clock = container.clock
    val rest by timer.state.collectAsStateWithLifecycle(initialValue = null)
    var now by remember { mutableLongStateOf(clock.nowMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(rest) {
        val countdown = rest ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var sawTimeLeft = false
            while (true) {
                now = clock.nowMillis()
                val left = countdown.remainingMillis(now)
                if (left <= 0) {
                    if (sawTimeLeft) timer.elapsedAsync() else timer.discardEndedAsync()
                    break
                }
                sawTimeLeft = true
                delay(left.coerceAtMost(200))
            }
        }
    }

    val countdown = rest ?: return
    if (countdown.remainingMillis(now) <= 0) return
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().testTag(TestTags.REST_BAR),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { countdown.progress(now) },
                modifier = Modifier.fillMaxWidth().height(4.dp).testTag(TestTags.REST_PROGRESS),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            ) {
                Text(
                    formatClock(countdown.remainingSeconds(now)),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).padding(start = 8.dp).testTag(TestTags.REST_TIME),
                )
                RestButton("−15 s", TestTags.REST_MINUS) { timer.adjustAsync(-15) }
                RestButton("+15 s", TestTags.REST_PLUS) { timer.adjustAsync(15) }
                RestButton("Skip", TestTags.REST_SKIP) { timer.skipAsync() }
            }
        }
    }
}

@Composable
private fun RestButton(label: String, tag: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).testTag(tag),
    ) { Text(label, maxLines = 1) }
}
