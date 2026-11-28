package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.setlist.core.FieldType.DISTANCE
import app.setlist.core.FieldType.DURATION
import app.setlist.core.FieldType.PACE
import app.setlist.core.FieldType.REPS
import app.setlist.core.FieldType.SPEED
import app.setlist.core.FieldType.WEIGHT

class AutoCalcTest {
    private val all = listOf(DISTANCE, DURATION, SPEED)
    private val speedBit = 1 shl SPEED.ordinal
    private val distBit = 1 shl DISTANCE.ordinal
    private val durBit = 1 shl DURATION.ordinal

    private fun edit(r: AutoCalc.Result, cols: List<FieldType>, f: FieldType, v: Double?) =
        AutoCalc.applyEdit(r.values, r.autoMask, cols, f, v)

    private val empty = AutoCalc.Result(SetValues.EMPTY, 0)

    @Test fun prdExampleDistanceAndDurationGiveSpeed() {
        val r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        assertEquals(12.0, r.values.speedMps!! * 3.6, 1e-9)
        assertEquals(speedBit, r.autoMask)
    }

    @Test fun prdExampleSpeedAndDurationGiveDistance() {
        val r = edit(edit(empty, all, SPEED, 12.0 / 3.6), all, DURATION, 120.0)
        assertEquals(400.0, r.values.distanceM!!, 1e-9)
        assertEquals(distBit, r.autoMask)
    }

    @Test fun distanceAndSpeedGiveDurationRounded() {
        val r = edit(edit(empty, all, DISTANCE, 1000.0), all, SPEED, 3.0)
        assertEquals(333.0, r.values.durationS!!, 0.0)
        assertEquals(durBit, r.autoMask)
    }

    @Test fun typedWinsWhenAllThreeTyped() {
        var r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        r = edit(r, all, SPEED, 5.0)
        assertEquals(5.0, r.values.speedMps!!, 0.0)
        assertEquals(1000.0, r.values.distanceM!!, 0.0)
        assertEquals(300.0, r.values.durationS!!, 0.0)
        assertEquals(0, r.autoMask)
    }

    @Test fun clearingDurationRecalculatesItFromDistanceAndSpeed() {
        var r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        r = edit(r, all, SPEED, 4.0)
        r = edit(r, all, DURATION, null)
        assertEquals(250.0, r.values.durationS!!, 0.0)
        assertEquals(durBit, r.autoMask)
    }

    @Test fun changingAnInputRecalculatesAuto() {
        var r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        r = edit(r, all, DURATION, 250.0)
        assertEquals(4.0, r.values.speedMps!!, 1e-9)
        assertEquals(speedBit, r.autoMask)
    }

    @Test fun clearingAnInputRemovesAuto() {
        var r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        r = edit(r, all, DURATION, null)
        assertNull(r.values.speedMps)
        assertNull(r.values.durationS)
        assertEquals(0, r.autoMask)
    }

    @Test fun clearingAnAutoValueRecalculatesAtOnce() {
        var r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        r = edit(r, all, SPEED, null)
        assertEquals(1000.0 / 300.0, r.values.speedMps!!, 1e-9)
        assertEquals(speedBit, r.autoMask)
    }

    @Test fun hiddenThirdColumnCalculatesNothing() {
        val cols = listOf(DISTANCE, DURATION)
        val r = edit(edit(empty, cols, DISTANCE, 1000.0), cols, DURATION, 300.0)
        assertNull(r.values.speedMps)
        assertEquals(0, r.autoMask)
    }

    @Test fun paceColumnAloneCalculatesSpeed() {
        val cols = listOf(DISTANCE, DURATION, PACE)
        val r = edit(edit(empty, cols, DISTANCE, 1000.0), cols, DURATION, 300.0)
        assertEquals(1000.0 / 300.0, r.values.speedMps!!, 1e-9)
        assertTrue(AutoCalc.isAuto(r.autoMask, PACE))
    }

    @Test fun speedAndPaceBothPresentTypingEitherUpdatesTheOther() {
        val cols = listOf(DISTANCE, DURATION, SPEED, PACE)
        var r = edit(edit(empty, cols, DISTANCE, 1000.0), cols, DURATION, 300.0)
        assertTrue(AutoCalc.isAuto(r.autoMask, SPEED))
        assertTrue(AutoCalc.isAuto(r.autoMask, PACE))
        r = edit(r, cols, PACE, 2.0)
        assertEquals(2.0, r.values.speedMps!!, 0.0)
        assertFalse(AutoCalc.isAuto(r.autoMask, SPEED))
    }

    @Test fun zeroDurationDoesNotDivide() {
        val r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 0.0)
        assertNull(r.values.speedMps)
        assertEquals(0, r.autoMask)
    }

    @Test fun zeroSpeedDoesNotDivide() {
        val r = edit(edit(empty, all, DISTANCE, 1000.0), all, SPEED, 0.0)
        assertNull(r.values.durationS)
        assertEquals(0, r.autoMask)
    }

    @Test fun zeroDistanceGivesZeroSpeed() {
        val r = edit(edit(empty, all, DISTANCE, 0.0), all, DURATION, 300.0)
        assertEquals(0.0, r.values.speedMps!!, 0.0)
        assertEquals(speedBit, r.autoMask)
    }

    @Test fun zeroSpeedAndDurationGiveZeroDistance() {
        val r = edit(edit(empty, all, SPEED, 0.0), all, DURATION, 300.0)
        assertEquals(0.0, r.values.distanceM!!, 0.0)
    }

    @Test fun weightAndRepsEditsLeaveTrioAndMaskAlone() {
        val base = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        val w = edit(base, all, WEIGHT, 50.0)
        assertEquals(50.0, w.values.weightKg!!, 0.0)
        assertEquals(base.autoMask, w.autoMask)
        assertEquals(base.values.speedMps, w.values.speedMps)
        val r = edit(w, all, REPS, 8.0)
        assertEquals(8, r.values.reps)
        assertEquals(base.autoMask, r.autoMask)
    }

    @Test fun recalculateAfterSpeedColumnRemovedClearsAutoSpeed() {
        val base = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        val r = AutoCalc.recalculate(base.values, base.autoMask, listOf(DISTANCE, DURATION))
        assertNull(r.values.speedMps)
        assertEquals(0, r.autoMask)
        assertEquals(1000.0, r.values.distanceM!!, 0.0)
    }

    @Test fun isAutoOutsideTrioIsFalse() {
        assertFalse(AutoCalc.isAuto(-1, WEIGHT))
        assertFalse(AutoCalc.isAuto(-1, REPS))
    }

    @Test fun isAutoPaceFollowsSpeedBit() {
        assertTrue(AutoCalc.isAuto(speedBit, PACE))
        assertFalse(AutoCalc.isAuto(distBit, PACE))
    }
}
