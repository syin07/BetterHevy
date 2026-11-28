package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.data.db.SetlistDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {
    private lateinit var source: SetlistDatabase
    private lateinit var target: SetlistDatabase
    private val clock = FakeClock()
    private lateinit var sourceBackup: BackupRepository
    private lateinit var targetBackup: BackupRepository

    private val EXPECTED_V1_COUNTS = mapOf(
        "exercises" to 67, "exercise_columns" to 119, "workouts" to 3, "workout_exercises" to 2,
        "sets" to 3, "routines" to 1, "routine_exercises" to 2, "settings" to 3,
    )

    @Before
    fun setUp() {
        source = TestSupport.inMemoryDatabase()
        target = TestSupport.inMemoryDatabase()
        sourceBackup = BackupRepository(source, clock)
        targetBackup = BackupRepository(target, clock)
    }

    @After
    fun tearDown() {
        source.close()
        target.close()
    }

    private fun sql(db: SetlistDatabase, statement: String, vararg args: Any?) {
        db.openHelper.writableDatabase.execSQL(statement, args)
    }

    /** Every table and every column carries non-default data. */
    private fun seedFull(db: SetlistDatabase, tag: String = "") = runBlocking {
        ExerciseRepository(db, clock).seedBuiltInsIfNeeded()
        sql(db, "UPDATE exercises SET name = ? WHERE id = 1", "Renamed built-in$tag \"q\"")
        sql(db, "INSERT INTO exercises (name, category, archived, restSeconds, createdAt) VALUES (?, 'CHEST', 1, 45, 5)", "Archivé 日本語 🏋$tag")
        sql(db, "INSERT INTO exercises (name, category, archived, restSeconds, createdAt) VALUES (?, 'LEGS', 0, 0, -6)", "Line\nbreak\ttab$tag")
        val a = 1
        val b = 2
        sql(db, "INSERT INTO workouts (name, startedAt, finishedAt, note, routineId) VALUES (?, 1000, 5000, ?, 3)", "Done \"w\"$tag", "note\nwith \"quotes\" и эмодзи 😀")
        sql(db, "INSERT INTO workouts (name, startedAt, finishedAt, note, routineId) VALUES ('Active', 9000, NULL, '', NULL)")
        // A Long above 2^53 and a negative Long must survive exactly.
        sql(db, "INSERT INTO workouts (name, startedAt, finishedAt, note, routineId) VALUES ('Big', ?, ?, '', -7)", Long.MAX_VALUE - 1, Long.MAX_VALUE)
        sql(db, "INSERT INTO workout_exercises (workoutId, exerciseId, position, note) VALUES (1, $a, 0, 'ex note')")
        sql(db, "INSERT INTO workout_exercises (workoutId, exerciseId, position, note) VALUES (2, $b, 0, '')")
        sql(
            db,
            "INSERT INTO sets (workoutExerciseId, position, done, completedAt, weightKg, reps, distanceM, durationS, speedMps, inclinePct, rpe, autoMask, prType) " +
                "VALUES (1, 0, 1, 4000, 61.23496995, 8, 5000.5, 1800.25, 2.7777777777777777, 1.5, 8.5, 5, 'WEIGHT')",
        )
        sql(db, "INSERT INTO sets (workoutExerciseId, position, done, autoMask) VALUES (1, 1, 0, 0)")
        sql(db, "INSERT INTO sets (workoutExerciseId, position, done, weightKg, reps, autoMask) VALUES (2, 0, 0, 1e-7, 3, 0)")
        sql(db, "INSERT INTO routines (name, position, createdAt) VALUES (?, 0, 77)", "Push 💪$tag")
        sql(db, "INSERT INTO routine_exercises (routineId, exerciseId, position, setCount) VALUES (1, $a, 0, 4)")
        sql(db, "INSERT INTO routine_exercises (routineId, exerciseId, position, setCount) VALUES (1, $b, 1, 3)")
        sql(db, "INSERT INTO settings (key, value) VALUES ('default_rest_seconds', '120')")
        sql(db, "INSERT INTO settings (key, value) VALUES ('odd', ?)", "v\"\\\n日本")
        // Columns, beyond whatever the built-ins have.
        sql(db, "INSERT OR REPLACE INTO exercise_columns (exerciseId, field, position) VALUES (3, 'WEIGHT', 0)")
        sql(db, "INSERT OR REPLACE INTO exercise_columns (exerciseId, field, position) VALUES (3, 'REPS', 1)")
    }

    private fun dump(db: SetlistDatabase): Map<String, List<List<Any?>>> {
        val sdb = db.openHelper.writableDatabase
        return BackupFormat.TABLES.associate { t ->
            val order = t.primaryKey.joinToString(",") { "\"$it\"" }
            val rows = ArrayList<List<Any?>>()
            sdb.query("SELECT * FROM \"${t.name}\" ORDER BY $order").use { c ->
                while (c.moveToNext()) {
                    rows.add(
                        (0 until c.columnCount).map { i ->
                            when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> null
                                android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                                else -> c.getString(i)
                            }
                        },
                    )
                }
            }
            t.name to rows
        }
    }

    private fun exportBytes(repo: BackupRepository): ByteArray {
        val out = ByteArrayOutputStream()
        runBlocking { repo.export(out) }
        return out.toByteArray()
    }

    private fun import(repo: BackupRepository, bytes: ByteArray): ImportResult =
        runBlocking { repo.import(ByteArrayInputStream(bytes)) }

    private fun parse(bytes: ByteArray) = Json.parseToJsonElement(String(bytes, Charsets.UTF_8)) as JsonObject

    private fun withoutExportedAt(o: JsonObject) = JsonObject(o.filterKeys { it != "exportedAt" })

    @Test
    fun roundTripRestoresEveryRow() {
        seedFull(source)
        val before = dump(source)
        // Guard that the seed really exercises every table.
        for ((name, rows) in before) assertTrue("$name is empty", rows.isNotEmpty())

        val bytes = exportBytes(sourceBackup)
        val result = import(targetBackup, bytes)
        assertEquals(ImportResult.Success(3, before.getValue("exercises").size), result)

        assertEquals(before, dump(target))
        val sixtyOne = (dump(target).getValue("sets")[0][5] as Double)
        assertEquals(61.23496995.toBits(), sixtyOne.toBits())

        val again = exportBytes(targetBackup)
        assertEquals(withoutExportedAt(parse(bytes)), withoutExportedAt(parse(again)))

        val doc = parse(bytes)
        assertEquals("setlist-backup", (doc["format"] as JsonPrimitive).content)
        assertEquals(listOf("exercises", "exercise_columns", "workouts", "workout_exercises", "sets", "routines", "routine_exercises", "settings"), (doc["tables"] as JsonObject).keys.toList())
    }

    @Test
    fun importReplacesExistingData() {
        seedFull(source)
        seedFull(target, " other")
        sql(target, "INSERT INTO routines (name, position, createdAt) VALUES ('Extra', 5, 1)")
        val expected = dump(source)
        assertEquals(ImportResult.Success(3, expected.getValue("exercises").size), import(targetBackup, exportBytes(sourceBackup)))
        assertEquals(expected, dump(target))

        val maxId = expected.getValue("workouts").maxOf { it[0] as Long }
        sql(target, "INSERT INTO workouts (name, startedAt, finishedAt, note) VALUES ('New', 1, 2, '')")
        val newId = target.openHelper.writableDatabase.query("SELECT MAX(id) FROM workouts").use { it.moveToFirst(); it.getLong(0) }
        assertTrue(newId > maxId)
    }

    @Test
    fun invalidInputsChangeNothing() {
        seedFull(source)
        val good = parse(exportBytes(sourceBackup))
        seedFull(target, " keep")
        val before = dump(target)

        fun tableEdit(name: String, edit: (List<JsonElement>) -> List<JsonElement>): ByteArray {
            val tables = good["tables"] as JsonObject
            val newTables = JsonObject(tables.mapValues { (k, v) -> if (k == name) JsonArray(edit((v as JsonArray).toList())) else v })
            return JsonObject(good + ("tables" to newTables)).toString().toByteArray()
        }
        fun rowEdit(table: String, index: Int, edit: (Map<String, JsonElement>) -> Map<String, JsonElement>) =
            tableEdit(table) { rows -> rows.mapIndexed { i, r -> if (i == index) JsonObject(edit((r as JsonObject))) else r } }

        val cases = mapOf(
            "empty" to ByteArray(0),
            "not json" to "hello".toByteArray(),
            "array" to "[1,2]".toByteArray(),
            "invalid utf8" to byteArrayOf(0xC3.toByte(), 0x28),
            "wrong format" to JsonObject(good + ("format" to JsonPrimitive("other"))).toString().toByteArray(),
            "missing version" to JsonObject(good - "version").toString().toByteArray(),
            "version text" to JsonObject(good + ("version" to JsonPrimitive("1"))).toString().toByteArray(),
            "table missing" to JsonObject(good + ("tables" to JsonObject((good["tables"] as JsonObject) - "sets"))).toString().toByteArray(),
            "column missing" to rowEdit("exercises", 0) { it - "name" },
            "null in required" to rowEdit("exercises", 0) { it + ("name" to JsonNull) },
            "wrong type" to rowEdit("exercises", 0) { it + ("name" to JsonPrimitive(5)) },
            "wrong bool type" to rowEdit("sets", 0) { it + ("done" to JsonPrimitive("true")) },
            "fractional integer" to rowEdit("sets", 0) { it + ("reps" to JsonPrimitive(1.5)) },
            "unknown category" to rowEdit("exercises", 0) { it + ("category" to JsonPrimitive("NOPE")) },
            "unknown field" to rowEdit("exercise_columns", 0) { it + ("field" to JsonPrimitive("NOPE")) },
            "set without parent" to rowEdit("sets", 0) { it + ("workoutExerciseId" to JsonPrimitive(999)) },
            "duplicate keys" to tableEdit("workouts") { it + it.first() },
            "duplicate names" to rowEdit("exercises", 1) { it + ("name" to ((good["tables"] as JsonObject)["exercises"] as JsonArray)[0].let { e -> (e as JsonObject)["name"]!! }) },
            "two active" to rowEdit("workouts", 0) { it + ("finishedAt" to JsonNull) },
            "bad routine_exercises.routineId" to rowEdit("routine_exercises", 0) { it + ("routineId" to JsonPrimitive(999)) },
            "bad workout_exercises.exerciseId" to rowEdit("workout_exercises", 0) { it + ("exerciseId" to JsonPrimitive(99999)) },
            "int out of range" to rowEdit("sets", 0) { it + ("reps" to JsonPrimitive(Int.MAX_VALUE.toLong() + 1)) },
            "version 0" to JsonObject(good + ("version" to JsonPrimitive(0))).toString().toByteArray(),
            "version negative" to JsonObject(good + ("version" to JsonPrimitive(-3))).toString().toByteArray(),
        )
        for ((label, bytes) in cases) {
            val r = import(targetBackup, bytes)
            assertTrue("$label: $r", r is ImportResult.Invalid)
            assertEquals(label, before, dump(target))
        }
        val whole = exportBytes(sourceBackup)
        val truncated = import(targetBackup, whole.copyOf(whole.size / 2))
        assertTrue(truncated is ImportResult.Invalid)
        assertEquals(before, dump(target))

        val r = import(targetBackup, tableEdit("sets") { it + (it.first() as JsonObject) }) as ImportResult.Invalid
        assertEquals("The backup file is damaged (sets row 4).", r.reason)
    }

    @Test
    fun unknownExtraFieldsAreIgnored() {
        seedFull(source)
        val good = parse(exportBytes(sourceBackup))
        val bytes = JsonObject(good + ("extra" to JsonPrimitive(1))).toString().toByteArray()
        assertTrue(import(targetBackup, bytes) is ImportResult.Success)
        assertEquals(dump(source), dump(target))
    }

    @Test
    fun oddlyWrittenNewerVersionsAreNewer() {
        seedFull(source)
        seedFull(target, " keep")
        val before = dump(target)
        val text = String(exportBytes(sourceBackup), Charsets.UTF_8)
        fun withVersion(v: String) = text.replace("\"version\":1,", "\"version\":$v,").also { assertTrue(it != text) }.toByteArray()
        assertEquals(ImportResult.NewerVersion(1000, 1), import(targetBackup, withVersion("1e3")))
        assertEquals(ImportResult.NewerVersion(Int.MAX_VALUE, 1), import(targetBackup, withVersion("99999999999999999999999")))
        assertEquals(ImportResult.NewerVersion(Int.MAX_VALUE, 1), import(targetBackup, withVersion("3000000000")))
        assertEquals(before, dump(target))
    }

    /** The committed v1 file must keep importing whatever happens to the schema. Never edit it. */
    @Test
    fun frozenVersion1BackupStillImports() {
        val bytes = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context
            .assets.open("backup/setlist-backup-v1.json").use { it.readBytes() }
        seedFull(target, " old")
        val result = import(targetBackup, bytes)
        assertTrue("$result", result is ImportResult.Success)
        val d = dump(target)
        assertEquals(EXPECTED_V1_COUNTS, d.mapValues { it.value.size })
        assertEquals(ImportResult.Success(3, EXPECTED_V1_COUNTS.getValue("exercises")), result)
        val workouts = d.getValue("workouts")
        assertEquals(Long.MAX_VALUE - 1, workouts[2][2])
        assertEquals(Long.MAX_VALUE, workouts[2][3])
        assertEquals(61.23496995.toBits(), (d.getValue("sets")[0][5] as Double).toBits())
        assertEquals("Done \"w\"", workouts[0][1])
        assertTrue(d.getValue("settings").any { it[0] == "default_rest_seconds" && it[1] == "120" })
    }

    private val localSettings = mapOf(
        "skip_day_last_posted" to "2026-01-02",
        "skip_day_last_evaluated" to "2026-01-03",
        "notification_permission_asked" to "1",
        "rest_ends_at" to "1750000090000",
        "rest_total_seconds" to "90",
    )

    private fun setLocal(db: SetlistDatabase, values: Map<String, String>) {
        for ((k, v) in values) sql(db, "INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)", k, v)
    }

    private fun storedLocal(db: SetlistDatabase): Map<String, String> =
        dump(db).getValue("settings").filter { it[0] in localSettings.keys }.associate { it[0] as String to it[1] as String }

    @Test
    fun exportLeavesDeviceLocalKeysOut() {
        seedFull(source)
        setLocal(source, localSettings)
        val text = String(exportBytes(sourceBackup), Charsets.UTF_8)
        for (key in localSettings.keys) assertFalse(key, text.contains(key))
        assertTrue(text.contains("default_rest_seconds"))
    }

    @Test
    fun importIgnoresDeviceLocalKeysInTheFileAndKeepsThisPhonesValues() {
        seedFull(source)
        val text = String(exportBytes(sourceBackup), Charsets.UTF_8)
        val extra = localSettings.entries.joinToString(",") { "{\"key\":\"${it.key}\",\"value\":\"from-file\"}" }
        val edited = text.replace("\"settings\":[", "\"settings\":[$extra,")
        assertTrue(edited != text)
        val mine = mapOf(
            "skip_day_last_posted" to "2027-05-06",
            "skip_day_last_evaluated" to "2027-05-07",
            "notification_permission_asked" to "1",
            "rest_ends_at" to "1760000000000",
            "rest_total_seconds" to "120",
        )
        setLocal(target, mine)
        assertTrue(import(targetBackup, edited.toByteArray()) is ImportResult.Success)
        assertEquals(mine, storedLocal(target))
    }

    @Test
    fun importKeepsThisPhonesDeviceLocalValuesWhenTheFileHasNone() {
        seedFull(source)
        setLocal(target, localSettings)
        assertTrue(import(targetBackup, exportBytes(sourceBackup)) is ImportResult.Success)
        assertEquals(localSettings, storedLocal(target))
        // Nothing appears that this phone did not have.
        val empty = TestSupport.inMemoryDatabase()
        try {
            assertTrue(import(BackupRepository(empty, clock), exportBytes(sourceBackup)) is ImportResult.Success)
            assertTrue(storedLocal(empty).isEmpty())
        } finally {
            empty.close()
        }
    }

    @Test
    fun newerVersionIsRefused() {
        seedFull(source)
        seedFull(target, " keep")
        val before = dump(target)
        val good = parse(exportBytes(sourceBackup))
        val bytes = JsonObject(good + ("version" to JsonPrimitive(2))).toString().toByteArray()
        assertEquals(ImportResult.NewerVersion(2, 1), import(targetBackup, bytes))
        assertEquals(before, dump(target))
    }

    @Test
    fun failureInsideTransactionRollsBack() {
        seedFull(source)
        seedFull(target, " keep")
        val before = dump(target)
        sql(target, "CREATE TEMP TRIGGER boom BEFORE INSERT ON sets BEGIN SELECT RAISE(ABORT, 'boom'); END")
        val result = import(targetBackup, exportBytes(sourceBackup))
        assertEquals(ImportResult.Invalid("The backup could not be restored."), result)
        assertEquals(before, dump(target))
    }

    @Test
    fun flowsUpdateAfterImport() = runBlocking {
        seedFull(source)
        val workouts = WorkoutRepository(target, clock)
        assertTrue(workouts.finishedWorkouts.first().isEmpty())
        val bytes = exportBytes(sourceBackup)
        val collected = async(Dispatchers.Default) {
            withTimeout(10_000) { workouts.finishedWorkouts.first { it.isNotEmpty() } }
        }
        delay(300)
        assertTrue(import(targetBackup, bytes) is ImportResult.Success)
        assertEquals(2, collected.await().size)
    }

    @Test
    fun explicitListMatchesTheSchema() {
        val sdb = source.openHelper.writableDatabase
        val actualTables = ArrayList<String>()
        sdb.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata','room_master_table')").use {
            while (it.moveToNext()) actualTables.add(it.getString(0))
        }
        assertEquals(BackupFormat.TABLES.map { it.name }.sorted(), actualTables.sorted())
        assertEquals(BackupFormat.TABLES.map { it.name }.sorted(), BackupFormat.DELETE_ORDER.sorted())
        for (t in BackupFormat.TABLES) {
            val actual = HashMap<String, Pair<String, Boolean>>()
            val pk = HashMap<Int, String>()
            sdb.query("PRAGMA table_info(\"${t.name}\")").use {
                while (it.moveToNext()) {
                    actual[it.getString(1)] = it.getString(2).uppercase() to (it.getInt(3) == 0)
                    if (it.getInt(5) > 0) pk[it.getInt(5)] = it.getString(1)
                }
            }
            val expected = t.columns.associate {
                val sqlType = when (it.type) {
                    BackupFormat.Type.LONG, BackupFormat.Type.INT, BackupFormat.Type.BOOL -> "INTEGER"
                    BackupFormat.Type.REAL -> "REAL"
                    BackupFormat.Type.TEXT -> "TEXT"
                }
                it.name to (sqlType to it.nullable)
            }
            assertEquals("columns of ${t.name}", expected, actual)
            assertEquals("primary key of ${t.name}", t.primaryKey, pk.toSortedMap().values.toList())
        }
    }
}
