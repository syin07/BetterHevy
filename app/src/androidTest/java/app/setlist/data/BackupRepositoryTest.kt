package app.setlist.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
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

    // The version 1 sample has two routine exercises with 4 and 3 sets: 7 routine sets.
    private val EXPECTED_V1_COUNTS = mapOf(
        "exercises" to 67, "exercise_columns" to 119, "workouts" to 3, "workout_exercises" to 2,
        "sets" to 3, "routines" to 1, "routine_exercises" to 2, "routine_sets" to 7, "settings" to 3,
    )
    private val EXPECTED_V2_COUNTS = EXPECTED_V1_COUNTS + ("routine_sets" to 5)

    private val TABLE_NAMES = listOf(
        "exercises", "exercise_columns", "workouts", "workout_exercises", "sets", "routines", "routine_exercises",
        "routine_sets", "settings",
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
        // A row of the workout in progress with the plan it was started with, every plan column set.
        sql(
            db,
            "INSERT INTO sets (workoutExerciseId, position, done, weightKg, reps, autoMask, planWeightKg, planReps, planDistanceM, " +
                "planDurationS, planSpeedMps, planInclinePct, planRpe, planAutoMask) " +
                "VALUES (2, 0, 0, 1e-7, 3, 0, 42.637682, 9, 1609.344, 754.5, 2.1330271703114647, 0.5, 9.5, 16)",
        )
        sql(db, "INSERT INTO routines (name, position, createdAt) VALUES (?, 0, 77)", "Push 💪$tag")
        sql(db, "INSERT INTO routine_exercises (routineId, exerciseId, position) VALUES (1, $a, 0)")
        sql(db, "INSERT INTO routine_exercises (routineId, exerciseId, position) VALUES (1, $b, 1)")
        // Planned values: every column set on one row, an empty row, and a calculated speed.
        sql(
            db,
            "INSERT INTO routine_sets (routineExerciseId, position, weightKg, reps, distanceM, durationS, speedMps, inclinePct, rpe, autoMask) " +
                "VALUES (1, 0, 61.23496995, 8, 5000.5, 1800.25, 2.7777777777777777, 1.5, 8.5, 16)",
        )
        sql(db, "INSERT INTO routine_sets (routineExerciseId, position, autoMask) VALUES (1, 1, 0)")
        sql(db, "INSERT INTO routine_sets (routineExerciseId, position, weightKg, reps, autoMask) VALUES (1, 2, 102.5, 5, 0)")
        sql(db, "INSERT INTO routine_sets (routineExerciseId, position, reps, autoMask) VALUES (2, 0, 12, 0)")
        sql(db, "INSERT INTO routine_sets (routineExerciseId, position, weightKg, autoMask) VALUES (2, 1, 1e-7, 0)")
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
        assertEquals(TABLE_NAMES, (doc["tables"] as JsonObject).keys.toList())
        assertEquals("2", (doc["version"] as JsonPrimitive).content)
        assertEquals("2", (doc["schemaVersion"] as JsonPrimitive).content)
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
            "routine set without parent" to rowEdit("routine_sets", 0) { it + ("routineExerciseId" to JsonPrimitive(999)) },
            "routine_sets missing" to JsonObject(good + ("tables" to JsonObject((good["tables"] as JsonObject) - "routine_sets"))).toString().toByteArray(),
            "plan column missing" to rowEdit("sets", 0) { it - "planReps" },
            "plan mask missing" to rowEdit("sets", 0) { it - "planAutoMask" },
            "planned value of the wrong type" to rowEdit("routine_sets", 0) { it + ("weightKg" to JsonPrimitive("60")) },
            "fractional planned reps" to rowEdit("routine_sets", 0) { it + ("reps" to JsonPrimitive(7.5)) },
            "duplicate routine set" to tableEdit("routine_sets") { it + it.first() },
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
        fun withVersion(v: String) = text.replace("\"version\":2,", "\"version\":$v,").also { assertTrue(it != text) }.toByteArray()
        assertEquals(ImportResult.NewerVersion(1000, 2), import(targetBackup, withVersion("1e3")))
        assertEquals(ImportResult.NewerVersion(Int.MAX_VALUE, 2), import(targetBackup, withVersion("99999999999999999999999")))
        assertEquals(ImportResult.NewerVersion(Int.MAX_VALUE, 2), import(targetBackup, withVersion("3000000000")))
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
        // Routines keep their exercises and set counts and have no planned values (PRD 4.10).
        assertEquals(listOf(listOf<Any?>(1L, 1L, 1L, 0L), listOf<Any?>(2L, 1L, 2L, 1L)), d.getValue("routine_exercises"))
        val routineSets = d.getValue("routine_sets")
        assertEquals(
            listOf(1L to 0L, 1L to 1L, 1L to 2L, 1L to 3L, 2L to 0L, 2L to 1L, 2L to 2L),
            routineSets.map { it[1] to it[2] },
        )
        assertTrue(routineSets.all { row -> row.subList(3, 10).all { it == null } && row[10] == 0L })
        // No set of a version 1 file has a plan.
        assertTrue(d.getValue("sets").all { row -> row.subList(14, 21).all { it == null } && row[21] == 0L })
        val routine = runBlocking { RoutineRepository(target, clock).routines.first().single() }
        assertEquals("Push 💪", routine.name)
        assertEquals(listOf(4, 3), routine.exercises.map { it.setCount })
        assertTrue(routine.exercises.all { e -> e.sets.all { it.values.isEmpty } })
    }

    /** A version 1 file is still checked as strictly as before. */
    @Test
    fun damagedVersion1FilesChangeNothing() {
        val v1 = parse(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context
                .assets.open("backup/setlist-backup-v1.json").use { it.readBytes() },
        )
        seedFull(target, " keep")
        val before = dump(target)
        fun tableEdit(name: String, edit: (List<JsonElement>) -> List<JsonElement>): ByteArray {
            val tables = v1["tables"] as JsonObject
            val newTables = JsonObject(tables.mapValues { (k, v) -> if (k == name) JsonArray(edit((v as JsonArray).toList())) else v })
            return JsonObject(v1 + ("tables" to newTables)).toString().toByteArray()
        }
        fun rowEdit(table: String, index: Int, edit: (Map<String, JsonElement>) -> Map<String, JsonElement>) =
            tableEdit(table) { rows -> rows.mapIndexed { i, r -> if (i == index) JsonObject(edit((r as JsonObject))) else r } }
        val cases = mapOf(
            "set count missing" to rowEdit("routine_exercises", 1) { it - "setCount" },
            "set count text" to rowEdit("routine_exercises", 1) { it + ("setCount" to JsonPrimitive("3")) },
            "set count fractional" to rowEdit("routine_exercises", 1) { it + ("setCount" to JsonPrimitive(2.5)) },
            "set count null" to rowEdit("routine_exercises", 1) { it + ("setCount" to JsonNull) },
            "routine exercise not an object" to tableEdit("routine_exercises") { it + JsonPrimitive(1) },
            "routine exercise without id" to rowEdit("routine_exercises", 0) { it - "id" },
            "set not an object" to tableEdit("sets") { it + JsonPrimitive("x") },
            "set column missing" to rowEdit("sets", 0) { it - "autoMask" },
            "routine_exercises missing" to JsonObject(v1 + ("tables" to JsonObject((v1["tables"] as JsonObject) - "routine_exercises"))).toString().toByteArray(),
            "bad parent" to rowEdit("routine_exercises", 0) { it + ("exerciseId" to JsonPrimitive(99999)) },
        )
        for ((label, bytes) in cases) {
            val r = import(targetBackup, bytes)
            assertTrue("$label: $r", r is ImportResult.Invalid)
            assertEquals(label, before, dump(target))
        }
        val r = import(targetBackup, rowEdit("routine_exercises", 1) { it - "setCount" }) as ImportResult.Invalid
        assertEquals("The backup file is damaged (routine_exercises row 2).", r.reason)
        // Set counts the app never wrote are brought into 1 to 20, as the database migration does.
        val odd = tableEdit("routine_exercises") { rows ->
            rows.mapIndexed { i, row -> JsonObject((row as JsonObject) + ("setCount" to JsonPrimitive(if (i == 0) 0 else 500))) }
        }
        assertTrue(import(targetBackup, odd) is ImportResult.Success)
        assertEquals(listOf(1, 20), runBlocking { RoutineRepository(target, clock).routines.first().single() }.exercises.map { it.setCount })
    }

    /** The committed version 2 file: a real export with planned values. Never edit it. */
    @Test
    fun frozenVersion2BackupImportsWithItsPlannedValues() {
        val bytes = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context
            .assets.open("backup/setlist-backup-v2.json").use { it.readBytes() }
        seedFull(target, " old")
        val result = import(targetBackup, bytes)
        assertEquals(ImportResult.Success(3, EXPECTED_V2_COUNTS.getValue("exercises")), result)
        val d = dump(target)
        assertEquals(EXPECTED_V2_COUNTS, d.mapValues { it.value.size })
        // routine_sets: id, routineExerciseId, position, weightKg, reps, distanceM, durationS, speedMps, inclinePct, rpe, autoMask
        assertEquals(
            listOf<Any?>(1L, 1L, 0L, 61.23496995, 8L, 5000.5, 1800.25, 2.7777777777777777, 1.5, 8.5, 16L),
            d.getValue("routine_sets")[0],
        )
        assertEquals(listOf<Any?>(2L, 1L, 1L, null, null, null, null, null, null, null, 0L), d.getValue("routine_sets")[1])
        // The plan of the workout in progress.
        assertEquals(
            listOf<Any?>(42.637682, 9L, 1609.344, 754.5, 2.1330271703114647, 0.5, 9.5, 16L),
            d.getValue("sets")[2].subList(14, 22),
        )
        val routine = runBlocking { RoutineRepository(target, clock).routines.first().single() }
        assertEquals(listOf(3, 2), routine.exercises.map { it.setCount })
        assertEquals(61.23496995, routine.exercises[0].sets[0].values.weightKg!!, 0.0)
        assertEquals(8, routine.exercises[0].sets[0].values.reps)
        // The file is exactly what this version writes for that data.
        assertEquals(withoutExportedAt(parse(bytes)), withoutExportedAt(parse(exportBytes(targetBackup))))
    }

    @Test
    fun exportThenImportRestoresPlannedValues() = runBlocking {
        val exercises = ExerciseRepository(source, clock)
        val routines = RoutineRepository(source, clock)
        exercises.seedBuiltInsIfNeeded()
        val bench = exercises.create("Plan Bench", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        val run = exercises.create(
            "Plan Run", Category.CARDIO,
            listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED),
        )!!
        fun set(v: SetValues) = RoutineSet(values = v)
        val id = routines.create(
            "Planned",
            listOf(
                RoutineEntry(bench, listOf(set(SetValues(weightKg = 60.0, reps = 8)), set(SetValues.EMPTY))),
                RoutineEntry(run, listOf(set(SetValues(distanceM = 1000.0, durationS = 300.0)))),
            ),
        )!!
        // A removed column's planned values travel too.
        exercises.setColumns(bench, listOf(FieldType.REPS))
        val before = routines.get(id)!!

        assertTrue(import(targetBackup, exportBytes(sourceBackup)) is ImportResult.Success)
        val restored = RoutineRepository(target, clock)
        assertEquals(before, restored.get(id))
        assertEquals(dump(source).getValue("routine_sets"), dump(target).getValue("routine_sets"))
        ExerciseRepository(target, clock).setColumns(bench, listOf(FieldType.WEIGHT, FieldType.REPS))
        assertEquals(
            listOf(SetValues(weightKg = 60.0, reps = 8), SetValues.EMPTY),
            restored.get(id)!!.exercises[0].sets.map { it.values },
        )
        val interval = restored.get(id)!!.exercises[1].sets.single()
        assertEquals(12.0, interval.values.speedMps!! * 3.6, 1e-9)
        assertEquals(1 shl FieldType.SPEED.ordinal, interval.autoMask)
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
        val bytes = JsonObject(good + ("version" to JsonPrimitive(3))).toString().toByteArray()
        assertEquals(ImportResult.NewerVersion(3, 2), import(targetBackup, bytes))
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
