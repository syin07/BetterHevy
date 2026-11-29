package app.setlist.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.setlist.core.Category
import app.setlist.core.FieldType

// The full schema (PRD M0). Every change to these classes needs a new database
// version, a Migration in Migrations.kt and a migration test. Destructive fallbacks
// are forbidden (PRD 2.3).
//
// Times are milliseconds since the Unix epoch. Quantities are SI (PRD 3).
// Enums are stored by constant name.

@Entity(
    tableName = "exercises",
    indices = [Index(value = ["name"], unique = true)],
)
data class ExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Unique ignoring case (PRD 4.4), enforced by the NOCASE unique index. */
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val category: Category,
    /** Hidden from the picker; history and graphs are kept. */
    val archived: Boolean = false,
    /**
     * Rest after a ticked set, in seconds. Null follows the default (the default rest
     * time setting, or Off when the columns hold neither Weight nor Reps). 0 is Off.
     */
    val restSeconds: Int? = null,
    val createdAt: Long,
)

@Entity(
    tableName = "exercise_columns",
    primaryKeys = ["exerciseId", "field"],
    foreignKeys = [
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ExerciseColumnEntity(
    val exerciseId: Long,
    val field: FieldType,
    val position: Int,
)

@Entity(
    tableName = "workouts",
    indices = [Index("finishedAt"), Index("startedAt")],
)
data class WorkoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startedAt: Long,
    /** Null while the workout is active. At most one workout is active. */
    val finishedAt: Long? = null,
    val note: String = "",
    /** The routine it was started from, if any. Informational; not a foreign key. */
    val routineId: Long? = null,
)

@Entity(
    tableName = "workout_exercises",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutEntity::class,
            parentColumns = ["id"],
            childColumns = ["workoutId"],
            onDelete = ForeignKey.CASCADE,
        ),
        // RESTRICT: an exercise with history cannot be deleted (PRD 4.4).
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("workoutId"), Index("exerciseId")],
)
data class WorkoutExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutId: Long,
    val exerciseId: Long,
    val position: Int,
    val note: String = "",
)

@Entity(
    tableName = "sets",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["workoutExerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workoutExerciseId")],
)
data class SetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutExerciseId: Long,
    val position: Int,
    /** Ticked. Rows that are not ticked are discarded when the workout finishes. */
    val done: Boolean = false,
    val completedAt: Long? = null,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val distanceM: Double? = null,
    val durationS: Double? = null,
    /** Speed and Pace share this one quantity. */
    val speedMps: Double? = null,
    val inclinePct: Double? = null,
    val rpe: Double? = null,
    /**
     * Bit set of fields whose value was auto-calculated rather than typed
     * (PRD 4.5). Bit index is FieldType.ordinal of DISTANCE, DURATION or SPEED.
     */
    val autoMask: Int = 0,
    /** Name of the personal record this set holds (PRD 4.8), or null. */
    val prType: String? = null,
    // The plan this row was started with: a copy of the routine set's planned values,
    // taken when the workout started (PRD 4.10). All null for a row with no plan. A plan
    // is only ever a placeholder; it is never read as a logged value.
    val planWeightKg: Double? = null,
    val planReps: Int? = null,
    val planDistanceM: Double? = null,
    val planDurationS: Double? = null,
    val planSpeedMps: Double? = null,
    val planInclinePct: Double? = null,
    val planRpe: Double? = null,
    /** Like [autoMask], for the planned values. */
    @ColumnInfo(defaultValue = "0") val planAutoMask: Int = 0,
)

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val createdAt: Long,
)

@Entity(
    tableName = "routine_exercises",
    foreignKeys = [
        ForeignKey(
            entity = RoutineEntity::class,
            parentColumns = ["id"],
            childColumns = ["routineId"],
            onDelete = ForeignKey.CASCADE,
        ),
        // CASCADE: deleting an exercise without history also removes it from routines.
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("routineId"), Index("exerciseId")],
)
data class RoutineExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long,
    val exerciseId: Long,
    val position: Int,
)

/**
 * One set of an exercise in a routine, with its planned values (PRD 4.10). Every value
 * is optional. Like a workout set it keeps every quantity it was ever given, whether or
 * not the exercise still shows that column.
 */
@Entity(
    tableName = "routine_sets",
    foreignKeys = [
        ForeignKey(
            entity = RoutineExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["routineExerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("routineExerciseId")],
)
data class RoutineSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineExerciseId: Long,
    val position: Int,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val distanceM: Double? = null,
    val durationS: Double? = null,
    /** Speed and Pace share this one quantity. */
    val speedMps: Double? = null,
    val inclinePct: Double? = null,
    val rpe: Double? = null,
    /** Which of distance, duration and speed were calculated rather than typed; see [SetEntity.autoMask]. */
    val autoMask: Int = 0,
)

/** Key-value app settings and small pieces of persistent state. See SettingsKeys. */
@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)
