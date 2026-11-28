package app.setlist.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.AppContainer
import app.setlist.core.DistanceUnit
import app.setlist.core.UnitPrefs
import app.setlist.core.WeightUnit
import app.setlist.data.ImportResult
import app.setlist.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/** Everything the Settings screen shows. */
data class SettingsState(
    val units: UnitPrefs = UnitPrefs(WeightUnit.KG, DistanceUnit.KM),
    val defaultRestSeconds: Int = SettingsRepository.DEFAULT_REST_SECONDS,
    val celebrations: Boolean = true,
    val skipDay: Boolean = true,
    val workoutActive: Boolean = false,
    /** An export or import is running. */
    val busy: Boolean = false,
    /** A picked backup file waiting for the user's confirmation. */
    val pendingImport: Uri? = null,
)

class SettingsViewModel(
    private val container: AppContainer,
    private val resolver: ContentResolver,
) : ViewModel() {
    private val settings = container.settings
    private val writes = container.writes

    // What the user last tapped, so a quick double toggle ends in the state last tapped even
    // before the stored value has come back. Cleared after an import replaced the settings.
    private val celebrationsTapped = MutableStateFlow<Boolean?>(null)
    private val skipDayTapped = MutableStateFlow<Boolean?>(null)
    private val busy = MutableStateFlow(false)
    private val pendingImport = MutableStateFlow<Uri?>(null)

    private val messageChannel = Channel<String>(Channel.UNLIMITED)

    /** One-off messages for the snackbar. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val stored = combine(
        settings.unitPrefs,
        settings.defaultRestSeconds,
        settings.celebrationsEnabled,
        settings.skipDayEnabled,
        container.workouts.activeWorkout.map { it != null },
    ) { units, rest, celebrations, skipDay, active ->
        SettingsState(units, rest, celebrations, skipDay, active)
    }

    val state: StateFlow<SettingsState> = combine(
        stored, celebrationsTapped, skipDayTapped, busy, pendingImport,
    ) { s, c, k, b, p ->
        s.copy(celebrations = c ?: s.celebrations, skipDay = k ?: s.skipDay, busy = b, pendingImport = p)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    fun setWeightUnit(unit: WeightUnit) {
        writes.post { settings.setWeightUnit(unit) }
    }

    fun setDistanceUnit(unit: DistanceUnit) {
        writes.post { settings.setDistanceUnit(unit) }
    }

    fun setDefaultRestSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS)
        writes.post { settings.setDefaultRestSeconds(clamped) }
    }

    fun setCelebrations(enabled: Boolean) {
        celebrationsTapped.value = enabled
        writes.post { settings.setCelebrationsEnabled(enabled) }
    }

    fun setSkipDay(enabled: Boolean) {
        skipDayTapped.value = enabled
        writes.post(write = { settings.setSkipDayEnabled(enabled) }, then = { container.skipDay.onSettingChanged() })
    }

    /** The suggested file name for a new backup, from today's date. */
    fun suggestedFileName(): String {
        val date = Instant.ofEpochMilli(container.clock.nowMillis()).atZone(ZoneId.systemDefault()).toLocalDate()
        return "setlist-backup-$date.json"
    }

    /**
     * Writes the backup to the document at [uri]. Runs in the app scope, so leaving the screen
     * does not cut the file short. A call while another run is going does nothing.
     */
    fun exportTo(uri: Uri): Job {
        if (!busy.compareAndSet(expect = false, update = true)) return Job().also { it.complete() }
        return container.appScope.launch {
            try {
                // Typed values still queued are part of the backup.
                writes.drain()
                withContext(Dispatchers.IO) {
                    val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("no stream")
                    try {
                        out.use { container.backup.export(it) }
                    } catch (e: Throwable) {
                        deletePartial(uri)
                        throw e
                    }
                }
                messageChannel.trySend("Backup saved")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.trySend("The backup could not be saved.")
            } finally {
                busy.value = false
            }
        }
    }

    private fun deletePartial(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Throwable) {
            // Best effort: the document may not be deletable, or not a document at all.
        }
    }

    /** A file was picked for import: ask for confirmation before reading it. */
    fun onImportPicked(uri: Uri) {
        if (busy.value) return
        pendingImport.value = uri
    }

    fun cancelImport() {
        pendingImport.value = null
    }

    fun confirmImport() {
        val uri = pendingImport.value ?: return
        pendingImport.value = null
        importFrom(uri)
    }

    /**
     * Replaces all data with the backup at [uri], through the write queue, and reports the
     * result as a message. Nothing changes in any failure case. A call while another run is
     * going does nothing.
     */
    fun importFrom(uri: Uri): Job {
        if (!busy.compareAndSet(expect = false, update = true)) return Job().also { it.complete() }
        return container.appScope.launch {
            try {
                val result = writes.run {
                    withContext(Dispatchers.IO) {
                        val input = resolver.openInputStream(uri) ?: throw IOException("no stream")
                        input.use { container.backup.import(it) }
                    }
                }
                messageChannel.trySend(
                    when (result) {
                        is ImportResult.Success -> {
                            celebrationsTapped.value = null
                            skipDayTapped.value = null
                            // The imported settings may differ.
                            container.skipDay.onSettingChanged()
                            "Backup restored: ${result.workouts} workouts, ${result.exercises} exercises."
                        }
                        is ImportResult.Invalid -> result.reason
                        is ImportResult.NewerVersion ->
                            "This backup was made by a newer version of Setlist. Update the app, then import it again."
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                messageChannel.trySend("That file could not be read.")
            } catch (e: SecurityException) {
                messageChannel.trySend("That file could not be read.")
            } catch (e: Exception) {
                messageChannel.trySend("The backup could not be restored. Nothing was changed.")
            } finally {
                busy.value = false
            }
        }
    }

    override fun onCleared() {
        if (current === this) current = null
    }

    companion object {
        const val MIN_REST_SECONDS = 15
        const val MAX_REST_SECONDS = 600
        const val REST_STEP_SECONDS = 15

        /**
         * The view model of the Settings screen on show, so emulator tests can hand it a picked
         * file the way the system picker's callback does. Set and cleared by the screen.
         */
        @Volatile
        var current: SettingsViewModel? = null
    }
}
