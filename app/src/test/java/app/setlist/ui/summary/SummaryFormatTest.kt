package app.setlist.ui.summary

import app.setlist.core.FieldType
import app.setlist.core.RecordType
import app.setlist.core.SetValues
import app.setlist.core.UnitPrefs
import org.junit.Assert.assertEquals
import org.junit.Test

class SummaryFormatTest {
    @Test fun groupsThousands() {
        assertEquals("12,345.5", groupThousands("12345.5"))
        assertEquals("999", groupThousands("999"))
        assertEquals("1,000", groupThousands("1000"))
        assertEquals("1,234,567.25", groupThousands("1234567.25"))
        assertEquals("-1,234", groupThousands("-1234"))
    }

    @Test fun bestSpeedReadsAsPaceWithoutASpeedColumn() {
        val set = SetValues(distanceM = 5000.0, durationS = 1500.0)
        val paceColumns = listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.PACE)
        assertEquals(
            "Running: best pace, 5:00 min/km",
            recordLine("Running", RecordType.BEST_SPEED, set, paceColumns, UnitPrefs.METRIC),
        )
        val speedColumns = listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED)
        assertEquals(
            "Running: best speed, 12.0 km/h",
            recordLine("Running", RecordType.BEST_SPEED, set, speedColumns, UnitPrefs.METRIC),
        )
    }
}
