package app.setlist

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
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
        assertEquals(51L, queue.completed) // 50 writes plus the drain itself
    }

    @Test
    fun aFailedWriteIsReportedAndDoesNotStopTheQueue() = runBlocking {
        val failure = async { withTimeout(5_000) { queue.failures.first() } }
        delay(100) // let the collector subscribe
        var ranAfter = false
        queue.post { error("disk full") }
        queue.post { ranAfter = true }
        queue.drain()
        assertEquals("disk full", failure.await().message)
        assertTrue(ranAfter)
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
    fun aVersionedSnapshotIncludesTheWritesItsVersionCounts() = runBlocking {
        var stored = 0
        val changes = MutableSharedFlow<Unit>(replay = 1)
        val seq = queue.post { stored = 7 }
        queue.drain()
        changes.tryEmit(Unit)
        val snapshot = queue.versioned(changes) { stored }.first()
        assertTrue("version ${snapshot.version} should cover write $seq", snapshot.version >= seq)
        assertEquals(7, snapshot.value)
    }
}
