package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldCodecTest {
    private val metric = UnitPrefs.METRIC
    private val imperial = UnitPrefs.IMPERIAL

    private fun value(field: FieldType, text: String, units: UnitPrefs = metric): Double =
        (FieldCodec.parse(field, text, units) as ParseResult.Value).si

    @Test
    fun weightAndRepsRoundTripInMetric() {
        assertEquals(60.0, value(FieldType.WEIGHT, "60"), 1e-9)
        assertEquals(62.5, value(FieldType.WEIGHT, "62.5"), 1e-9)
        assertEquals("62.5", FieldCodec.format(FieldType.WEIGHT, 62.5, metric))
        assertEquals("60", FieldCodec.format(FieldType.WEIGHT, 60.0, metric))
        assertEquals(8.0, value(FieldType.REPS, "8"), 0.0)
        assertEquals("8", FieldCodec.format(FieldType.REPS, 8.0, metric))
    }

    @Test
    fun weightConvertsForPounds() {
        val kg = value(FieldType.WEIGHT, "135", imperial)
        assertEquals(61.2349, kg, 1e-3)
        assertEquals("135", FieldCodec.format(FieldType.WEIGHT, kg, imperial))
    }

    @Test
    fun emptyAndInvalidInput() {
        assertEquals(ParseResult.Empty, FieldCodec.parse(FieldType.WEIGHT, "  ", metric))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.WEIGHT, "abc", metric))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.WEIGHT, "-5", metric))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.REPS, "2.5", metric))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.RPE, "11", metric))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.RPE, "7.3", metric))
        assertTrue(FieldCodec.parse(FieldType.RPE, "7.5", metric) is ParseResult.Value)
    }

    @Test
    fun durationUsesClockFormat() {
        assertEquals(300.0, value(FieldType.DURATION, "5:00"), 0.0)
        assertEquals(3665.0, value(FieldType.DURATION, "1:01:05"), 0.0)
        assertEquals("5:00", FieldCodec.format(FieldType.DURATION, 300.0, metric))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.DURATION, "5:75", metric))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.DURATION, "5:", metric))
    }

    @Test
    fun speedAndPaceAreTwoViewsOfMetresPerSecond() {
        val mps = value(FieldType.SPEED, "12")
        assertEquals(12000.0 / 3600.0, mps, 1e-9)
        assertEquals("5:00", FieldCodec.format(FieldType.PACE, mps, metric))
        assertEquals(mps, value(FieldType.PACE, "5:00"), 1e-9)
        assertEquals("12", FieldCodec.format(FieldType.SPEED, mps, metric))
    }

    @Test
    fun headersFollowUnits() {
        assertEquals("kg", FieldCodec.header(FieldType.WEIGHT, metric))
        assertEquals("lb", FieldCodec.header(FieldType.WEIGHT, imperial))
        assertEquals("km/h", FieldCodec.header(FieldType.SPEED, metric))
        assertEquals("mph", FieldCodec.header(FieldType.SPEED, imperial))
        assertEquals("min/mi", FieldCodec.header(FieldType.PACE, imperial))
    }
}
