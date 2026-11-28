package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SkipDayTest {
    @Test
    fun onlyTheOneRightCombinationPosts() {
        var trueCount = 0
        for (m in 0 until 32) {
            val b = { i: Int -> (m shr i) and 1 == 1 }
            val actual = shouldPostSkipDay(b(0), b(1), b(2), b(3), b(4))
            val expected = b(0) && b(1) && !b(2) && !b(3) && !b(4)
            assertEquals("combination $m", expected, actual)
            if (actual) trueCount++
        }
        assertEquals(1, trueCount)
        assertEquals(true, shouldPostSkipDay(true, true, false, false, false))
    }
}
