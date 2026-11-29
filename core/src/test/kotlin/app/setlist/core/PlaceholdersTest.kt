package app.setlist.core

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class PlaceholdersTest {
    private val none = AutoCalc.Result(SetValues.EMPTY, 0)
    private val cardio = listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED, FieldType.INCLINE)
    private val strength = listOf(FieldType.WEIGHT, FieldType.REPS)

    private fun r(v: SetValues, mask: Int = 0) = AutoCalc.Result(v, mask)

    @Test
    fun noPlanAndNoLastGivesNothing() {
        assertNull(Placeholders.merge(none, null, strength))
    }

    @Test
    fun noPlanGivesLastTimeUnchanged() {
        val last = r(SetValues(weightKg = 50.0, reps = 5))
        assertEquals(last, Placeholders.merge(none, last, strength))
    }

    @Test
    fun planOnlyIsUsed() {
        val plan = r(SetValues(weightKg = 60.0, reps = 8))
        assertEquals(plan, Placeholders.merge(plan, null, strength))
    }

    @Test
    fun planWinsPerField() {
        val plan = r(SetValues(weightKg = 60.0))
        val last = r(SetValues(weightKg = 50.0, reps = 5))
        assertEquals(SetValues(weightKg = 60.0, reps = 5), Placeholders.merge(plan, last, strength)!!.values)
    }

    @Test
    fun anyPlannedOfTheThreeBlocksLastTimesOthers() {
        val plan = r(SetValues(distanceM = 1000.0))
        val last = r(SetValues(distanceM = 5000.0, durationS = 1500.0, inclinePct = 1.0))
        val m = Placeholders.merge(plan, last, cardio)!!
        assertEquals(SetValues(distanceM = 1000.0, inclinePct = 1.0), m.values)
    }

    @Test
    fun twoPlannedCalculatesTheThird() {
        val plan = r(SetValues(distanceM = 1000.0, durationS = 300.0))
        val last = r(SetValues(speedMps = 9.0))
        val m = Placeholders.merge(plan, last, cardio)!!
        assertEquals(1000.0 / 300.0, m.values.speedMps!!, 1e-9)
        assertEquals(true, AutoCalc.isAuto(m.autoMask, FieldType.SPEED))
    }

    @Test
    fun nonePlannedOfTheThreeTakesAllFromLastWithItsMask() {
        val plan = r(SetValues(inclinePct = 2.0))
        val mask = 1 shl FieldType.SPEED.ordinal
        val last = r(SetValues(distanceM = 1000.0, durationS = 300.0, speedMps = 3.3, inclinePct = 1.0), mask)
        val m = Placeholders.merge(plan, last, cardio)!!
        assertEquals(SetValues(distanceM = 1000.0, durationS = 300.0, speedMps = 3.3, inclinePct = 2.0), m.values)
        assertEquals(mask, m.autoMask)
    }

    @Test
    fun removedColumnPlanIsDropped() {
        val plan = r(SetValues(weightKg = 60.0, reps = 8))
        val last = r(SetValues(reps = 5))
        val m = Placeholders.merge(plan, last, listOf(FieldType.REPS))!!
        assertEquals(SetValues(reps = 8), m.values)
        assertEquals(last, Placeholders.merge(r(SetValues(weightKg = 60.0)), last, listOf(FieldType.REPS)))
    }

    @Test
    fun paceColumnShowsPlannedSpeed() {
        val plan = r(SetValues(speedMps = 3.0))
        val m = Placeholders.merge(plan, null, listOf(FieldType.PACE))!!
        assertEquals(3.0, m.values.speedMps)
    }
}
