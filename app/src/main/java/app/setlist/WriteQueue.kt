package app.setlist

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/** A value read from the database, with the number of queue writes it is known to include. */
data class Versioned<T>(val version: Long, val value: T)

/**
 * Runs database writes one at a time, in the order they were posted, on a scope that
 * outlives any screen.
 *
 * Why: each keystroke in a set field is written immediately (PRD 2.3). Launching one
 * coroutine per keystroke could let "6" land after "60"; cancelling with the screen
 * could lose the last keystroke. A single consumer avoids both.
 *
 * Every write gets a sequence number (1, 2, 3, ...). [completed] is the number of
 * writes that have finished. A snapshot read after observing `completed == n` includes
 * writes 1..n, which is how a text field tells "the database has not caught up with
 * what I typed" from "something else changed my value" (see SetFieldInput).
 */
class WriteQueue(scope: CoroutineScope) {
    private class Entry(val seq: Long, val write: suspend () -> Unit)

    private val queue = Channel<Entry>(Channel.UNLIMITED)
    private val posted = AtomicLong(0)
    private val finished = AtomicLong(0)
    private val _failures = MutableSharedFlow<Throwable>(extraBufferCapacity = 16)

    /** Writes that threw. The UI shows these; a lost write must never be silent. */
    val failures: SharedFlow<Throwable> = _failures.asSharedFlow()

    /** How many posted writes have finished (successfully or not). */
    val completed: Long get() = finished.get()

    init {
        scope.launch {
            for (entry in queue) {
                try {
                    entry.write()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("WriteQueue", "write ${entry.seq} failed", e)
                    _failures.tryEmit(e)
                } finally {
                    finished.set(entry.seq)
                }
            }
        }
    }

    /**
     * Queues [write] and returns its sequence number at once. The write runs after
     * every write posted before it.
     */
    fun post(write: suspend () -> Unit): Long = synchronized(this) {
        val seq = posted.incrementAndGet()
        queue.trySend(Entry(seq, write))
        seq
    }

    /**
     * Queues [write] and suspends until it has run, returning its result. The write
     * itself is not cancelled if the caller is: it still runs to completion in order.
     * A failure is rethrown to the caller instead of being reported on [failures].
     */
    suspend fun <T> run(write: suspend () -> T): T {
        val result = CompletableDeferred<T>()
        post {
            try {
                result.complete(write())
            } catch (e: CancellationException) {
                result.cancel(e)
                throw e
            } catch (e: Exception) {
                result.completeExceptionally(e)
            }
        }
        return result.await()
    }

    /** Suspends until every write posted so far has run. */
    suspend fun drain() = run { }

    /**
     * Turns "something changed" signals into versioned snapshots: each time [changes]
     * emits, notes how many writes have completed and then calls [read]. The snapshot
     * therefore includes at least the writes up to its version.
     */
    fun <T> versioned(changes: Flow<*>, read: suspend () -> T): Flow<Versioned<T>> =
        changes.conflate().map {
            val version = completed
            Versioned(version, read())
        }
}
