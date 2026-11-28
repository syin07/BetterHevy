package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestTimerTest {
    private val strength = listOf(FieldType.WEIGHT, FieldType.REPS)
    private val running = listOf(FieldType.DISTANCE, FieldType.DURATION)

    @Test
    fun ownSettingWins() {
        assertEquals(60, effectiveRestSeconds(60, strength, 90))
        assertEquals(60, effectiveRestSeconds(60, running, 90))
        assertEquals(0, effectiveRestSeconds(0, strength, 90))
    }

    @Test
    fun exercisesWithoutWeightOrRepsDefaultToOff() {
        assertEquals(0, effectiveRestSeconds(null, running, 90))
        assertEquals(0, effectiveRestSeconds(null, emptyList(), 90))
    }

    @Test
    fun eitherWeightOrRepsKeepsTheDefault() {
        assertEquals(90, effectiveRestSeconds(null, strength, 90))
        assertEquals(120, effectiveRestSeconds(null, listOf(FieldType.REPS), 120))
        assertEquals(45, effectiveRestSeconds(null, listOf(FieldType.WEIGHT, FieldType.DURATION), 45))
    }

    @Test
    fun aDefaultOfZeroIsOff() {
        assertEquals(0, effectiveRestSeconds(null, strength, 0))
    }

    @Test
    fun remainingTimeRoundsUp() {
        val c = RestCountdown.start(90, 1_000)
        assertEquals(90, c.remainingSeconds(1_000))
        assertEquals(90, c.remainingSeconds(1_001))
        assertEquals(89, c.remainingSeconds(2_000))
        assertEquals(1, c.remainingSeconds(90_999))
        assertEquals(0, c.remainingSeconds(91_000))
        assertEquals(0, c.remainingSeconds(500_000))
        assertFalse(c.isOver(90_999))
        assertTrue(c.isOver(91_000))
    }

    @Test
    fun progressGoesFromOneToZero() {
        val c = RestCountdown.start(60, 0)
        assertEquals(1f, c.progress(0), 0f)
        assertEquals(0.5f, c.progress(30_000), 0.001f)
        assertEquals(0f, c.progress(70_000), 0f)
    }

    @Test
    fun plusFifteenAddsAndGrowsTheTotal() {
        val c = RestCountdown.start(90, 0).adjusted(15, 30_000)!!
        assertEquals(105_000, c.endsAtMillis)
        assertEquals(105, c.totalSeconds)
        assertEquals(75, c.remainingSeconds(30_000))
    }

    @Test
    fun minusFifteenSubtracts() {
        val c = RestCountdown.start(90, 0).adjusted(-15, 30_000)!!
        assertEquals(75_000, c.endsAtMillis)
        assertEquals(75, c.totalSeconds)
    }

    @Test
    fun minusFifteenAtOrBelowFifteenSecondsEndsTheRest() {
        val c = RestCountdown.start(90, 0)
        assertNull(c.adjusted(-15, 75_000))
        assertNull(c.adjusted(-15, 80_000))
        assertNull(c.adjusted(-15, 95_000)) // already over
        assertEquals(1, c.adjusted(-15, 74_001)!!.remainingSeconds(74_001))
    }

    @Test
    fun plusFifteenIsCappedBelowAnHour() {
        var c = RestCountdown.start(3_590, 0)
        c = c.adjusted(15, 0)!!
        assertEquals(RestCountdown.MAX_SECONDS.toLong(), c.remainingSeconds(0))
        assertTrue(RestCountdown.MAX_SECONDS < 3600)
        assertTrue(c.totalSeconds >= RestCountdown.MAX_SECONDS)
        val again = c.adjusted(15, 0)!!
        assertEquals(c.endsAtMillis, again.endsAtMillis)
    }

    @Test
    fun startClampsItsLength() {
        assertEquals(RestCountdown.MAX_SECONDS, RestCountdown.start(99_999, 0).totalSeconds)
        assertEquals(1, RestCountdown.start(0, 0).totalSeconds)
    }
}
