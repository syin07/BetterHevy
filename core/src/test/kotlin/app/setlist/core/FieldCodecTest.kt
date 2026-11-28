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
        // The maximum is on the stored kg value, so lb entries may go higher than 9999.99.
        assertTrue(parse(FieldType.WEIGHT, "9999.99", imperial) is ParseResult.Value)
        assertTrue(parse(FieldType.WEIGHT, "22046.2", imperial) is ParseResult.Value)
        assertEquals(ParseResult.Invalid, parse(FieldType.WEIGHT, "22046.3", imperial))
        assertEquals(ParseResult.Invalid, parse(FieldType.WEIGHT, "10000", metric))
    }

    @Test
    fun imperialRejectedInput() {
        assertInvalidIn(imperial, FieldType.DISTANCE, "1.234", "10000", "99999", "-1", "1:00")
        assertInvalidIn(imperial, FieldType.SPEED, "6.25", "1000", "-3", "x")
        assertInvalidIn(imperial, FieldType.PACE, "0:00", "8:7", "8:75", "8:", ":30", "1:2:3", "1:05:00", "90", "-8:00", "8.5")
        assertInvalidIn(imperial, FieldType.WEIGHT, "135.123", "-1", "1,2,3")
    }

    private fun assertInvalidIn(units: UnitPrefs, field: FieldType, vararg texts: String) {
        for (t in texts) assertEquals("$field '$t' ($units)", ParseResult.Invalid, parse(field, t, units))
    }

    @Test
    fun largestAcceptedValueInOneSystemParsesInTheOther() {
        // Entries at the SI bound in each unit system, shown in the other system, re-enter.
        val cases = listOf(
            Triple(FieldType.WEIGHT, "9999.99", metric) to imperial,
            Triple(FieldType.WEIGHT, "22046.2", imperial) to metric,
            Triple(FieldType.DISTANCE, "9999.99", imperial) to metric,
            Triple(FieldType.DISTANCE, "16093.42", metric) to imperial,
            Triple(FieldType.SPEED, "999.9", imperial) to metric,
            Triple(FieldType.SPEED, "1609.2", metric) to imperial,
        )
        for ((entry, other) in cases) {
            val (field, text, units) = entry
            val si = value(field, text, units)
            val shown = fmt(field, si, other)
            val back = parse(field, shown, other)
            assertTrue("$field $text ($units) shown as '$shown' in $other", back is ParseResult.Value)
            assertEquals(shown, fmt(field, (back as ParseResult.Value).si, other))
        }
    }

    @Test
    fun roundTripNearMaxima() {
        assertRoundTrip(FieldType.WEIGHT, (999000..999999).asSequence().map { it / 100.0 })
        assertRoundTrip(FieldType.DISTANCE, (16_000_000..16_093_423 step 13).asSequence().map { it.toDouble() })
        assertRoundTrip(FieldType.SPEED, (44_000..44_699).asSequence().map { it / 100.0 })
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
        assertInvalid(FieldType.DISTANCE, "1.234", "-1", "16093.5", "x", "1..2")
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
        assertInvalid(FieldType.SPEED, "10.55", "1609.3", "-2", "fast")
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
        assertEquals(1000.0 / 36000, value(FieldType.PACE, "600:00"), 1e-9)
        assertEquals(1000.0 / 30, value(FieldType.PACE, "30"), 1e-9)
        assertEquals(1609.344 / 48, value(FieldType.PACE, "0:48", imperial), 1e-9)
        assertEquals(1609.344 / 57936, value(FieldType.PACE, "965:36", imperial), 1e-9)
        assertEquals(1000.0 / (12345 / 100 * 60 + 45), value(FieldType.PACE, "12345"), 1e-9)
        assertInvalid(FieldType.PACE, "0:00", "0", "00", "5", "0:29", "600:01", "999:59", "5:75", "90", "5:7", "5:", ":30", "1:2:3", "1:05:00", "1000:00", "123456", "-5:00")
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
    fun paceRoundTripsEveryWholeSecondPace() {
        for (u in both) {
            // The accepted range: 0:30 to 600:00 per km, 0:48 to 965:36 per mile.
            val range = if (u == metric) 30..36000 else 48..57936
            for (secs in 1..(999 * 60 + 59)) {
                val text = "${secs / 60}:${(secs % 60).toString().padStart(2, '0')}"
                if (secs in range) {
                    val si = value(FieldType.PACE, text, u)
                    assertEquals("$text in $u", text, fmt(FieldType.PACE, si, u))
                } else {
                    assertEquals("$text in $u", ParseResult.Invalid, parse(FieldType.PACE, text, u))
                }
            }
        }
    }

    @Test
    fun paceFormatsAsTotalMinutes() {
        assertEquals("60:00", fmt(FieldType.PACE, 1000.0 / 3600))
        assertEquals("999:59", fmt(FieldType.PACE, 1000.0 / (999 * 60 + 59)))
        assertEquals("", fmt(FieldType.PACE, 1000.0 / (999 * 60 + 60)))
        assertEquals(1000.0 / 3600, value(FieldType.PACE, "60:00"), 1e-9)
    }

    @Test
    fun switchingUnitsKeepsTheStoredValueToDisplayPrecision() {
        // Shown in the source system, re-entered, then shown in the other system: same as
        // showing the original there. Source values are exact in the source system.
        fun check(field: FieldType, x: Double, from: UnitPrefs, to: UnitPrefs) {
            val reEntered = parse(field, fmt(field, x, from), from) as ParseResult.Value
            assertEquals("$field $x", fmt(field, x, to), fmt(field, reEntered.si, to))
        }
        for (i in 0..300) check(FieldType.WEIGHT, i * 0.45359237, imperial, metric)
        for (i in 0..300) check(FieldType.WEIGHT, i * 0.25, metric, imperial)
        for (i in 0..500) check(FieldType.DISTANCE, i * 1609.344, imperial, metric)
        for (i in 0..500) check(FieldType.DISTANCE, i * 10.0, metric, imperial)
    }

    @Test
    fun sameDisplayHasKnownAnswers() {
        assertTrue(FieldCodec.sameDisplay(FieldType.WEIGHT, 60.0, 60.004, metric))
        assertTrue(!FieldCodec.sameDisplay(FieldType.WEIGHT, 60.0, 60.005, metric))
        assertTrue(FieldCodec.sameDisplay(FieldType.WEIGHT, null, null, metric))
        assertTrue(!FieldCodec.sameDisplay(FieldType.WEIGHT, null, 0.0, metric))
    }

    @Test
    fun everyAcceptedPaceCanBeShownAndReEnteredInBothSystemsAsPaceAndAsSpeed() {
        var accepted = 0
        for (from in listOf(UnitPrefs.METRIC, UnitPrefs.IMPERIAL)) {
            for (seconds in 1..(999 * 60 + 59)) {
                val text = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                val parsed = FieldCodec.parse(FieldType.PACE, text, from) as? ParseResult.Value ?: continue
                accepted++
                for (to in listOf(UnitPrefs.METRIC, UnitPrefs.IMPERIAL)) {
                    val pace = FieldCodec.format(FieldType.PACE, parsed.si, to)
                    assertTrue("pace $text ($from) shows empty in $to", pace.isNotEmpty())
                    assertTrue(
                        "pace $text ($from) shows as $pace in $to, which does not parse",
                        FieldCodec.parse(FieldType.PACE, pace, to) is ParseResult.Value,
                    )
                    val speed = FieldCodec.format(FieldType.SPEED, parsed.si, to)
                    assertTrue(
                        "pace $text ($from) shows as speed $speed in $to, which does not parse",
                        FieldCodec.parse(FieldType.SPEED, speed, to) is ParseResult.Value,
                    )
                }
            }
        }
        assertTrue("most paces are accepted", accepted > 90_000)
        // Ordinary paces are untouched by the limits.
        assertTrue(FieldCodec.parse(FieldType.PACE, "5:30", UnitPrefs.METRIC) is ParseResult.Value)
        assertTrue(FieldCodec.parse(FieldType.PACE, "25:00", UnitPrefs.IMPERIAL) is ParseResult.Value)
        // Far too slow to show per mile, and far too fast to show as a speed.
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.PACE, "700:00", UnitPrefs.METRIC))
        assertEquals(ParseResult.Invalid, FieldCodec.parse(FieldType.PACE, "0:01", UnitPrefs.METRIC))
    }
}
