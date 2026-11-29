package app.setlist.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Every schema change adds one Migration here and one case to MigrationTest.
 * No destructive fallback, ever (PRD 2.3).
 */
object Migrations {
    /**
     * Version 2 (PRD 4.10, decision 0016): planned values in routines.
     *
     * - `routine_exercises.setCount` becomes that many rows in the new `routine_sets`,
     *   each with no planned values. Every routine keeps its name, its exercises in order
     *   and its set counts.
     * - `sets` gains the plan a workout row was started with (all empty for existing rows).
     *
     * SQLite on Android 10 cannot drop a column, so `routine_exercises` is rebuilt. The
     * statements are the ones Room generates for version 2 (`app/schemas/.../2.json`).
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. Remember how many sets each routine exercise had (1 to 20, as the app stored it).
            val setCounts = ArrayList<Pair<Long, Int>>()
            db.query("SELECT id, setCount FROM routine_exercises ORDER BY id").use { c ->
                while (c.moveToNext()) setCounts += c.getLong(0) to c.getInt(1).coerceIn(1, 20)
            }

            // 2. Rebuild routine_exercises without setCount. Nothing refers to this table
            //    yet, so dropping the old one cannot cascade anywhere.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `routine_exercises_new` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER NOT NULL, " +
                    "`exerciseId` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`exerciseId`) REFERENCES `exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "INSERT INTO `routine_exercises_new` (`id`, `routineId`, `exerciseId`, `position`) " +
                    "SELECT `id`, `routineId`, `exerciseId`, `position` FROM `routine_exercises`",
            )
            db.execSQL("DROP TABLE `routine_exercises`")
            db.execSQL("ALTER TABLE `routine_exercises_new` RENAME TO `routine_exercises`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_routine_exercises_routineId` ON `routine_exercises` (`routineId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_routine_exercises_exerciseId` ON `routine_exercises` (`exerciseId`)")

            // 3. The sets of a routine, one row per set, with their planned values.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `routine_sets` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineExerciseId` INTEGER NOT NULL, " +
                    "`position` INTEGER NOT NULL, `weightKg` REAL, `reps` INTEGER, `distanceM` REAL, " +
                    "`durationS` REAL, `speedMps` REAL, `inclinePct` REAL, `rpe` REAL, `autoMask` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`routineExerciseId`) REFERENCES `routine_exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_routine_sets_routineExerciseId` ON `routine_sets` (`routineExerciseId`)")
            for ((routineExerciseId, count) in setCounts) {
                for (position in 0 until count) {
                    db.execSQL(
                        "INSERT INTO `routine_sets` (`routineExerciseId`, `position`, `autoMask`) VALUES (?, ?, 0)",
                        arrayOf<Any>(routineExerciseId, position),
                    )
                }
            }

            // 4. The plan a workout row was started with. Existing rows have none.
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planWeightKg` REAL")
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planReps` INTEGER")
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planDistanceM` REAL")
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planDurationS` REAL")
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planSpeedMps` REAL")
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planInclinePct` REAL")
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planRpe` REAL")
            db.execSQL("ALTER TABLE `sets` ADD COLUMN `planAutoMask` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
