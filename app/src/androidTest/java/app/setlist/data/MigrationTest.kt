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
}
