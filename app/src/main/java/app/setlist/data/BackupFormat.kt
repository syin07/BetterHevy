package app.setlist.data

/**
 * The backup file's tables and columns, written out by hand on purpose: the file
 * format must not change by accident when the database schema does. A test compares
 * this list with the real schema so a schema change forces a decision here.
 *
 * This is format version 2 (database version 2: planned values in routines). An older
 * file is brought up to it in memory by `BackupUpgrade` before the checks.
 *
 * When the schema gains a column or table: bump `BackupRepository.VERSION`, add a step to
 * `BackupUpgrade` that fills the new columns with their defaults, freeze a sample of the
 * new version next to the old ones, and never edit a committed sample
 * (`setlist-backup-v1.json`, `setlist-backup-v2.json`): they prove old backups still import.
 */
internal object BackupFormat {
    enum class Type { LONG, INT, REAL, TEXT, BOOL }

    class Column(val name: String, val type: Type, val nullable: Boolean = false)

    class Table(val name: String, val columns: List<Column>, val primaryKey: List<String>) {
        val columnNames: List<String> get() = columns.map { it.name }
    }

    private fun long(n: String, nullable: Boolean = false) = Column(n, Type.LONG, nullable)
    private fun int(n: String, nullable: Boolean = false) = Column(n, Type.INT, nullable)
    private fun real(n: String, nullable: Boolean = false) = Column(n, Type.REAL, nullable)
    private fun text(n: String, nullable: Boolean = false) = Column(n, Type.TEXT, nullable)
    private fun bool(n: String) = Column(n, Type.BOOL)

    /** In file order. Parents come before the tables that point at them. */
    val TABLES: List<Table> = listOf(
        Table(
            "exercises",
            listOf(long("id"), text("name"), text("category"), bool("archived"), int("restSeconds", true), long("createdAt")),
            listOf("id"),
        ),
        Table(
            "exercise_columns",
            listOf(long("exerciseId"), text("field"), int("position")),
            listOf("exerciseId", "field"),
        ),
        Table(
            "workouts",
            listOf(long("id"), text("name"), long("startedAt"), long("finishedAt", true), text("note"), long("routineId", true)),
            listOf("id"),
        ),
        Table(
            "workout_exercises",
            listOf(long("id"), long("workoutId"), long("exerciseId"), int("position"), text("note")),
            listOf("id"),
        ),
        Table(
            "sets",
            listOf(
                long("id"), long("workoutExerciseId"), int("position"), bool("done"), long("completedAt", true),
                real("weightKg", true), int("reps", true), real("distanceM", true), real("durationS", true),
                real("speedMps", true), real("inclinePct", true), real("rpe", true), int("autoMask"),
                text("prType", true),
                real("planWeightKg", true), int("planReps", true), real("planDistanceM", true),
                real("planDurationS", true), real("planSpeedMps", true), real("planInclinePct", true),
                real("planRpe", true), int("planAutoMask"),
            ),
            listOf("id"),
        ),
        Table(
            "routines",
            listOf(long("id"), text("name"), int("position"), long("createdAt")),
            listOf("id"),
        ),
        Table(
            "routine_exercises",
            listOf(long("id"), long("routineId"), long("exerciseId"), int("position")),
            listOf("id"),
        ),
        Table(
            "routine_sets",
            listOf(
                long("id"), long("routineExerciseId"), int("position"),
                real("weightKg", true), int("reps", true), real("distanceM", true), real("durationS", true),
                real("speedMps", true), real("inclinePct", true), real("rpe", true), int("autoMask"),
            ),
            listOf("id"),
        ),
        Table(
            "settings",
            listOf(text("key"), text("value")),
            listOf("key"),
        ),
    )

    fun table(name: String): Table = TABLES.first { it.name == name }

    /** Children first, for deleting: [TABLES] is parents first, so this is its reverse. */
    val DELETE_ORDER: List<String> = TABLES.map { it.name }.reversed()
}
