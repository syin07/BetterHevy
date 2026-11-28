package app.setlist

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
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
 * writes that have finished, whether they succeeded or failed. A snapshot read after
 * observing `completed == n` includes the effect of writes 1..n, which is how a text
 * field tells "the database has not caught up with what I typed" from "the database
 * holds something else" (see SetFieldInput).
 */
class WriteQueue(private val scope: CoroutineScope) {
    private class Entry(
        val seq: Long,
        val write: suspend () -> Any?,
        /** Completed with the result, if a caller is waiting for it. */
        val result: CompletableDeferred<Any?>?,
    )

    private val queue = Channel<Entry>(Channel.UNLIMITED)
    private val postedCount = AtomicLong(0)
    private val completedCount = MutableStateFlow(0L)

    // A channel, not a shared flow: a failure raised while no screen is collecting
    // (seeding at app start, a finish after the screen closed, a broadcast receiver)
    // is kept until one does, and each failure is delivered exactly once.
    private val failureChannel = Channel<Throwable>(Channel.BUFFERED)

    /** Writes that threw. The UI shows these; a lost write must never be silent. */
    val failures: Flow<Throwable> = failureChannel.receiveAsFlow()

    /** How many writes have been posted so far: the sequence number of the newest one. */
    val posted: Long get() = postedCount.get()

    /** How many posted writes have finished (successfully or not). */
    val completed: Long get() = completedCount.value

    /** [completed] as a flow, for code that must react to a write finishing. */
    val completedFlow: StateFlow<Long> = completedCount.asStateFlow()

    init {
        scope.launch {
            for (entry in queue) {
                var failure: Throwable? = null
                var value: Any? = null
                try {
                    value = entry.write()
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) {
                        // The queue itself is being shut down.
                        entry.result?.cancel(e)
                        throw e
                    }
                    // The write cancelled itself (a timeout inside it, for example)
                    // while the queue lives on: that is a failed write, not a reason
                    // to stop running the ones behind it.
                    failure = e
                } catch (e: Throwable) {
                    // Any error at all, not only exceptions: if this loop died, every
                    // later write would be queued and never run.
                    failure = e
                }
                // Count the write before anyone waiting on it resumes, so that
                // "run returned" implies "completed covers it".
                completedCount.value = entry.seq
                when {
                    failure == null -> entry.result?.complete(value)
                    entry.result != null -> entry.result.completeExceptionally(failure)
                    else -> report(failure)
                }
            }
        }
    }

    /** Reports a failed write to the user (through [failures]) and the log. */
    fun report(failure: Throwable) {
        Log.e("WriteQueue", "write failed", failure)
        failureChannel.trySend(failure)
    }

    /**
     * Queues [write] and returns its sequence number at once. The write runs after
     * every write posted before it. A failure is reported on [failures].
     */
    fun post(write: suspend () -> Unit): Long = enqueue(write, null)

    /**
     * Like [post], then calls [then] with the write's result on the main thread. The
     * queue does not wait for [then]. If the write fails, the failure is reported on
     * [failures] and [then] is not called.
     */
    fun <T> post(write: suspend () -> T, then: (T) -> Unit): Long = enqueue(
        {
            val value = write()
            scope.launch(Dispatchers.Main) { then(value) }
        },
        null,
    )

    /**
     * Queues [write] and suspends until it has run, returning its result. The write
     * itself is not cancelled if the caller is: it still runs to completion in order.
     * A failure is rethrown to the caller instead of being reported on [failures].
     */
    suspend fun <T> run(write: suspend () -> T): T {
        val result = CompletableDeferred<Any?>()
        enqueue(write, result)
        @Suppress("UNCHECKED_CAST")
        return result.await() as T
    }

    /** Suspends until every write posted so far has run. */
    suspend fun drain() = run { }

    /**
     * Versioned snapshots of whatever [read] returns. It re-reads when [changes]
     * emits (Room saw a table change) and whenever a queued write finishes. The
     * second trigger matters: a write that fails, or one that changes nothing, makes
     * no table change, yet anyone waiting for "a snapshot that includes my write"
     * still has to get one.
     */
    fun <T> versioned(changes: Flow<*>, read: suspend () -> T): Flow<Versioned<T>> =
        merge(changes, completedFlow.drop(1)).conflate().map {
            val version = completed
            Versioned(version, read())
        }

    private fun enqueue(write: suspend () -> Any?, result: CompletableDeferred<Any?>?): Long =
        synchronized(this) {
            val seq = postedCount.incrementAndGet()
            queue.trySend(Entry(seq, write, result))
            seq
        }
}
