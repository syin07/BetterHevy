package app.setlist.data

import app.setlist.data.db.SettingEntity
import app.setlist.data.db.SettingsDao
import app.setlist.core.DistanceUnit
import app.setlist.core.RestCountdown
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate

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

    /** "0" when the skip-day notification is switched off. Absent means on (PRD 4.8). */
    const val SKIP_DAY_ENABLED = "skip_day_enabled"

    /** "0" when celebrations are switched off. Absent means on (PRD 4.8). */
    const val CELEBRATIONS_ENABLED = "celebrations_enabled"

    /** ISO local date (yyyy-MM-dd) on which the skip-day notification was last posted. */
    const val SKIP_DAY_LAST_POSTED = "skip_day_last_posted"

    /** ISO local date on which the 20:00 skip-day decision was last made (post or not). */
    const val SKIP_DAY_LAST_EVALUATED = "skip_day_last_evaluated"
}

/**
 * Keys that describe this phone, not the user's data. They are left out of a backup, ignored
 * when a file contains them, and kept as they are on this phone by an import.
 */
val DEVICE_LOCAL_KEYS: Set<String> = setOf(
    SettingsKeys.SKIP_DAY_LAST_POSTED,
    SettingsKeys.SKIP_DAY_LAST_EVALUATED,
    SettingsKeys.NOTIFICATION_PERMISSION_ASKED,
    SettingsKeys.REST_ENDS_AT,
    SettingsKeys.REST_TOTAL_SECONDS,
)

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

    // Running rest countdown (PRD 4.3). Device-local bookkeeping written by RestTimer.

    /** The stored countdown, or null when no rest is running. */
    suspend fun restCountdown(): RestCountdown? =
        parseRest(dao.get(SettingsKeys.REST_ENDS_AT), dao.get(SettingsKeys.REST_TOTAL_SECONDS))

    fun observeRestCountdown(): Flow<RestCountdown?> = combine(
        dao.observe(SettingsKeys.REST_ENDS_AT),
        dao.observe(SettingsKeys.REST_TOTAL_SECONDS),
    ) { ends, total -> parseRest(ends, total) }.distinctUntilChanged()

    /** Total first, end time last: the end time is what makes a countdown exist. */
    suspend fun setRestCountdown(countdown: RestCountdown) {
        put(SettingsKeys.REST_TOTAL_SECONDS, countdown.totalSeconds.toString())
        put(SettingsKeys.REST_ENDS_AT, countdown.endsAtMillis.toString())
    }

    suspend fun clearRestCountdown() {
        remove(SettingsKeys.REST_ENDS_AT)
        remove(SettingsKeys.REST_TOTAL_SECONDS)
    }

    private fun parseRest(ends: String?, total: String?): RestCountdown? {
        val endsAt = ends?.toLongOrNull() ?: return null
        return RestCountdown(endsAt, total?.toIntOrNull()?.coerceAtLeast(1) ?: RestCountdown.DEFAULT_TOTAL_SECONDS)
    }

    // Skip-day notification (PRD 4.8).

    val skipDayEnabled: Flow<Boolean> =
        dao.observe(SettingsKeys.SKIP_DAY_ENABLED).map { it != "0" }.distinctUntilChanged()

    suspend fun skipDayEnabled(): Boolean = dao.get(SettingsKeys.SKIP_DAY_ENABLED) != "0"

    suspend fun setSkipDayEnabled(enabled: Boolean) =
        put(SettingsKeys.SKIP_DAY_ENABLED, if (enabled) "1" else "0")

    // Celebrations (PRD 4.8).

    val celebrationsEnabled: Flow<Boolean> =
        dao.observe(SettingsKeys.CELEBRATIONS_ENABLED).map { it != "0" }.distinctUntilChanged()

    suspend fun celebrationsEnabled(): Boolean = dao.get(SettingsKeys.CELEBRATIONS_ENABLED) != "0"

    suspend fun setCelebrationsEnabled(enabled: Boolean) =
        put(SettingsKeys.CELEBRATIONS_ENABLED, if (enabled) "1" else "0")

    /** The local date of the last skip-day notification, or null if none yet. */
    suspend fun skipDayLastPosted(): LocalDate? =
        dao.get(SettingsKeys.SKIP_DAY_LAST_POSTED)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    suspend fun setSkipDayLastPosted(date: LocalDate) = put(SettingsKeys.SKIP_DAY_LAST_POSTED, date.toString())

    /** The local date on which the skip-day decision was last made, or null. */
    suspend fun skipDayLastEvaluated(): LocalDate? =
        dao.get(SettingsKeys.SKIP_DAY_LAST_EVALUATED)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    suspend fun setSkipDayLastEvaluated(date: LocalDate) =
        put(SettingsKeys.SKIP_DAY_LAST_EVALUATED, date.toString())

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
