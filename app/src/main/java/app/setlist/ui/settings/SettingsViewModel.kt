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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId

/** Everything the Settings screen shows. */
data class SettingsState(
    val units: UnitPrefs = UnitPrefs(WeightUnit.KG, DistanceUnit.KM),
    val defaultRestSeconds: Int = SettingsRepository.DEFAULT_REST_SECONDS,
    val celebrations: Boolean = true,
    val skipDay: Boolean = true,
    val workoutActive: Boolean = false,
    /** False until the stored values have arrived; nothing is shown before that. */
    val loaded: Boolean = false,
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
        SettingsState(units, rest, celebrations, skipDay, active, loaded = true)
    }

    val state: StateFlow<SettingsState> = combine(
        stored, celebrationsTapped, skipDayTapped, busy, pendingImport,
    ) { s, c, k, b, p ->
        s.copy(
            celebrations = c ?: s.celebrations,
            skipDay = k ?: s.skipDay,
            busy = b,
            pendingImport = p,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    init {
        // A pending confirmation is dropped for good when a workout becomes active, so it
        // never comes back when the workout ends. The queued guard in importFrom stays.
        viewModelScope.launch {
            container.workouts.activeWorkout.map { it != null }.collect { active ->
                if (active) pendingImport.value = null
            }
        }
    }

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
        val seq = writes.post { settings.setCelebrationsEnabled(enabled) }
        clearTappedWhenDone(seq, celebrationsTapped, enabled, settings.celebrationsEnabled)
    }

    fun setSkipDay(enabled: Boolean) {
        skipDayTapped.value = enabled
        val seq = writes.post(write = { settings.setSkipDayEnabled(enabled) }, then = { container.skipDay.onSettingChanged() })
        clearTappedWhenDone(seq, skipDayTapped, enabled, settings.skipDayEnabled)
    }

    /**
     * Once write [seq] has completed, success or failure, the switch falls back to the stored
     * value. On success it first waits (briefly) for the stored value to arrive, so it does not flicker.
     */
    private fun clearTappedWhenDone(
        seq: Long,
        tapped: MutableStateFlow<Boolean?>,
        enabled: Boolean,
        storedFlow: Flow<Boolean>,
    ) {
        viewModelScope.launch {
            writes.completedFlow.first { it >= seq }
            withTimeoutOrNull(500) { storedFlow.first { it == enabled } }
            if (tapped.value == enabled) tapped.value = null
        }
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
                    val out = openForWriting(uri)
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

    /** Opens [uri] truncating it; some providers refuse "wt", so "w" is tried once. If neither opens, the empty document is deleted. */
    private fun openForWriting(uri: Uri): OutputStream {
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: Exception) {
            try {
                resolver.openOutputStream(uri, "w")
            } catch (e2: Exception) {
                null
            }
        }
        if (stream == null) {
            deletePartial(uri)
            throw IOException("could not open the destination")
        }
        return stream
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
                // Read the whole file first, outside the queue, so a slow provider holds nothing up.
                val bytes = withContext(Dispatchers.IO) { readFile(uri) }
                val result = writes.run {
                    // The import replaces the workout being logged, so it is refused while one exists.
                    if (container.workouts.getActiveWorkout() != null) {
                        null
                    } else {
                        container.backup.import(ByteArrayInputStream(bytes))
                    }
                }
                messageChannel.trySend(
                    when (result) {
                        null -> WORKOUT_ACTIVE_MESSAGE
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
            } catch (e: TooLarge) {
                messageChannel.trySend("That file is too large to be a Setlist backup.")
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

    private class TooLarge : IOException()

    private fun readFile(uri: Uri): ByteArray {
        val input = resolver.openInputStream(uri) ?: throw IOException("no stream")
        input.use {
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val n = it.read(chunk)
                if (n < 0) break
                if (out.size() + n > MAX_IMPORT_BYTES) throw TooLarge()
                out.write(chunk, 0, n)
            }
            return out.toByteArray()
        }
    }

    override fun onCleared() {
        if (current === this) current = null
    }

    companion object {
        const val MIN_REST_SECONDS = 15
        const val MAX_REST_SECONDS = 600
        const val REST_STEP_SECONDS = 15
        const val WORKOUT_ACTIVE_MESSAGE = "Finish or discard your workout before importing a backup."
        /** Same as the repository's own limit, so a file it would refuse is never read twice. */
        private const val MAX_IMPORT_BYTES = 32 * 1024 * 1024

        /**
         * Test hook, not for production code: the view model of the Settings screen on show, so
         * emulator tests can hand it a picked file the way the system picker's callback does.
         * Set and cleared by the screen.
         */
        @Volatile
        var current: SettingsViewModel? = null
    }
}
