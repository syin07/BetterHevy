package app.setlist.data

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.setlist.core.Category
import app.setlist.core.Clock
import app.setlist.core.FieldType
import app.setlist.data.BackupFormat.Type
import app.setlist.data.db.SetlistDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import kotlin.coroutines.cancellation.CancellationException

sealed interface ImportResult {
    /** Everything was replaced. */
    data class Success(val workouts: Int, val exercises: Int) : ImportResult

    /** Not a Setlist backup, or damaged. [reason] is a short sentence for the user. Nothing was changed. */
    data class Invalid(val reason: String) : ImportResult

    /** Written by a newer version of the app. Nothing was changed. */
    data class NewerVersion(val fileVersion: Int, val supportedVersion: Int) : ImportResult
}

/**
 * Export and import of the whole database as one versioned JSON document
 * (PRD 4.9, decision 0009). Streams only; nothing here touches the network.
 * Import must run through the write queue with the active workout screen closed (see [import]).
 */
class BackupRepository(private val db: SetlistDatabase, private val clock: Clock) {

    /**
     * Writes the whole database as one JSON document (UTF-8) to [out]. Does not close it.
     * An [IOException] from [out] propagates to the caller. Safe to call from the main
     * thread: the encoding runs on `Dispatchers.Default` and the writing on `Dispatchers.IO`.
     */
    suspend fun export(out: OutputStream) {
        val tables = db.withTransaction {
            val sdb = db.openHelper.writableDatabase
            BackupFormat.TABLES.associate { it.name to readTable(sdb, it) }
        }
        val bytes = withContext(Dispatchers.Default) {
            val doc = buildJsonObject {
                put("format", FORMAT)
                put("version", VERSION)
                put("exportedAt", clock.nowMillis())
                put("schemaVersion", SetlistDatabase.VERSION)
                put("tables", JsonObject(tables))
            }
            doc.toString().toByteArray(StandardCharsets.UTF_8)
        }
        withContext(Dispatchers.IO) {
            out.write(bytes)
            out.flush()
        }
    }

    private fun readTable(sdb: SupportSQLiteDatabase, table: BackupFormat.Table): JsonArray {
        val where = if (table.name == "settings") " WHERE \"key\" NOT IN ($LOCAL_KEYS_SQL)" else ""
        val sql = "SELECT ${table.columnNames.joinToString(",") { "\"$it\"" }} FROM \"${table.name}\"$where " +
            "ORDER BY ${table.primaryKey.joinToString(",") { "\"$it\"" }}"
        val rows = ArrayList<JsonElement>()
        sdb.query(sql).use { c ->
            while (c.moveToNext()) {
                val row = LinkedHashMap<String, JsonElement>()
                table.columns.forEachIndexed { i, col ->
                    row[col.name] = if (c.isNull(i)) {
                        JsonNull
                    } else {
                        when (col.type) {
                            Type.LONG, Type.INT -> JsonPrimitive(c.getLong(i))
                            Type.REAL -> JsonPrimitive(c.getDouble(i))
                            Type.TEXT -> JsonPrimitive(c.getString(i))
                            Type.BOOL -> JsonPrimitive(c.getLong(i) != 0L)
                        }
                    }
                }
                rows.add(JsonObject(row))
            }
        }
        return JsonArray(rows)
    }

    /**
     * Reads a backup from [input] and replaces all current data, or changes nothing. Does not close it.
     *
     * Callers must run this through the app's write queue
     * (`container.writes.run { backup.import(stream) }`) and must close the active workout
     * screen first: writes still queued for the old data are addressed by row id and would
     * otherwise land on imported rows. Reading, parsing and checking run off the main thread.
     */
    suspend fun import(input: InputStream): ImportResult {
        val checked = withContext(Dispatchers.IO) { readAndCheck(input) }
        val data = when (checked) {
            is Checked.Failed -> return checked.result
            is Checked.Ok -> checked
        }
        return try {
            db.withTransaction {
                val sdb = db.openHelper.writableDatabase
                // This phone's own device-local settings survive the replacement.
                val local = ArrayList<Array<Any?>>()
                sdb.query("SELECT \"key\", \"value\" FROM settings WHERE \"key\" IN ($LOCAL_KEYS_SQL)").use { c ->
                    while (c.moveToNext()) local.add(arrayOf(c.getString(0), c.getString(1)))
                }
                for (name in BackupFormat.DELETE_ORDER) sdb.execSQL("DELETE FROM \"$name\"")
                for (table in BackupFormat.TABLES) {
                    val sql = "INSERT INTO \"${table.name}\" (${table.columnNames.joinToString(",") { "\"$it\"" }}) " +
                        "VALUES (${table.columnNames.joinToString(",") { "?" }})"
                    for (row in data.rows.getValue(table.name)) {
                        if (table.name == "settings" && row[0] in DEVICE_LOCAL_KEYS) continue
                        sdb.execSQL(sql, row)
                    }
                }
                for (row in local) sdb.execSQL("INSERT INTO settings (\"key\", \"value\") VALUES (?, ?)", row)
            }
            ImportResult.Success(data.rows.getValue("workouts").size, data.rows.getValue("exercises").size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ImportResult.Invalid("The backup could not be restored.")
        }
    }

    private sealed interface Checked {
        class Failed(val result: ImportResult) : Checked
        class Ok(val rows: Map<String, List<Array<Any?>>>) : Checked
    }

    private class Bad(val reason: String) : Exception(reason)

    private class NewerVersionSignal(val fileVersion: Int) : Exception()

    private fun invalid(reason: String): Checked = Checked.Failed(ImportResult.Invalid(reason))

    private fun damaged(table: String, index: Int) = Bad("The backup file is damaged ($table row ${index + 1}).")

    private fun readAndCheck(input: InputStream): Checked = try {
        readAndCheckUnguarded(input)
    } catch (e: OutOfMemoryError) {
        invalid(TOO_LARGE)
    }

    private fun readAndCheckUnguarded(input: InputStream): Checked {
        val root = try {
            Json.parseToJsonElement(readText(input))
        } catch (e: Bad) {
            return invalid(e.reason)
        } catch (e: IOException) {
            return invalid("The file could not be read.")
        } catch (e: Exception) {
            // Includes invalid UTF-8 and malformed JSON.
            return invalid(NOT_A_BACKUP)
        } catch (e: StackOverflowError) {
            return invalid(NOT_A_BACKUP)
        }
        return try {
            check(root)
        } catch (e: Bad) {
            invalid(e.reason)
        } catch (e: NewerVersionSignal) {
            Checked.Failed(ImportResult.NewerVersion(e.fileVersion, VERSION))
        }
    }

    /** Collects the bytes in one buffer and decodes it strictly, so the bytes are freed before parsing. */
    private class Bytes : ByteArrayOutputStream() {
        fun buffer(): ByteBuffer = ByteBuffer.wrap(buf, 0, count)
    }

    private fun readText(input: InputStream): String {
        val bytes = Bytes()
        val chunk = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) throw Bad(TOO_LARGE)
            bytes.write(chunk, 0, n)
        }
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(bytes.buffer()).toString()
    }

    private fun check(root: JsonElement): Checked {
        if (root !is JsonObject) throw Bad(NOT_A_BACKUP)
        val format = root["format"] as? JsonPrimitive
        if (format == null || !format.isString || format.content != FORMAT) throw Bad(NOT_A_BACKUP)
        val noVersion = Bad("The backup file has no valid version number.")
        val version = (root["version"] as? JsonPrimitive)?.takeIf { !it.isString }
            ?.content?.toBigDecimalOrNull() ?: throw noVersion
        // A positive number above ours is a newer file, however it is written (1e3, 99999999999999999999).
        if (version > BigDecimal(VERSION)) {
            throw NewerVersionSignal(if (version > BigDecimal(Int.MAX_VALUE)) Int.MAX_VALUE else version.toInt())
        }
        if (version < BigDecimal.ONE || version.stripTrailingZeros().scale() > 0) throw noVersion
        val fileTables = root["tables"] as? JsonObject ?: throw Bad("The backup file is damaged (no tables).")
        val tables = try {
            BackupUpgrade.toCurrent(version.toInt(), fileTables)
        } catch (e: BackupUpgrade.Damaged) {
            throw damaged(e.table, e.index)
        }

        val rows = LinkedHashMap<String, List<Array<Any?>>>()
        for (table in BackupFormat.TABLES) {
            val arr = tables[table.name] as? JsonArray
                ?: throw Bad("The backup file is damaged (${table.name} is missing).")
            rows[table.name] = arr.mapIndexed { i, el -> parseRow(table, i, el) }
        }
        checkRelations(rows)
        return Checked.Ok(rows)
    }

    private fun parseRow(table: BackupFormat.Table, index: Int, el: JsonElement): Array<Any?> {
        val obj = el as? JsonObject ?: throw damaged(table.name, index)
        return Array(table.columns.size) { ci ->
            val col = table.columns[ci]
            val v = obj[col.name] ?: throw damaged(table.name, index)
            if (v is JsonNull) {
                if (!col.nullable) throw damaged(table.name, index)
                return@Array null
            }
            if (v !is JsonPrimitive) throw damaged(table.name, index)
            when (col.type) {
                Type.TEXT -> {
                    if (!v.isString) throw damaged(table.name, index)
                    v.content
                }
                Type.BOOL -> {
                    if (v.isString) throw damaged(table.name, index)
                    when (v.content) {
                        "true" -> 1L
                        "false" -> 0L
                        else -> throw damaged(table.name, index)
                    }
                }
                Type.LONG -> {
                    if (v.isString) throw damaged(table.name, index)
                    v.content.toLongOrNull() ?: throw damaged(table.name, index)
                }
                Type.INT -> {
                    if (v.isString) throw damaged(table.name, index)
                    val n = v.content.toLongOrNull() ?: throw damaged(table.name, index)
                    if (n < Int.MIN_VALUE || n > Int.MAX_VALUE) throw damaged(table.name, index)
                    n
                }
                Type.REAL -> {
                    if (v.isString) throw damaged(table.name, index)
                    val d = v.content.toDoubleOrNull() ?: throw damaged(table.name, index)
                    if (!d.isFinite()) throw damaged(table.name, index)
                    d
                }
            }
        }
    }

    private fun checkRelations(rows: Map<String, List<Array<Any?>>>) {
        fun idx(table: String, column: String) = BackupFormat.table(table).columnNames.indexOf(column)

        // Primary keys are unique within a table.
        for (table in BackupFormat.TABLES) {
            val pk = table.primaryKey.map { idx(table.name, it) }
            val seen = HashSet<List<Any?>>()
            rows.getValue(table.name).forEachIndexed { i, r ->
                if (!seen.add(pk.map { r[it] })) throw damaged(table.name, i)
            }
        }

        val names = HashSet<String>()
        rows.getValue("exercises").forEachIndexed { i, r ->
            val category = r[idx("exercises", "category")] as String
            if (Category.entries.none { it.name == category }) throw damaged("exercises", i)
            if (!names.add(asciiLower(r[idx("exercises", "name")] as String))) throw damaged("exercises", i)
        }
        rows.getValue("exercise_columns").forEachIndexed { i, r ->
            val field = r[idx("exercise_columns", "field")] as String
            if (FieldType.entries.none { it.name == field }) throw damaged("exercise_columns", i)
        }

        fun ids(table: String): Set<Any?> = rows.getValue(table).map { it[idx(table, "id")] }.toSet()
        fun references(table: String, column: String, parent: Set<Any?>) {
            val c = idx(table, column)
            rows.getValue(table).forEachIndexed { i, r -> if (r[c] !in parent) throw damaged(table, i) }
        }

        val exerciseIds = ids("exercises")
        references("exercise_columns", "exerciseId", exerciseIds)
        references("workout_exercises", "workoutId", ids("workouts"))
        references("workout_exercises", "exerciseId", exerciseIds)
        references("sets", "workoutExerciseId", ids("workout_exercises"))
        references("routine_exercises", "routineId", ids("routines"))
        references("routine_exercises", "exerciseId", exerciseIds)
        references("routine_sets", "routineExerciseId", ids("routine_exercises"))

        val finished = idx("workouts", "finishedAt")
        var active = 0
        rows.getValue("workouts").forEachIndexed { i, r ->
            if (r[finished] == null && ++active > 1) throw damaged("workouts", i)
        }
    }

    /** SQLite's NOCASE folds only ASCII letters, so the uniqueness check must too. */
    private fun asciiLower(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) sb.append(if (ch in 'A'..'Z') ch + 32 else ch)
        return sb.toString()
    }

    companion object {
        private val LOCAL_KEYS_SQL = DEVICE_LOCAL_KEYS.joinToString(",") { "'$it'" }
        const val FORMAT = "setlist-backup"
        const val VERSION = 2
        private const val MAX_BYTES = 32L * 1024 * 1024
        private const val TOO_LARGE = "The file is too large to be a Setlist backup."
        private const val NOT_A_BACKUP = "This is not a Setlist backup file."
    }
}
