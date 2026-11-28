package app.setlist

import android.content.Context
import app.setlist.core.Clock
import app.setlist.data.BackupRepository
import app.setlist.data.ExerciseRepository
import app.setlist.data.ProgressRepository
import app.setlist.data.RoutineRepository
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.db.SetlistDatabase
import app.setlist.platform.AlarmSetter
import app.setlist.platform.AndroidAlarmSetter
import app.setlist.platform.RestTimer
import app.setlist.platform.SkipDayCheck
import app.setlist.platform.SkipDayController
import app.setlist.platform.SkipDayScheduler
import app.setlist.platform.WorkoutNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.Locale

/**
 * Manual dependency injection (PRD 3): one container owned by [SetlistApp], handed to
 * view models through `appViewModel { }`.
 */
class AppContainer(
    context: Context,
    val database: SetlistDatabase = SetlistDatabase.build(context),
    val clock: Clock = Clock.SYSTEM,
    /** Tests pass a fake so no real alarm is registered from a test clock. */
    restAlarms: AlarmSetter = AndroidAlarmSetter(context),
    /** Tests pass a counter; the default vibrates the phone once. */
    restVibrate: (() -> Unit)? = null,
) {
    /** Lives as long as the process. Use it for work that must outlive a screen. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** All user-initiated database writes go through here, in order. */
    val writes = WriteQueue(appScope)

    val settings = SettingsRepository(database.settingsDao())
    val exercises = ExerciseRepository(database, clock)
    val workouts = WorkoutRepository(database, clock)
    val routines = RoutineRepository(database, clock)
    val backup = BackupRepository(database, clock)
    val progress = ProgressRepository(database, clock)

    /** Test hook: when set, overrides whether the workout notification may be posted. */
    @Volatile
    var canPostOverride: Boolean? = null

    val workoutNotifier = WorkoutNotifier(
        context,
        workouts,
        appScope,
        canPost = { canPostOverride ?: WorkoutNotifier.defaultCanPost(context) },
    )

    /** The 20:00 skip-day notification (PRD 4.8). Settings calls `skipDay.onSettingChanged()`. */
    val skipDay = SkipDayController(
        check = SkipDayCheck(
            context,
            settings,
            workouts,
            clock,
            canPost = { canPostOverride ?: WorkoutNotifier.defaultCanPost(context) },
        )::run,
        scheduler = SkipDayScheduler(context, settings, clock),
        scope = appScope,
    )

    /** The rest countdown after a ticked set (PRD 4.3). */
    val restTimer = RestTimer(
        context,
        settings,
        workouts,
        clock,
        appScope,
        alarms = restAlarms,
        isForeground = { (context.applicationContext as? SetlistApp)?.activityResumed == true },
        canPost = { canPostOverride ?: WorkoutNotifier.defaultCanPost(context) },
        vibrate = restVibrate ?: RestTimer.defaultVibrate(context),
    )

    fun onAppStart() {
        workoutNotifier.start()
        restTimer.onAppStart()
        skipDay.onAppStart()
        // Through the queue, so the library is in place before any user write runs.
        writes.post { settings.initialiseUnitsIfNeeded(Locale.getDefault().country) }
        writes.post { exercises.seedBuiltInsIfNeeded() }
    }
}
