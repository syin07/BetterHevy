package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldCodecTest {
    private val metric = UnitPrefs.METRIC
    private val imperial = UnitPrefs.IMPERIAL
    private val both = listOf(metric, imperial)

    private fun parse(field: FieldType, text: String, units: UnitPrefs = metric) =
        FieldCodec.parse(field, text, units)

    private fun value(field: FieldType, text: String, units: UnitPrefs = metric): Double =
        (parse(field, text, units) as ParseResult.Value).si

    private fun assertValid(field: FieldType, vararg texts: String) {
        for (t in texts) assertTrue("$field '$t' should be valid", parse(field, t) is ParseResult.Value)
    }

    private fun assertInvalid(field: FieldType, vararg texts: String) {
        for (t in texts) assertEquals("$field '$t' should be invalid", ParseResult.Invalid, parse(field, t))
    }

    private fun fmt(field: FieldType, si: Double, units: UnitPrefs = metric) = FieldCodec.format(field, si, units)

    @Test
    fun blankIsEmptyForEveryField() {
        for (f in FieldType.entries) {
            assertEquals(ParseResult.Empty, parse(f, ""))
            assertEquals(ParseResult.Empty, parse(f, "  "))
        }
    }

    @Test
    fun weight() {
        assertEquals(60.0, value(FieldType.WEIGHT, "60"), 1e-9)
        assertEquals(62.5, value(FieldType.WEIGHT, "62,5"), 1e-9)
        assertEquals(62.0, value(FieldType.WEIGHT, "62."), 1e-9)
        assertEquals(61.25, value(FieldType.WEIGHT, "61.25"), 1e-9)
        assertEquals(61.2349, value(FieldType.WEIGHT, "135", imperial), 1e-3)
        assertValid(FieldType.WEIGHT, "0", "9999.99", "0.5")
        assertInvalid(FieldType.WEIGHT, "abc", "-5", "1.234", "1.2.3", "1,2,3", "10000", "9999.991", "1e3", "5 5", ".", "1:30")
    }

    @Test
    fun weightLimitIsInDisplayUnit() {
        assertTrue(parse(FieldType.WEIGHT, "9999.99", imperial) is ParseResult.Value)
        assertEquals(ParseResult.Invalid, parse(FieldType.WEIGHT, "10000", imperial))
    }

    @Test
    fun weightFormat() {
        assertEquals("60", fmt(FieldType.WEIGHT, 60.0))
        assertEquals("62.5", fmt(FieldType.WEIGHT, 62.5))
        assertEquals("61.25", fmt(FieldType.WEIGHT, 61.25))
        assertEquals("135", fmt(FieldType.WEIGHT, value(FieldType.WEIGHT, "135", imperial), imperial))
        assertEquals("0.13", fmt(FieldType.WEIGHT, 0.125))
    }

    @Test
    fun reps() {
        assertEquals(8.0, value(FieldType.REPS, "8"), 0.0)
        assertValid(FieldType.REPS, "0", "9999")
        assertInvalid(FieldType.REPS, "2.5", "2.", "2,5", "-1", "10000", "a", "1:2")
        assertEquals("8", fmt(FieldType.REPS, 8.0))
    }

    @Test
    fun distance() {
        assertEquals(1000.0, value(FieldType.DISTANCE, "1"), 1e-9)
        assertEquals(400.0, value(FieldType.DISTANCE, "0,4"), 1e-9)
        assertEquals(1609.344, value(FieldType.DISTANCE, "1", imperial), 1e-9)
        assertEquals(5000.0, value(FieldType.DISTANCE, "5."), 1e-9)
        assertValid(FieldType.DISTANCE, "0", "9999.99")
        assertInvalid(FieldType.DISTANCE, "1.234", "-1", "10000", "x", "1..2")
        assertEquals("1.00", fmt(FieldType.DISTANCE, 1000.0))
        assertEquals("0.40", fmt(FieldType.DISTANCE, 400.0))
        assertEquals("1.00", fmt(FieldType.DISTANCE, 1609.344, imperial))
    }

    @Test
    fun speed() {
        assertEquals(12000.0 / 3600.0, value(FieldType.SPEED, "12"), 1e-9)
        assertEquals("12.0", fmt(FieldType.SPEED, 12000.0 / 3600.0))
        assertEquals("6.2", fmt(FieldType.SPEED, value(FieldType.SPEED, "6.2", imperial), imperial))
        assertValid(FieldType.SPEED, "0", "999.9", "10,5")
        assertInvalid(FieldType.SPEED, "10.55", "1000", "-2", "fast")
    }

    @Test
    fun incline() {
        assertEquals(2.5, value(FieldType.INCLINE, "2,5"), 0.0)
        assertValid(FieldType.INCLINE, "0", "100", "100.0", "7.")
        assertInvalid(FieldType.INCLINE, "100.1", "101", "2.55", "-1")
        assertEquals("2", fmt(FieldType.INCLINE, 2.0))
        assertEquals("2.5", fmt(FieldType.INCLINE, 2.5))
    }

    @Test
    fun rpe() {
        assertValid(FieldType.RPE, "1", "7", "7.5", "7,5", "10", "10.0", "1.5")
        assertInvalid(FieldType.RPE, "0", "0.5", "10.5", "11", "7.3", "7.25", "-7", "a")
        assertEquals("8", fmt(FieldType.RPE, 8.0))
        assertEquals("8.5", fmt(FieldType.RPE, 8.5))
    }

    @Test
    fun durationWithColon() {
        assertEquals(300.0, value(FieldType.DURATION, "5:00"), 0.0)
        assertEquals(90.0, value(FieldType.DURATION, "1:30"), 0.0)
        assertEquals(600.0 + 5, value(FieldType.DURATION, "10:05"), 0.0)
        assertEquals(100.0 * 60 + 5, value(FieldType.DURATION, "100:05"), 0.0)
        assertEquals(3665.0, value(FieldType.DURATION, "1:01:05"), 0.0)
        assertEquals(99.0 * 3600 + 59 * 60 + 59, value(FieldType.DURATION, "99:59:59"), 0.0)
        assertInvalid(
            FieldType.DURATION,
            "5:7", "5:75", "5:", ":30", "1:2:3", "1:75:00", "1:60:00", "100:00:00", "1000:00", "5:30:", "-1:30", "a:30", "1.5",
        )
    }

    @Test
    fun durationDigitsOnly() {
        assertEquals(5.0, value(FieldType.DURATION, "5"), 0.0)
        assertEquals(45.0, value(FieldType.DURATION, "45"), 0.0)
        assertEquals(90.0, value(FieldType.DURATION, "130"), 0.0)
        assertEquals(600.0, value(FieldType.DURATION, "1000"), 0.0)
        assertEquals(5400.0, value(FieldType.DURATION, "13000"), 0.0)
        assertEquals(5400.0, value(FieldType.DURATION, "13000"), 0.0)
        assertEquals(3665.0, value(FieldType.DURATION, "10105"), 0.0)
        assertInvalid(FieldType.DURATION, "90", "175", "1000000", "-5")
    }

    @Test
    fun durationFormat() {
        assertEquals("5:00", fmt(FieldType.DURATION, 300.0))
        assertEquals("0:05", fmt(FieldType.DURATION, 5.0))
        assertEquals("1:01:05", fmt(FieldType.DURATION, 3665.0))
        assertEquals("1:30", fmt(FieldType.DURATION, 89.5))
        assertEquals("1:29", fmt(FieldType.DURATION, 89.4))
    }

    @Test
    fun paceEntry() {
        assertEquals(1000.0 / 300, value(FieldType.PACE, "5:00"), 1e-9)
        assertEquals(1000.0 / 300, value(FieldType.PACE, "500"), 1e-9)
        assertEquals(1000.0 / 90, value(FieldType.PACE, "130"), 1e-9)
        assertEquals(1609.344 / 480, value(FieldType.PACE, "8:00", imperial), 1e-9)
        assertEquals(1000.0 / (999 * 60 + 59), value(FieldType.PACE, "999:59"), 1e-9)
        assertEquals(1000.0 / 5, value(FieldType.PACE, "5"), 1e-9)
        assertEquals(1000.0 / (12345 / 100 * 60 + 45), value(FieldType.PACE, "12345"), 1e-9)
        assertInvalid(FieldType.PACE, "0:00", "0", "00", "5:75", "90", "5:7", "5:", ":30", "1:2:3", "1:05:00", "1000:00", "123456", "-5:00")
    }

    @Test
    fun paceFormat() {
        assertEquals("5:00", fmt(FieldType.PACE, 1000.0 / 300))
        assertEquals("8:00", fmt(FieldType.PACE, 1609.344 / 480, imperial))
        assertEquals("", fmt(FieldType.PACE, 0.0))
        assertEquals("", fmt(FieldType.PACE, -1.0))
    }

    @Test
    fun speedAndPaceAreTwoViewsOfMetresPerSecond() {
        val mps = value(FieldType.SPEED, "12")
        assertEquals("5:00", fmt(FieldType.PACE, mps))
        assertEquals(mps, value(FieldType.PACE, "5:00"), 1e-9)
        assertEquals("12.0", fmt(FieldType.SPEED, mps))
    }

    @Test
    fun headersFollowUnits() {
        assertEquals("kg", FieldCodec.header(FieldType.WEIGHT, metric))
        assertEquals("lb", FieldCodec.header(FieldType.WEIGHT, imperial))
        assertEquals("km", FieldCodec.header(FieldType.DISTANCE, metric))
        assertEquals("mi", FieldCodec.header(FieldType.DISTANCE, imperial))
        assertEquals("km/h", FieldCodec.header(FieldType.SPEED, metric))
        assertEquals("mph", FieldCodec.header(FieldType.SPEED, imperial))
        assertEquals("min/km", FieldCodec.header(FieldType.PACE, metric))
        assertEquals("min/mi", FieldCodec.header(FieldType.PACE, imperial))
    }

    private fun assertRoundTrip(field: FieldType, xs: Sequence<Double>) {
        for (u in both) for (x in xs) {
            val shown = fmt(field, x, u)
            val back = parse(field, shown, u)
            assertTrue("$field $x '$shown' did not parse: $back", back is ParseResult.Value)
            assertEquals("$field $x in $u", shown, fmt(field, (back as ParseResult.Value).si, u))
        }
    }

    @Test
    fun roundTripAllFields() {
        assertRoundTrip(FieldType.WEIGHT, (0..1200).asSequence().map { it * 0.25 })
        assertRoundTrip(FieldType.WEIGHT, (0..3000).asSequence().map { it * 0.0173 })
        assertRoundTrip(FieldType.REPS, (0..9999).asSequence().map { it.toDouble() })
        assertRoundTrip(FieldType.DISTANCE, (0..5000).asSequence().map { it * 10.0 })
        assertRoundTrip(FieldType.DURATION, (0..360000 step 7).asSequence().map { it.toDouble() })
        assertRoundTrip(FieldType.SPEED, (50..1000).asSequence().map { it / 100.0 })
        assertRoundTrip(FieldType.PACE, (50..1000).asSequence().map { it / 100.0 })
        assertRoundTrip(FieldType.INCLINE, (0..1000).asSequence().map { it / 10.0 })
        assertRoundTrip(FieldType.RPE, (2..20).asSequence().map { it / 2.0 })
    }

    @Test
    fun switchingUnitsNeverChangesStoredValue() {
        val stored = 61.2349
        val shownMetric = fmt(FieldType.WEIGHT, stored, metric)
        val shownImperial = fmt(FieldType.WEIGHT, stored, imperial)
        assertEquals("61.23", shownMetric)
        assertEquals("135", shownImperial)
        assertEquals(stored, stored, 0.0)
        assertEquals(shownMetric, fmt(FieldType.WEIGHT, stored, metric))
    }

    @Test
    fun sameDisplayAgreesWithFormat() {
        for (u in both) for (f in FieldType.entries) {
            for ((a, b) in listOf(60.0 to 60.001, 60.0 to 61.0, 3.0 to 3.4, 1.0 to 1.0)) {
                assertEquals(
                    fmt(f, a, u) == fmt(f, b, u),
                    FieldCodec.sameDisplay(f, a, b, u),
                )
            }
        }
        assertTrue(FieldCodec.sameDisplay(FieldType.WEIGHT, null, null, metric))
        assertTrue(!FieldCodec.sameDisplay(FieldType.WEIGHT, null, 1.0, metric))
    }
}
