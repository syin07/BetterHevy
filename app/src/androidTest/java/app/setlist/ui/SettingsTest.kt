package app.setlist.ui

import android.database.Cursor
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.BuildConfig
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.DistanceUnit
import app.setlist.core.FieldType
import app.setlist.core.WeightUnit
import app.setlist.data.BackupFormat
import app.setlist.data.ImportResult
import app.setlist.data.SettingsRepository
import app.setlist.platform.SkipDayScheduler
import app.setlist.ui.common.TestTags
import app.setlist.ui.settings.SettingsViewModel
import app.setlist.waitFor
import app.setlist.waitForTag
import app.setlist.waitUntilGone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The Settings tab: every setting stored at once, and export and import through the screen's own code. */
@RunWith(AndroidJUnit4::class)
class SettingsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container
    private val context get() = TestSupport.app

    @Before
    fun setUp() {
        TestSupport.resetApp()
        runBlocking {
            container.writes.run {
                container.settings.setDefaultRestSeconds(SettingsRepository.DEFAULT_REST_SECONDS)
                container.settings.setCelebrationsEnabled(true)
                container.settings.setSkipDayEnabled(true)
            }
        }
    }

    private fun launchSettings(block: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForTag(TestTags.TAB_SETTINGS)
            compose.onNodeWithTag(TestTags.TAB_SETTINGS).performClick()
            compose.waitForTag(TestTags.SETTINGS_LIST)
            block()
        }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun drain() = runBlocking { container.writes.drain() }

    private fun file(name: String) = File(context.cacheDir, name).also { it.delete() }

    private fun uri(file: File): Uri = Uri.fromFile(file)

    private fun newViewModel() = SettingsViewModel(container, context.contentResolver)

    private fun message(vm: SettingsViewModel): String =
        runBlocking { withTimeout(30_000) { vm.messages.first() } }

    private fun export(vm: SettingsViewModel, file: File) {
        vm.exportTo(uri(file))
        assertEquals("Backup saved", message(vm))
    }

    private fun dump(): Map<String, List<List<Any?>>> {
        drain()
        val sdb = container.database.openHelper.writableDatabase
        return BackupFormat.TABLES.associate { t ->
            val order = t.primaryKey.joinToString(",") { "\"$it\"" }
            val rows = ArrayList<List<Any?>>()
            sdb.query("SELECT * FROM \"${t.name}\" ORDER BY $order").use { c ->
                while (c.moveToNext()) {
                    rows.add(
                        (0 until c.columnCount).map { i ->
                            when (c.getType(i)) {
                                Cursor.FIELD_TYPE_NULL -> null
                                Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                                else -> c.getString(i)
                            }
                        },
                    )
                }
            }
            t.name to rows
        }
    }

    private fun logWorkout(name: String) = runBlocking {
        container.writes.run {
            val workouts = container.workouts
            val id = workouts.startWorkout(name)
            workouts.addExercise(id, container.exercises.findByName("Bench Press")!!.id)
            val set = workouts.getWorkout(id)!!.exercises.single().sets.single()
            workouts.setField(set.id, FieldType.WEIGHT, 60.0)
            workouts.setField(set.id, FieldType.REPS, 5.0)
            workouts.setDone(set.id, true)
            workouts.finishWorkout(id)
            id
        }
    }

    private fun waitForStoredRest(seconds: Int) = compose.waitUntil(10_000) {
        runBlocking { container.settings.defaultRestSeconds() } == seconds
    }

    // Units and display.

    @Test
    fun theScreenShowsTheStoredValues() {
        runBlocking {
            container.writes.run {
                container.settings.setWeightUnit(WeightUnit.LB)
                container.settings.setDistanceUnit(DistanceUnit.MI)
                container.settings.setDefaultRestSeconds(135)
            }
        }
        launchSettings {
            compose.onNodeWithTag(TestTags.SETTINGS_WEIGHT_LB).assertIsSelected()
            compose.onNodeWithTag(TestTags.SETTINGS_DISTANCE_MI).assertIsSelected()
            compose.onNodeWithTag(TestTags.SETTINGS_REST_ROW).assertTextContains("2:15", substring = true)
            compose.onNodeWithTag(TestTags.SETTINGS_CELEBRATIONS).performScrollTo().assertIsOn()
            compose.onNodeWithTag(TestTags.SETTINGS_SKIP_DAY).performScrollTo().assertIsOn()
        }
    }

    @Test
    fun unitsAreStoredAtOnceAndChangeNoLoggedValue() {
        val workoutId = logWorkout("Push")
        val before = runBlocking { container.workouts.getWorkout(workoutId)!!.exercises.single().sets.single() }
        launchSettings {
            tap(TestTags.SETTINGS_WEIGHT_LB)
            tap(TestTags.SETTINGS_DISTANCE_MI)
            compose.waitUntil(10_000) {
                runBlocking { container.settings.unitPrefs() }.let { it.weight == WeightUnit.LB && it.distance == DistanceUnit.MI }
            }
            compose.onNodeWithTag(TestTags.SETTINGS_WEIGHT_LB).assertIsSelected()
            tap(TestTags.SETTINGS_WEIGHT_KG)
            tap(TestTags.SETTINGS_DISTANCE_KM)
            compose.waitUntil(10_000) {
                runBlocking { container.settings.unitPrefs() }.let { it.weight == WeightUnit.KG && it.distance == DistanceUnit.KM }
            }
            compose.onNodeWithTag(TestTags.SETTINGS_DISTANCE_KM).assertIsSelected()
        }
        val after = runBlocking { container.workouts.getWorkout(workoutId)!!.exercises.single().sets.single() }
        assertEquals(before, after)
    }

    // Default rest time.

    @Test
    fun restDialogRaisesLowersClampsAndSaves() {
        launchSettings {
            compose.onNodeWithTag(TestTags.SETTINGS_REST_ROW).assertTextContains("1:30", substring = true)
            tap(TestTags.SETTINGS_REST_ROW)
            compose.waitForTag(TestTags.SETTINGS_REST_DIALOG)
            val value = { compose.onNodeWithTag(TestTags.SETTINGS_REST_DIALOG_VALUE) }
            value().assertTextEquals("1:30")
            compose.onNodeWithTag(TestTags.SETTINGS_REST_PLUS).performClick()
            value().assertTextEquals("1:45")
            compose.onNodeWithTag(TestTags.SETTINGS_REST_MINUS).performClick()
            compose.onNodeWithTag(TestTags.SETTINGS_REST_MINUS).performClick()
            value().assertTextEquals("1:15")
            repeat(6) { compose.onNodeWithTag(TestTags.SETTINGS_REST_MINUS).performClick() }
            value().assertTextEquals("0:15")
            repeat(45) { compose.onNodeWithTag(TestTags.SETTINGS_REST_PLUS).performClick() }
            value().assertTextEquals("10:00")
            compose.onNodeWithTag(TestTags.SETTINGS_REST_MINUS).performClick()
            compose.onNodeWithTag(TestTags.SETTINGS_REST_MINUS).performClick()
            compose.onNodeWithTag(TestTags.SETTINGS_REST_PLUS).performClick()
            value().assertTextEquals("9:45")
            compose.onNodeWithTag(TestTags.SETTINGS_REST_SAVE).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.SETTINGS_REST_DIALOG))
            waitForStoredRest(585)
            compose.onNodeWithTag(TestTags.SETTINGS_REST_ROW).assertTextContains("9:45", substring = true)
        }
    }

    @Test
    fun restDialogCancelStoresNothing() {
        launchSettings {
            tap(TestTags.SETTINGS_REST_ROW)
            compose.waitForTag(TestTags.SETTINGS_REST_DIALOG)
            compose.onNodeWithTag(TestTags.SETTINGS_REST_PLUS).performClick()
            compose.onNodeWithTag(TestTags.SETTINGS_REST_CANCEL).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.SETTINGS_REST_DIALOG))
            drain()
            assertEquals(90, runBlocking { container.settings.defaultRestSeconds() })
            compose.onNodeWithTag(TestTags.SETTINGS_REST_ROW).assertTextContains("1:30", substring = true)
        }
    }

    // Switches.

    @Test
    fun celebrationsSwitchStoresOffAndOn() {
        launchSettings {
            tap(TestTags.SETTINGS_CELEBRATIONS)
            compose.waitUntil(10_000) { !runBlocking { container.settings.celebrationsEnabled() } }
            compose.onNodeWithTag(TestTags.SETTINGS_CELEBRATIONS).assertIsOff()
            tap(TestTags.SETTINGS_CELEBRATIONS)
            compose.waitUntil(10_000) { runBlocking { container.settings.celebrationsEnabled() } }
            compose.onNodeWithTag(TestTags.SETTINGS_CELEBRATIONS).assertIsOn()
        }
    }

    @Test
    fun aQuickTripleToggleEndsInTheLastTappedState() {
        launchSettings {
            tap(TestTags.SETTINGS_CELEBRATIONS)
            tap(TestTags.SETTINGS_CELEBRATIONS)
            tap(TestTags.SETTINGS_CELEBRATIONS)
            drain()
            assertFalse(runBlocking { container.settings.celebrationsEnabled() })
            compose.onNodeWithTag(TestTags.SETTINGS_CELEBRATIONS).assertIsOff()
        }
    }

    @Test
    fun skipDaySwitchStoresAndSchedulesOrCancelsTheAlarm() {
        val scheduler = SkipDayScheduler(context, container.settings, container.clock)
        runBlocking { scheduler.sync() }
        assertTrue(scheduler.isScheduled())
        try {
            launchSettings {
                tap(TestTags.SETTINGS_SKIP_DAY)
                compose.waitUntil(10_000) { !scheduler.isScheduled() }
                assertFalse(runBlocking { container.settings.skipDayEnabled() })
                compose.onNodeWithTag(TestTags.SETTINGS_SKIP_DAY).assertIsOff()
                tap(TestTags.SETTINGS_SKIP_DAY)
                compose.waitUntil(10_000) { scheduler.isScheduled() }
                assertTrue(runBlocking { container.settings.skipDayEnabled() })
                compose.onNodeWithTag(TestTags.SETTINGS_SKIP_DAY).assertIsOn()
            }
        } finally {
            scheduler.cancel()
        }
    }

    // About and the import guard.

    @Test
    fun aboutShowsTheVersion() {
        launchSettings {
            compose.onNodeWithTag(TestTags.SETTINGS_VERSION).performScrollTo()
                .assertTextContains(BuildConfig.VERSION_NAME, substring = true)
            compose.onNodeWithText("Setlist").assertIsDisplayed()
        }
    }

    @Test
    fun importIsDisabledWhileAWorkoutIsActive() {
        launchSettings {
            compose.onNodeWithTag(TestTags.SETTINGS_IMPORT).performScrollTo().assertIsEnabled()
            runBlocking { container.writes.run { container.workouts.startWorkout() } }
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText("Finish or discard your workout before importing a backup."))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag(TestTags.SETTINGS_IMPORT).performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag(TestTags.SETTINGS_EXPORT).performScrollTo().assertIsEnabled()
        }
    }

    // Export and import through the view model's own code.

    @Test
    fun suggestedNameCarriesTodaysDate() {
        val name = newViewModel().suggestedFileName()
        assertTrue(name, Regex("setlist-backup-\\d{4}-\\d{2}-\\d{2}\\.json").matches(name))
    }

    @Test
    fun exportWritesAFileTheBackupImportAccepts() {
        logWorkout("Push")
        val vm = newViewModel()
        val f = file("export-ok.json")
        export(vm, f)
        assertTrue(f.length() > 0)
        val result = runBlocking { container.writes.run { f.inputStream().use { container.backup.import(it) } } }
        assertTrue(result.toString(), result is ImportResult.Success)
    }

    @Test
    fun importRestoresExactlyTheExportedState() {
        logWorkout("Push")
        runBlocking { container.writes.run { container.settings.setWeightUnit(WeightUnit.KG) } }
        val vm = newViewModel()
        val f = file("round-trip.json")
        export(vm, f)
        val expected = dump()

        // Change things: add a workout, delete an unused exercise, switch units.
        logWorkout("Pull")
        runBlocking {
            container.writes.run {
                container.exercises.delete(container.exercises.findByName("Deadlift")!!.id)
                container.settings.setWeightUnit(WeightUnit.LB)
            }
        }
        assertNotEquals(expected, dump())

        vm.importFrom(uri(f))
        val msg = message(vm)
        assertTrue(msg, msg.startsWith("Backup restored: 1 workouts, "))
        assertTrue(msg, msg.endsWith(" exercises."))
        assertEquals(expected, dump())
        assertEquals(WeightUnit.KG, runBlocking { container.settings.unitPrefs() }.weight)
    }

    @Test
    fun importOfWrongContentReportsInvalidAndChangesNothing() {
        logWorkout("Push")
        val f = file("garbage.json")
        f.writeText("this is not a backup")
        val reason = runBlocking {
            (container.writes.run { f.inputStream().use { container.backup.import(it) } } as ImportResult.Invalid).reason
        }
        val before = dump()
        val vm = newViewModel()
        vm.importFrom(uri(f))
        assertEquals(reason, message(vm))
        assertEquals(before, dump())
    }

    @Test
    fun importOfANewerVersionReportsItAndChangesNothing() {
        logWorkout("Push")
        val vm = newViewModel()
        val good = file("current.json")
        export(vm, good)
        val text = good.readText()
        val current = app.setlist.data.BackupRepository.VERSION
        assertTrue(text.contains("\"version\":$current,"))
        val newer = file("newer.json")
        newer.writeText(text.replace("\"version\":$current,", "\"version\":${current + 1},"))
        val before = dump()
        vm.importFrom(uri(newer))
        assertEquals(
            "This backup was made by a newer version of Setlist. Update the app, then import it again.",
            message(vm),
        )
        assertEquals(before, dump())
    }

    @Test
    fun aFileThatCannotBeOpenedReportsItAndChangesNothing() {
        logWorkout("Push")
        val before = dump()
        val vm = newViewModel()
        vm.importFrom(uri(file("does-not-exist.json")))
        assertEquals("That file could not be read.", message(vm))
        assertEquals(before, dump())
    }

    @Test
    fun anExportToAnUnwritableTargetReportsFailure() {
        val vm = newViewModel()
        vm.exportTo(Uri.fromFile(File(context.cacheDir, "no-such-dir/x.json")))
        assertEquals("The backup could not be saved.", message(vm))
    }

    @Test
    fun aSecondExportWhileOneRunsDoesNothing() {
        val vm = newViewModel()
        val a = file("first.json")
        val b = file("second.json")
        val first = vm.exportTo(uri(a))
        val second = vm.exportTo(uri(b))
        runBlocking {
            first.join()
            second.join()
        }
        assertTrue(a.exists())
        assertFalse(b.exists())
    }

    @Test
    fun anImportIsRefusedWhenAWorkoutBecameActiveAfterPicking() {
        logWorkout("Kept")
        val vm = newViewModel()
        val f = file("late-workout.json")
        export(vm, f)
        logWorkout("Added after export")
        val before = dump()
        launchSettings {
            compose.waitUntil(10_000) { SettingsViewModel.current != null }
            SettingsViewModel.current!!.onImportPicked(uri(f))
            compose.waitForTag(TestTags.SETTINGS_IMPORT_DIALOG)
            val active = runBlocking { container.writes.run { container.workouts.startWorkout() } }
            compose.waitUntilGone(hasTestTag(TestTags.SETTINGS_IMPORT_DIALOG))
            runBlocking { container.writes.run { container.workouts.deleteWorkout(active) } }
            compose.waitUntil(10_000) { runBlocking { container.workouts.getActiveWorkout() } == null }
            // Give a returning dialog time to show up; it must not.
            Thread.sleep(1_000)
            compose.waitForIdle()
            compose.onAllNodes(hasTestTag(TestTags.SETTINGS_IMPORT_DIALOG)).assertCountEquals(0)
            assertEquals(before, dump())
        }
    }

    @Test
    fun importFromIsRefusedWhileAWorkoutIsActive() {
        logWorkout("Kept")
        val vm = newViewModel()
        val f = file("active.json")
        export(vm, f)
        runBlocking { container.writes.run { container.workouts.startWorkout() } }
        val before = dump()
        vm.importFrom(uri(f))
        assertEquals(SettingsViewModel.WORKOUT_ACTIVE_MESSAGE, message(vm))
        assertEquals(before, dump())
    }

    @Test
    fun aSwitchFallsBackToTheStoredValueWhenItsWriteFails() {
        val db = container.database.openHelper.writableDatabase
        db.execSQL(
            "CREATE TRIGGER fail_celebrations BEFORE INSERT ON settings WHEN NEW.key = 'celebrations_enabled' " +
                "BEGIN SELECT RAISE(ABORT, 'no'); END",
        )
        val vm = newViewModel()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val job = scope.launch { vm.state.collect { } }
        try {
            runBlocking { withTimeout(10_000) { vm.state.first { it.loaded && it.celebrations } } }
            vm.setCelebrations(false)
            runBlocking { withTimeout(10_000) { vm.state.first { !it.celebrations } } }
            drain()
            runBlocking { withTimeout(10_000) { vm.state.first { it.celebrations } } }
            assertTrue(runBlocking { container.settings.celebrationsEnabled() })
        } finally {
            job.cancel()
            db.execSQL("DROP TRIGGER IF EXISTS fail_celebrations")
        }
    }

    @Test
    fun theSkipDayAlarmFollowsAnImportedSetting() {
        val vm = newViewModel()
        val f = file("skip-off.json")
        export(vm, f)
        val text = f.readText()
        val on = "{\"key\":\"skip_day_enabled\",\"value\":\"1\"}"
        assertTrue(text.contains(on))
        f.writeText(text.replace(on, "{\"key\":\"skip_day_enabled\",\"value\":\"0\"}"))
        val scheduler = SkipDayScheduler(context, container.settings, container.clock)
        runBlocking { scheduler.sync() }
        assertTrue(scheduler.isScheduled())
        try {
            vm.importFrom(uri(f))
            assertTrue(message(vm).startsWith("Backup restored"))
            assertFalse(runBlocking { container.settings.skipDayEnabled() })
            compose.waitUntil(10_000) { !scheduler.isScheduled() }
        } finally {
            scheduler.cancel()
        }
    }

    @Test
    fun pickingAFileAsksForConfirmationAndCancelImportsNothing() {
        logWorkout("Kept")
        val vm = newViewModel()
        val f = file("confirm.json")
        export(vm, f)
        logWorkout("Added after export")
        val before = dump()
        launchSettings {
            compose.waitUntil(10_000) { SettingsViewModel.current != null }
            SettingsViewModel.current!!.onImportPicked(uri(f))
            compose.waitForTag(TestTags.SETTINGS_IMPORT_DIALOG)
            compose.onNodeWithText("Replace all data?").assertIsDisplayed()
            compose.onNodeWithText(
                "Importing this backup deletes everything currently in Setlist and replaces it with the backup. This cannot be undone.",
            ).assertIsDisplayed()
            compose.onNodeWithTag(TestTags.SETTINGS_IMPORT_CANCEL).performClick()
            compose.waitUntilGone(hasTestTag(TestTags.SETTINGS_IMPORT_DIALOG))
            assertEquals(before, dump())

            SettingsViewModel.current!!.onImportPicked(uri(f))
            compose.waitForTag(TestTags.SETTINGS_IMPORT_DIALOG)
            compose.onNodeWithTag(TestTags.SETTINGS_IMPORT_CONFIRM).performClick()
            compose.waitFor(hasText("Backup restored", substring = true))
            assertNotEquals(before, dump())
            val names = runBlocking { container.workouts.finishedWorkouts.first() }.map { it.name }
            assertEquals(listOf("Kept"), names)
        }
    }
}
