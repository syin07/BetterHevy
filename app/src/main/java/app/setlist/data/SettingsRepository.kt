package app.setlist.data

import app.setlist.data.db.SettingEntity
import app.setlist.data.db.SettingsDao
import kotlinx.coroutines.flow.Flow

/** Keys of the settings table. Values are strings; typed access is added per setting. */
object SettingsKeys {
    /** Set once the built-in exercise library has been inserted. */
    const val LIBRARY_SEEDED = "library_seeded"
}

/**
 * Key-value settings stored in the database, so they are covered by the same
 * backup and export as everything else.
 */
class SettingsRepository(private val dao: SettingsDao) {
    suspend fun get(key: String): String? = dao.get(key)

    fun observe(key: String): Flow<String?> = dao.observe(key)

    suspend fun put(key: String, value: String) = dao.put(SettingEntity(key, value))

    suspend fun remove(key: String) = dao.remove(key)
}
