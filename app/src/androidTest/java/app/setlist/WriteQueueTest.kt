package app.setlist

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

@RunWith(AndroidJUnit4::class)
class WriteQueueTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = WriteQueue(scope)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun writesRunOneAtATimeInTheOrderPosted() = runBlocking {
        val log = Collections.synchronizedList(mutableListOf<Int>())
        val seqs = (1..50).map { n ->
            queue.post {
                // Earlier writes take longer; they must still finish first.
                delay((50 - n).toLong() / 10)
                log.add(n)
            }
        }
        queue.drain()
        assertEquals((1..50).toList(), log.toList())
        assertEquals((1L..50L).toList(), seqs)
        assertEquals(51L, queue.posted)
        // Once run (here: drain) returns, completed covers that write.
        assertEquals(51L, queue.completed)
    }

    @Test
    fun aFailedWriteIsKeptUntilSomeoneCollectsItAndDoesNotStopTheQueue() = runBlocking {
        var ranAfter = false
        queue.post { error("disk full") }
        queue.post { ranAfter = true }
        queue.drain()
        assertTrue(ranAfter)
        assertEquals(3L, queue.completed)
        // Nobody was collecting when it failed; it is delivered now, once.
        val failure = withTimeout(5_000) { queue.failures.first() }
        assertEquals("disk full", failure.message)
    }

    @Test
    fun runReturnsTheResultAndRethrowsFailures() = runBlocking {
        assertEquals(42, queue.run { 42 })
        try {
            queue.run<Unit> { error("nope") }
            fail("expected the failure to be rethrown")
        } catch (e: IllegalStateException) {
            assertEquals("nope", e.message)
        }
        // The queue still works afterwards.
        assertEquals("ok", queue.run { "ok" })
    }

    @Test
    fun postWithThenDeliversTheResultOnTheMainThreadWithoutBlockingTheQueue() = runBlocking {
        val delivered = CompletableDeferred<Pair<Int, Boolean>>()
        queue.post(
            write = { 7 },
            then = { delivered.complete(it to (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())) },
        )
        // The queue is free at once, whether or not the callback has run yet.
        assertEquals("next", queue.run { "next" })
        val (value, onMain) = withTimeout(5_000) { delivered.await() }
        assertEquals(7, value)
        assertTrue("then must run on the main thread", onMain)
    }

    @Test
    fun aSnapshotArrivesAfterAWriteThatChangesNothingOrFails() = runBlocking {
        val stored = java.util.concurrent.atomic.AtomicInteger(1)
        // Room would not signal anything for these writes, so `changes` stays quiet
        // after its first emission. One collector runs the whole time, so a snapshot
        // can only come from the "a write finished" trigger.
        val changes = MutableSharedFlow<Unit>(replay = 1).also { it.tryEmit(Unit) }
        val seen = Collections.synchronizedList(mutableListOf<Versioned<Int>>())
        val collector = scope.launch { queue.versioned(changes) { stored.get() }.collect { seen.add(it) } }
        suspend fun awaitVersion(seq: Long): Versioned<Int> = withTimeout(5_000) {
            while (true) {
                synchronized(seen) { seen.lastOrNull { it.version >= seq } }?.let { return@withTimeout it }
                delay(20)
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }
        withTimeout(5_000) { while (seen.isEmpty()) delay(20) }
        assertEquals(Versioned(0L, 1), seen.first())

        val failing = queue.post { error("constraint") }
        assertEquals("a failed write changes nothing", 1, awaitVersion(failing).value)

        val quiet = queue.post { stored.set(2) }
        assertEquals(2, awaitVersion(quiet).value)
        collector.cancel()
    }

    @Test
    fun anErrorThatIsNotAnExceptionDoesNotStopTheQueue() = runBlocking {
        queue.post { throw StackOverflowError("deep") }
        assertEquals("still running", queue.run { "still running" })
        assertTrue(withTimeout(5_000) { queue.failures.first() } is StackOverflowError)
    }

    @Test
    fun aWriteThatCancelsItselfDoesNotStopTheQueue() = runBlocking {
        queue.post { withTimeout(10) { delay(5_000) } } // throws TimeoutCancellationException
        queue.post { throw kotlinx.coroutines.CancellationException("gave up") }
        assertEquals("still running", queue.run { "still running" })
        assertEquals(3L, queue.completed)
    }
}
