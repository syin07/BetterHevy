package app.setlist.data.db

import androidx.room.migration.Migration

/**
 * Every schema change adds one Migration here and one case to MigrationTest.
 * Version 1 is the first schema, so the list starts empty.
 *
 * Example for the first change:
 *
 *     val MIGRATION_1_2 = object : Migration(1, 2) {
 *         override fun migrate(db: SupportSQLiteDatabase) {
 *             db.execSQL("ALTER TABLE exercises ADD COLUMN ...")
 *         }
 *     }
 */
object Migrations {
    val ALL: Array<Migration> = arrayOf()
}
