package app.setlist.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.setlist.data.db.Migrations
import app.setlist.data.db.SetlistDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Migration test harness (PRD 2.3, M0). It works from the schema files exported to
 * app/schemas, one per database version.
 *
 * When the schema changes: bump SetlistDatabase.VERSION, add the Migration to
 * Migrations.ALL, and add a test here that creates the old version with real rows,
 * migrates, and checks the rows survived. The two generic tests below then also
 * cover the new version automatically.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SetlistDatabase::class.java,
    )

    @Test
    fun everyOldVersionMigratesToTheCurrentSchema() {
        for (version in 1..SetlistDatabase.VERSION) {
            helper.createDatabase(dbName, version).close()
            // Runs every migration from `version` up and validates the result
            // against the current exported schema.
            helper.runMigrationsAndValidate(dbName, SetlistDatabase.VERSION, true, *Migrations.ALL).close()
            InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(dbName)
        }
    }

    @Test
    fun thereIsOneMigrationPerVersionStep() {
        val steps = Migrations.ALL.map { it.startVersion to it.endVersion }.toSet()
        val expected = (1 until SetlistDatabase.VERSION).map { it to it + 1 }.toSet()
        assertEquals("Migrations.ALL must hold exactly one migration per version step", expected, steps)
    }

    @Test
    fun version1KeepsRowsWhenOpenedByRoom() {
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL(
                "INSERT INTO exercises (id, name, category, archived, restSeconds, createdAt) " +
                    "VALUES (1, 'Bench Press', 'CHEST', 0, NULL, 1000)",
            )
            db.execSQL("INSERT INTO exercise_columns (exerciseId, field, position) VALUES (1, 'WEIGHT', 0)")
            db.execSQL("INSERT INTO workouts (id, name, startedAt, finishedAt, note, routineId) VALUES (1, 'W', 1000, NULL, '', NULL)")
            db.execSQL("INSERT INTO workout_exercises (id, workoutId, exerciseId, position, note) VALUES (1, 1, 1, 0, '')")
            db.execSQL(
                "INSERT INTO sets (id, workoutExerciseId, position, done, weightKg, reps, autoMask) " +
                    "VALUES (1, 1, 0, 1, 62.5, 8, 0)",
            )
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(context, SetlistDatabase::class.java, dbName)
            .addMigrations(*Migrations.ALL)
            .build()
        try {
            room.openHelper.writableDatabase.query("SELECT weightKg, reps FROM sets WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(62.5, cursor.getDouble(0), 0.0)
                assertEquals(8, cursor.getInt(1))
            }
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }

    /**
     * Version 2 (PRD 4.10, M7): every routine made by version 1.0 keeps its name, its
     * exercises in order and its set counts, with no planned values; workouts and their
     * sets are untouched and carry no plan.
     */
    @Test
    fun version1To2KeepsRoutinesAndTheirSetCounts() {
        helper.createDatabase(dbName, 1).use { db ->
            for ((id, name) in listOf(1 to "Bench Press", 2 to "Squat", 3 to "Treadmill run")) {
                db.execSQL(
                    "INSERT INTO exercises (id, name, category, archived, restSeconds, createdAt) " +
                        "VALUES ($id, '$name', 'OTHER', 0, NULL, 1000)",
                )
            }
            db.execSQL("INSERT INTO exercise_columns (exerciseId, field, position) VALUES (1, 'WEIGHT', 0), (1, 'REPS', 1)")
            db.execSQL("INSERT INTO exercise_columns (exerciseId, field, position) VALUES (2, 'WEIGHT', 0), (2, 'REPS', 1)")
            db.execSQL("INSERT INTO exercise_columns (exerciseId, field, position) VALUES (3, 'DISTANCE', 0), (3, 'DURATION', 1), (3, 'SPEED', 2)")

            db.execSQL("INSERT INTO routines (id, name, position, createdAt) VALUES (4, 'Push day', 0, 111)")
            db.execSQL("INSERT INTO routines (id, name, position, createdAt) VALUES (9, 'Legs and a run', 1, 222)")
            db.execSQL("INSERT INTO routines (id, name, position, createdAt) VALUES (10, 'Empty', 2, 333)")
            // Ids with gaps and positions out of id order, as after edits in the app.
            db.execSQL("INSERT INTO routine_exercises (id, routineId, exerciseId, position, setCount) VALUES (7, 4, 1, 1, 4)")
            db.execSQL("INSERT INTO routine_exercises (id, routineId, exerciseId, position, setCount) VALUES (8, 4, 2, 0, 1)")
            db.execSQL("INSERT INTO routine_exercises (id, routineId, exerciseId, position, setCount) VALUES (12, 9, 2, 0, 20)")
            db.execSQL("INSERT INTO routine_exercises (id, routineId, exerciseId, position, setCount) VALUES (15, 9, 3, 1, 3)")
            // Counts the app never stores, as an edited backup could have brought in.
            db.execSQL("INSERT INTO routine_exercises (id, routineId, exerciseId, position, setCount) VALUES (16, 9, 1, 2, 0)")
            db.execSQL("INSERT INTO routine_exercises (id, routineId, exerciseId, position, setCount) VALUES (17, 9, 1, 3, 99)")

            // A finished workout started from a routine, and a workout in progress with typed values.
            db.execSQL("INSERT INTO workouts (id, name, startedAt, finishedAt, note, routineId) VALUES (1, 'Push day', 1000, 5000, 'n', 4)")
            db.execSQL("INSERT INTO workouts (id, name, startedAt, finishedAt, note, routineId) VALUES (2, 'Live', 9000, NULL, '', 9)")
            db.execSQL("INSERT INTO workout_exercises (id, workoutId, exerciseId, position, note) VALUES (1, 1, 1, 0, 'card')")
            db.execSQL("INSERT INTO workout_exercises (id, workoutId, exerciseId, position, note) VALUES (2, 2, 3, 0, '')")
            db.execSQL(
                "INSERT INTO sets (id, workoutExerciseId, position, done, completedAt, weightKg, reps, autoMask, prType) " +
                    "VALUES (1, 1, 0, 1, 4000, 62.5, 8, 0, 'WEIGHT')",
            )
            db.execSQL(
                "INSERT INTO sets (id, workoutExerciseId, position, done, distanceM, durationS, speedMps, autoMask) " +
                    "VALUES (2, 2, 0, 0, 1000.0, 300.0, 3.3333333333333335, 16)",
            )
            db.execSQL("INSERT INTO sets (id, workoutExerciseId, position, done, autoMask) VALUES (3, 2, 1, 0, 0)")
            db.execSQL("INSERT INTO settings (key, value) VALUES ('default_rest_seconds', '120')")
        }

        fun rows(db: androidx.sqlite.db.SupportSQLiteDatabase, sql: String): List<List<Any?>> {
            val out = ArrayList<List<Any?>>()
            db.query(sql).use { c ->
                while (c.moveToNext()) {
                    out.add((0 until c.columnCount).map { i ->
                        when (c.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> null
                            android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                            else -> c.getString(i)
                        }
                    })
                }
            }
            return out
        }

        helper.runMigrationsAndValidate(dbName, 2, true, Migrations.MIGRATION_1_2).use { db ->
            assertEquals(
                listOf(listOf(4L, "Push day", 0L, 111L), listOf(9L, "Legs and a run", 1L, 222L), listOf(10L, "Empty", 2L, 333L)),
                rows(db, "SELECT id, name, position, createdAt FROM routines ORDER BY id"),
            )
            assertEquals(
                listOf(
                    listOf(7L, 4L, 1L, 1L), listOf(8L, 4L, 2L, 0L), listOf(12L, 9L, 2L, 0L),
                    listOf(15L, 9L, 3L, 1L), listOf(16L, 9L, 1L, 2L), listOf(17L, 9L, 1L, 3L),
                ),
                rows(db, "SELECT id, routineId, exerciseId, position FROM routine_exercises ORDER BY id"),
            )
            // One row per set, numbered from 0, in place of the set count (0 and 99 become 1 and 20).
            assertEquals(
                listOf(listOf(7L, 4L, 0L, 3L), listOf(8L, 1L, 0L, 0L), listOf(12L, 20L, 0L, 19L), listOf(15L, 3L, 0L, 2L), listOf(16L, 1L, 0L, 0L), listOf(17L, 20L, 0L, 19L)),
                rows(db, "SELECT routineExerciseId, COUNT(*), MIN(position), MAX(position) FROM routine_sets GROUP BY routineExerciseId ORDER BY routineExerciseId"),
            )
            assertEquals(
                listOf(listOf(49L, 49L)),
                rows(db, "SELECT COUNT(*), COUNT(DISTINCT routineExerciseId || '/' || position) FROM routine_sets"),
            )
            // No planned values anywhere.
            assertEquals(
                listOf(listOf(0L)),
                rows(
                    db,
                    "SELECT COUNT(*) FROM routine_sets WHERE weightKg IS NOT NULL OR reps IS NOT NULL OR distanceM IS NOT NULL " +
                        "OR durationS IS NOT NULL OR speedMps IS NOT NULL OR inclinePct IS NOT NULL OR rpe IS NOT NULL OR autoMask != 0",
                ),
            )
            // Workouts and sets are as they were, and no set has a plan.
            assertEquals(
                listOf(listOf(1L, "Push day", 1000L, 5000L, "n", 4L), listOf(2L, "Live", 9000L, null, "", 9L)),
                rows(db, "SELECT id, name, startedAt, finishedAt, note, routineId FROM workouts ORDER BY id"),
            )
            assertEquals(
                listOf(
                    listOf(1L, 1L, 0L, 1L, 4000L, 62.5, 8L, null, null, null, null, null, 0L, "WEIGHT"),
                    listOf(2L, 2L, 0L, 0L, null, null, null, 1000.0, 300.0, 3.3333333333333335, null, null, 16L, null),
                    listOf(3L, 2L, 1L, 0L, null, null, null, null, null, null, null, null, 0L, null),
                ),
                rows(
                    db,
                    "SELECT id, workoutExerciseId, position, done, completedAt, weightKg, reps, distanceM, durationS, speedMps, " +
                        "inclinePct, rpe, autoMask, prType FROM sets ORDER BY id",
                ),
            )
            assertEquals(
                listOf(listOf(3L)),
                rows(
                    db,
                    "SELECT COUNT(*) FROM sets WHERE planWeightKg IS NULL AND planReps IS NULL AND planDistanceM IS NULL " +
                        "AND planDurationS IS NULL AND planSpeedMps IS NULL AND planInclinePct IS NULL AND planRpe IS NULL AND planAutoMask = 0",
                ),
            )
            assertEquals(listOf(listOf("default_rest_seconds", "120")), rows(db, "SELECT key, value FROM settings"))
            assertEquals(emptyList<List<Any?>>(), rows(db, "PRAGMA foreign_key_check"))
            // New routine exercises get ids above the ones in use.
            db.execSQL("INSERT INTO routine_exercises (routineId, exerciseId, position) VALUES (10, 1, 0)")
            assertEquals(listOf(listOf(18L)), rows(db, "SELECT MAX(id) FROM routine_exercises"))
        }

        // The app itself reads the migrated routines: same exercises, same order, same set counts.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(context, SetlistDatabase::class.java, dbName)
            .addMigrations(*Migrations.ALL)
            .build()
        try {
            kotlinx.coroutines.runBlocking {
                val routines = RoutineRepository(room, app.setlist.FakeClock())
                val push = routines.get(4)!!
                assertEquals("Push day", push.name)
                assertEquals(listOf("Squat" to 1, "Bench Press" to 4), push.exercises.map { it.name to it.setCount })
                val legs = routines.get(9)!!
                assertEquals(
                    listOf("Squat" to 20, "Treadmill run" to 3, "Bench Press" to 1, "Bench Press" to 20),
                    legs.exercises.map { it.name to it.setCount },
                )
                assertTrue(legs.exercises.all { e -> e.sets.all { it.values.isEmpty && it.autoMask == 0 } })
                // The workout in progress is still there with what was typed.
                val workouts = WorkoutRepository(room, app.setlist.FakeClock())
                val live = workouts.getWorkout(workouts.getActiveWorkout()!!.id)!!
                assertEquals(1000.0, live.exercises.single().sets[0].values.distanceM!!, 0.0)
                assertEquals(2, live.exercises.single().sets.size)
                // Deleting a routine takes its sets with it (the rebuilt tables are linked).
                routines.delete(9)
            }
            room.openHelper.writableDatabase.query("SELECT COUNT(*) FROM routine_sets").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(5, c.getInt(0))
            }
        } finally {
            room.close()
            context.deleteDatabase(dbName)
        }
    }
}
