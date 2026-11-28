package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparisonTest {
    @Test fun examples() {
        // The brief said 900 kg gives grand pianos, but the rule (largest item not heavier) gives dairy cow (650).
        assertEquals("That's about 1.5 dairy cows", Comparison.line(900.0, 0.0))
        assertEquals("That's about 1 grand piano", Comparison.line(450.0, 0.0))
        assertEquals("That's about 1.5 dairy cows", Comparison.line(1000.0, 0.0))
    }

    @Test fun volumeWinsOverDistance() =
        assertEquals("That's about 1 house cat", Comparison.line(4.0, 42195.0))

    @Test fun distanceUsedWhenVolumeTooSmall() =
        assertEquals("That's about 1 marathon", Comparison.line(3.0, 42195.0))

    @Test fun belowSmallestIsNull() {
        assertNull(Comparison.line(3.9, 29.9))
        assertNull(Comparison.line(0.0, 0.0))
    }

    @Test fun smallestDistance() =
        assertEquals("That's about 1 blue whale, nose to tail", Comparison.line(0.0, 30.0))

    @Test fun neverLessThanOne() =
        assertEquals("That's about 1 house cat", Comparison.line(4.0, 0.0))

    @Test fun smallRatioRoundsToHalf() =
        assertEquals("That's about 1.5 house cats", Comparison.line(5.0, 0.0))

    @Test fun largestItemHugeTotal() {
        assertEquals("That's about 100 humpback whales", Comparison.line(3_000_000.0, 0.0))
        assertEquals("That's about 20 Channel Tunnels", Comparison.line(0.0, 1_009_000.0))
    }

    @Test fun roundingAroundFive() {
        val whale = 30000.0
        assertEquals("That's about 3 humpback whales", Comparison.line(whale * 3.2, 0.0))
        assertEquals("That's about 3.5 humpback whales", Comparison.line(whale * 3.3, 0.0))
        assertEquals("That's about 4.5 humpback whales", Comparison.line(whale * 4.6, 0.0))
        assertEquals("That's about 4.5 humpback whales", Comparison.line(whale * 4.74, 0.0))
        assertEquals("That's about 5 humpback whales", Comparison.line(whale * 4.76, 0.0))
        assertEquals("That's about 5 humpback whales", Comparison.line(whale * 5.4, 0.0))
        assertEquals("That's about 6 humpback whales", Comparison.line(whale * 5.5, 0.0))
    }

    @Test fun tables() {
        assertTrue(Comparison.WEIGHTS.size >= 15)
        assertTrue(Comparison.DISTANCES.size >= 10)
        for (t in listOf(Comparison.WEIGHTS, Comparison.DISTANCES)) {
            for (i in 1 until t.size) assertTrue(t[i].amount > t[i - 1].amount)
        }
    }

    @Test
    fun nonFiniteTotalsAreIgnored() {
        assertEquals(null, Comparison.line(Double.NaN, Double.NaN))
        assertEquals(null, Comparison.line(Double.POSITIVE_INFINITY, 0.0))
        // A broken volume does not hide a real distance.
        assertEquals("That's about 1 marathon", Comparison.line(Double.POSITIVE_INFINITY, 42195.0))
        assertEquals("That's about 1 marathon", Comparison.line(Double.NaN, 42195.0))
    }
}
