package app.setlist.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ExerciseEntity::class,
        ExerciseColumnEntity::class,
        WorkoutEntity::class,
        WorkoutExerciseEntity::class,
        SetEntity::class,
        RoutineEntity::class,
        RoutineExerciseEntity::class,
        RoutineSetEntity::class,
        SettingEntity::class,
    ],
    version = SetlistDatabase.VERSION,
    exportSchema = true,
)
abstract class SetlistDatabase : RoomDatabase() {
    abstract fun exerciseDao(): ExerciseDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun settingsDao(): SettingsDao
    abstract fun routineDao(): RoutineDao
    abstract fun progressDao(): ProgressDao

    companion object {
        const val VERSION = 2
        const val FILE_NAME = "setlist.db"

        /**
         * The on-device database.
         *
         * No destructive fallback is configured, on purpose: a missing migration must
         * fail loudly rather than wipe data (PRD 2.3).
         *
         * Journal mode is TRUNCATE rather than Room's default write-ahead log. With
         * the write-ahead log Android syncs lazily (synchronous = NORMAL), so the last
         * commits can be lost if power is cut. In TRUNCATE mode every commit is synced
         * to disk before it returns (synchronous = FULL), which is what "a typed value
         * survives the battery dying" needs. See docs/decisions/0003.
         */
        fun build(context: Context): SetlistDatabase =
            Room.databaseBuilder(context.applicationContext, SetlistDatabase::class.java, FILE_NAME)
                .addMigrations(*Migrations.ALL)
                .setJournalMode(JournalMode.TRUNCATE)
                .build()

        /** A throwaway database for tests. */
        fun inMemory(context: Context): SetlistDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, SetlistDatabase::class.java)
                .build()
    }
}
