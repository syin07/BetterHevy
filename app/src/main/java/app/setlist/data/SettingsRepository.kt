package app.setlist.data

import app.setlist.data.db.SettingEntity
import app.setlist.data.db.SettingsDao
import app.setlist.core.DistanceUnit
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Keys of the settings table. Values are strings; typed access is added per setting. */
object SettingsKeys {
    /** Set once the built-in exercise library has been inserted. */
    const val LIBRARY_SEEDED = "library_seeded"

    /** Default rest after a ticked set, in seconds (PRD 4.9). Absent means 90. */
    const val DEFAULT_REST_SECONDS = "default_rest_seconds"

    /** "1" once the notification permission dialog has been shown; it is never shown again (PRD 4.3). */
    const val NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"

    /** Epoch millis at which the running rest countdown ends. Absent when no rest is running. */
    const val REST_ENDS_AT = "rest_ends_at"

    /** Total length in seconds of the running rest countdown, for the progress display. */
    const val REST_TOTAL_SECONDS = "rest_total_seconds"

    /** Weight unit: "KG" or "LB". Absent until first launch initialises it. */
    const val WEIGHT_UNIT = "weight_unit"

    /** Distance unit: "KM" or "MI". Absent until first launch initialises it. */
    const val DISTANCE_UNIT = "distance_unit"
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

    // Typed access. Add one small group per setting; keep the keys in SettingsKeys.

    val defaultRestSeconds: Flow<Int> =
        dao.observe(SettingsKeys.DEFAULT_REST_SECONDS).map { it?.toIntOrNull() ?: DEFAULT_REST_SECONDS }

    suspend fun defaultRestSeconds(): Int =
        dao.get(SettingsKeys.DEFAULT_REST_SECONDS)?.toIntOrNull() ?: DEFAULT_REST_SECONDS

    suspend fun setDefaultRestSeconds(seconds: Int) =
        put(SettingsKeys.DEFAULT_REST_SECONDS, seconds.coerceAtLeast(0).toString())

    suspend fun notificationPermissionAsked(): Boolean =
        dao.get(SettingsKeys.NOTIFICATION_PERMISSION_ASKED) != null

    suspend fun setNotificationPermissionAsked() = put(SettingsKeys.NOTIFICATION_PERMISSION_ASKED, "1")

    // Units (PRD 4.9). Stored as the enum constant names.

    val unitPrefs: Flow<UnitPrefs> = combine(
        dao.observe(SettingsKeys.WEIGHT_UNIT),
        dao.observe(SettingsKeys.DISTANCE_UNIT),
    ) { w, d -> parseUnits(w, d) }.distinctUntilChanged()

    suspend fun unitPrefs(): UnitPrefs =
        parseUnits(dao.get(SettingsKeys.WEIGHT_UNIT), dao.get(SettingsKeys.DISTANCE_UNIT))

    suspend fun setWeightUnit(unit: WeightUnit) = put(SettingsKeys.WEIGHT_UNIT, unit.name)

    suspend fun setDistanceUnit(unit: DistanceUnit) = put(SettingsKeys.DISTANCE_UNIT, unit.name)

    /**
     * First launch: stores each unit that has never been chosen, following the phone's
     * country (imperial for US, metric otherwise). Never overwrites an existing choice.
     */
    suspend fun initialiseUnitsIfNeeded(countryCode: String?) {
        val defaults = UnitPrefs.forCountry(countryCode)
        if (dao.get(SettingsKeys.WEIGHT_UNIT) == null) setWeightUnit(defaults.weight)
        if (dao.get(SettingsKeys.DISTANCE_UNIT) == null) setDistanceUnit(defaults.distance)
    }

    private fun parseUnits(weight: String?, distance: String?) = UnitPrefs(
        weight = WeightUnit.entries.firstOrNull { it.name == weight } ?: WeightUnit.KG,
        distance = DistanceUnit.entries.firstOrNull { it.name == distance } ?: DistanceUnit.KM,
    )

    companion object {
        /** PRD 4.3: the rest timer defaults to 90 seconds. */
        const val DEFAULT_REST_SECONDS = 90
    }
}
