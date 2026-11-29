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

    private val odd = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0)

    @Test fun oddInputInAnyPositionNeverThrowsAndIsNotUsed() {
        for (bad in odd) for (badField in all) {
            val others = all.filter { it != badField }
            var r = empty
            r = edit(r, all, badField, bad)
            r = edit(r, all, others[0], 1000.0)
            r = edit(r, all, others[1], 300.0)
            // The bad value counts as absent, so the two good ones calculate into its slot.
            val v = r.values[badField]
            assertTrue("$bad in $badField", v != null && v.isFinite() && v >= 0.0)
            assertEquals(1 shl badField.ordinal, r.autoMask)
        }
    }

    @Test fun oddValueAmongTwoTypedCalculatesNothing() {
        for (bad in odd) {
            val r = edit(edit(empty, all, DISTANCE, bad), all, DURATION, 300.0)
            assertNull(r.values.speedMps)
            assertEquals(0, r.autoMask)
        }
    }

    @Test fun zeroInputsDoNotCrash() {
        val a = edit(edit(empty, all, DISTANCE, 100.0), all, SPEED, 0.0)
        assertNull(a.values.durationS)
        val b = edit(edit(empty, all, DISTANCE, 100.0), all, DURATION, 0.0)
        assertNull(b.values.speedMps)
        val c = edit(edit(empty, all, SPEED, 0.0), all, DURATION, 50.0)
        assertEquals(0.0, c.values.distanceM!!, 0.0)
        val d = edit(edit(empty, all, DISTANCE, Double.MAX_VALUE), all, SPEED, 1e-300)
        assertNull(d.values.durationS)
    }

    @Test fun maskDropsBitsOutsideTheTrio() {
        val junk = (1 shl WEIGHT.ordinal) or (1 shl REPS.ordinal) or (1 shl 30)
        val r = AutoCalc.recalculate(SetValues(distanceM = 1000.0, durationS = 300.0), junk, all)
        assertEquals(speedBit, r.autoMask)
        val w = AutoCalc.applyEdit(SetValues.EMPTY, junk or speedBit, all, WEIGHT, 5.0)
        assertEquals(speedBit, w.autoMask)
    }

    @Test fun nothingIsCalculatedIntoAHiddenDistanceColumn() {
        val cols = listOf(DURATION, SPEED)
        val r = edit(edit(empty, cols, SPEED, 3.0), cols, DURATION, 100.0)
        assertNull(r.values.distanceM)
        assertEquals(0, r.autoMask)
    }

    @Test fun nothingIsCalculatedIntoAHiddenDurationColumn() {
        val cols = listOf(DISTANCE, SPEED)
        val r = edit(edit(empty, cols, DISTANCE, 1000.0), cols, SPEED, 3.0)
        assertNull(r.values.durationS)
        assertEquals(0, r.autoMask)
    }

    @Test fun typedThirdIsNotRecalculatedWhenAnInputChanges() {
        var r = edit(edit(empty, all, DISTANCE, 1000.0), all, DURATION, 300.0)
        r = edit(r, all, SPEED, 5.0)
        assertEquals(0, r.autoMask)
        r = edit(r, all, DISTANCE, 2000.0)
        assertEquals(5.0, r.values.speedMps!!, 0.0)
        assertEquals(300.0, r.values.durationS!!, 0.0)
        assertEquals(0, r.autoMask)
    }

    // Planned values (PRD 4.10): what the columns show, and keeping the rest.

    private val full = SetValues(
        weightKg = 60.0, reps = 8, distanceM = 1000.0, durationS = 300.0,
        speedMps = 1000.0 / 300.0, inclinePct = 1.5, rpe = 7.5,
    )

    @Test fun restrictToLeavesOutFieldsThatAreNotColumns() {
        val r = AutoCalc.restrictTo(full, 0, listOf(WEIGHT, REPS))
        assertEquals(SetValues(weightKg = 60.0, reps = 8), r.values)
        assertEquals(0, r.autoMask)
    }

    @Test fun restrictToKeepsEverythingTheColumnsShow() {
        val r = AutoCalc.restrictTo(full, speedBit, FieldType.entries.filter { it != PACE })
        assertEquals(full, r.values)
        assertEquals(speedBit, r.autoMask)
    }

    @Test fun restrictToTreatsAPaceColumnAsSpeed() {
        val r = AutoCalc.restrictTo(full, 0, listOf(PACE))
        assertEquals(SetValues(speedMps = full.speedMps), r.values)
    }

    @Test fun restrictToCalculatesTheThirdFromTwoPlannedValues() {
        val r = AutoCalc.restrictTo(SetValues(distanceM = 1000.0, durationS = 300.0), 0, all)
        assertEquals(12.0, r.values.speedMps!! * 3.6, 1e-9)
        assertEquals(speedBit, r.autoMask)
    }

    @Test fun restrictToDropsACalculatedValueWhoseInputIsNoLongerShown() {
        // Speed was calculated from distance and duration; the Duration column is gone.
        val r = AutoCalc.restrictTo(full.copy(weightKg = null, reps = null, inclinePct = null, rpe = null), speedBit, listOf(DISTANCE, SPEED))
        assertEquals(SetValues(distanceM = 1000.0), r.values)
        assertEquals(0, r.autoMask)
    }

    @Test fun restrictToDoesNotUseAHiddenValueToCalculate() {
        // Distance and speed are typed, but Speed is not a column: duration is not derived from it.
        val r = AutoCalc.restrictTo(SetValues(distanceM = 1000.0, speedMps = 4.0), 0, listOf(DISTANCE, DURATION))
        assertEquals(SetValues(distanceM = 1000.0), r.values)
        assertEquals(0, r.autoMask)
    }

    @Test fun withHiddenKeepsWhatTheColumnsDoNotShow() {
        val cols = listOf(WEIGHT, DISTANCE, DURATION)
        val kept = AutoCalc.Result(full, speedBit)
        val edited = AutoCalc.Result(SetValues(weightKg = 70.0, distanceM = 2000.0), 0)
        val r = AutoCalc.withHidden(edited, kept, cols)
        assertEquals(
            SetValues(weightKg = 70.0, reps = 8, distanceM = 2000.0, speedMps = full.speedMps, inclinePct = 1.5, rpe = 7.5),
            r.values,
        )
        assertEquals(speedBit, r.autoMask)
        // What the columns show is exactly what was edited.
        assertEquals(edited, AutoCalc.restrictTo(r.values, r.autoMask, cols))
    }

    @Test fun withHiddenTakesNothingFromShownFields() {
        val cols = FieldType.entries.filter { it != PACE }
        val edited = AutoCalc.Result(SetValues(reps = 5), 0)
        assertEquals(edited, AutoCalc.withHidden(edited, AutoCalc.Result(full, speedBit), cols))
    }

    @Test fun withHiddenWithNothingKeptIsTheEditedRow() {
        val edited = AutoCalc.Result(SetValues(distanceM = 1000.0, durationS = 300.0, speedMps = 1000.0 / 300.0), speedBit)
        assertEquals(edited, AutoCalc.withHidden(edited, AutoCalc.Result(SetValues.EMPTY, 0), all))
    }
}
