package app.setlist

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Runs database writes one at a time, in the order they were posted, on a scope that
 * outlives any screen.
 *
 * Why: each keystroke in a set field is written immediately (PRD 2.3). Launching one
 * coroutine per keystroke could let "6" land after "60"; cancelling with the screen
 * could lose the last keystroke. A single consumer avoids both.
 */
class WriteQueue(scope: CoroutineScope) {
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (write in queue) {
                try {
                    write()
                } catch (e: Exception) {
                    // One failed write must not stop the queue. Surface it in debug logs.
                    android.util.Log.e("WriteQueue", "write failed", e)
                }
            }
        }
    }

    /** Queues [write]. Returns at once; the write runs after those posted before it. */
    fun post(write: suspend () -> Unit) {
        queue.trySend(write)
    }

    /** Suspends until every write posted so far has run. Used by tests and by flows that must read their own writes. */
    suspend fun drain() {
        val done = CompletableDeferred<Unit>()
        post { done.complete(Unit) }
        done.await()
    }
}
