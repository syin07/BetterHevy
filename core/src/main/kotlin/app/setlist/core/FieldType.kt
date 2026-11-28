package app.setlist.core

/**
 * A field a set can record (PRD 4.5). Each exercise shows an ordered list of one to
 * five of these as its set columns.
 *
 * The constant names are stored in the database and in backup files. Never rename or
 * remove one; add new ones at the end.
 */
enum class FieldType(val label: String) {
    WEIGHT("Weight"),
    REPS("Reps"),
    DISTANCE("Distance"),
    DURATION("Duration"),
    SPEED("Speed"),
    PACE("Pace"),
    INCLINE("Incline"),
    RPE("RPE"),
    ;

    companion object {
        const val MIN_COLUMNS = 1
        const val MAX_COLUMNS = 5
    }
}
