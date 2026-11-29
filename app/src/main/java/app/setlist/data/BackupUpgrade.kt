package app.setlist.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Brings the tables of an older backup file up to the current format, in memory, before
 * anything is checked. One step per format version. A step only adds what the newer
 * format needs; anything it cannot make sense of is left as it is, so that the checks
 * that follow report the damage in the usual way.
 */
internal object BackupUpgrade {
    /** Row [index] of [table] lacks something its own version of the format requires. */
    class Damaged(val table: String, val index: Int) : Exception()

    /** [version] is the file's version, already known to be between 1 and the current one. */
    fun toCurrent(version: Int, tables: JsonObject): JsonObject {
        var t = tables
        if (version < 2) t = from1To2(t)
        return t
    }

    private val PLAN_COLUMNS = listOf(
        "planWeightKg", "planReps", "planDistanceM", "planDurationS", "planSpeedMps", "planInclinePct", "planRpe",
    )

    /**
     * Version 2 (database version 2, PRD 4.10):
     * - a workout set carries the plan it was started with: none for the sets of a version 1 file;
     * - a routine exercise's `setCount` becomes that many `routine_sets` rows with no planned
     *   values (1 to 20, as the database migration does).
     */
    private fun from1To2(tables: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(tables)

        (tables["sets"] as? JsonArray)?.let { sets ->
            out["sets"] = JsonArray(
                sets.map { row ->
                    if (row !is JsonObject) return@map row
                    val withPlan = LinkedHashMap<String, JsonElement>(row)
                    for (column in PLAN_COLUMNS) withPlan[column] = JsonNull
                    withPlan["planAutoMask"] = JsonPrimitive(0)
                    JsonObject(withPlan)
                },
            )
        }

        (tables["routine_exercises"] as? JsonArray)?.let { entries ->
            val routineSets = ArrayList<JsonElement>()
            var nextId = 1L
            for ((index, entry) in entries.withIndex()) {
                val obj = entry as? JsonObject ?: continue
                val id = (obj["id"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull() ?: continue
                // A version 1 routine exercise always has a set count, a whole number.
                val setCount = (obj["setCount"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull()
                    ?.takeIf { it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }
                    ?: throw Damaged("routine_exercises", index)
                for (position in 0 until setCount.coerceIn(1, 20).toInt()) {
                    val row = LinkedHashMap<String, JsonElement>()
                    row["id"] = JsonPrimitive(nextId++)
                    row["routineExerciseId"] = JsonPrimitive(id)
                    row["position"] = JsonPrimitive(position)
                    for (column in listOf("weightKg", "reps", "distanceM", "durationS", "speedMps", "inclinePct", "rpe")) {
                        row[column] = JsonNull
                    }
                    row["autoMask"] = JsonPrimitive(0)
                    routineSets.add(JsonObject(row))
                }
            }
            out["routine_sets"] = JsonArray(routineSets)
        }
        return JsonObject(out)
    }
}
