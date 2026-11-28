package app.setlist.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.setlist.MainActivity
import app.setlist.R
import app.setlist.WriteQueue
import app.setlist.core.formatClock
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.Workout
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appContainer
import app.setlist.ui.common.appViewModel
import app.setlist.ui.common.rememberElapsedSeconds
import app.setlist.ui.exercises.ExercisePickerScreen
import app.setlist.ui.history.HistoryScreen
import app.setlist.ui.history.WorkoutDetailScreen
import app.setlist.ui.home.HomeScreen
import app.setlist.ui.progress.ExerciseGraphScreen
import app.setlist.ui.progress.ProgressScreen
import app.setlist.ui.routines.RoutineEditorScreen
import app.setlist.ui.settings.SettingsScreen
import app.setlist.ui.summary.WorkoutSummaryScreen
import app.setlist.ui.workout.ActiveWorkoutScreen
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** Navigation routes. Tabs are top-level; everything else opens above them. */
object Routes {
    const val HOME = "home"
    const val HISTORY = "history"
    const val PROGRESS = "progress"
    const val SETTINGS = "settings"

    /** The active workout, full-screen above the tabs (PRD 4.1). */
    const val WORKOUT = "workout"

    /** The exercise picker, full-screen above the active workout (PRD 4.3). */
    const val PICK_EXERCISE = "exercises/pick"

    /** The routine editor; the id is -1 for a new routine (PRD 4.2). */
    const val ROUTINE_EDITOR = "routines/edit/{id}"

    /** The exercise picker opened from the routine editor; it hands the id back to the editor. */
    const val PICK_ROUTINE_EXERCISE = "routines/pick"

    /** One finished workout, full-screen above the tabs (PRD 4.6). */
    const val WORKOUT_DETAIL = "history/{workoutId}"

    fun workoutDetail(workoutId: Long) = "history/$workoutId"

    fun routineEditor(routineId: Long?) = "routines/edit/${routineId ?: -1L}"

    /** Key on the editor's back stack entry that carries the picked exercise id. */
    const val PICKED_EXERCISE_KEY = "pickedExerciseId"
    /** One exercise's graph, full-screen above the Progress tab (PRD 4.7). */
    const val EXERCISE_GRAPH = "progress/exercise/{exerciseId}"
    fun exerciseGraph(exerciseId: Long) = "progress/exercise/$exerciseId"

    /** The summary shown after finishing a workout (PRD 4.8). */
    const val SUMMARY = "summary/{workoutId}"
    fun summary(workoutId: Long) = "summary/$workoutId"
}

private data class Tab(val route: String, val label: String, val iconRes: Int, val tag: String)

private val Tabs = listOf(
    Tab(Routes.HOME, "Home", R.drawable.ic_home, TestTags.TAB_HOME),
    Tab(Routes.HISTORY, "History", R.drawable.ic_history, TestTags.TAB_HISTORY),
    Tab(Routes.PROGRESS, "Progress", R.drawable.ic_chart, TestTags.TAB_PROGRESS),
    Tab(Routes.SETTINGS, "Settings", R.drawable.ic_settings, TestTags.TAB_SETTINGS),
)

class RootViewModel(private val workouts: WorkoutRepository, private val writes: WriteQueue) : ViewModel() {
    val activeWorkout: StateFlow<Workout?> =
        workouts.activeWorkout.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Adds an exercise card to the active workout, if there is one. */
    fun addToActiveWorkout(exerciseId: Long) {
        writes.post { workouts.getActiveWorkout()?.let { workouts.addExercise(it.id, exerciseId) } }
    }
}

/** Switches tabs the standard way: one copy of each tab, state kept. */
fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

fun NavHostController.openWorkout() {
    // Return to the workout if it is already open (for example under the exercise picker).
    if (!popBackStack(Routes.WORKOUT, inclusive = false)) {
        navigate(Routes.WORKOUT) { launchSingleTop = true }
    }
}

/**
 * @param openRequest a screen a notification asked for ([MainActivity.OPEN_WORKOUT] or
 *   [MainActivity.OPEN_HOME]), or null. Handled once, then [onOpenRequestHandled] is called.
 */
@Composable
fun SetlistRoot(openRequest: String? = null, onOpenRequestHandled: () -> Unit = {}) {
    val nav = rememberNavController()
    val rootVm = appViewModel { RootViewModel(it.workouts, it.writes) }
    val activeWorkout by rootVm.activeWorkout.collectAsStateWithLifecycle()
    // The id of the workout the workout screen shows, kept after it finishes so the
    // summary can open for it.
    var lastActiveId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(activeWorkout?.id) {
        activeWorkout?.id?.let { lastActiveId = it }
    }

    LaunchedEffect(openRequest) {
        when (openRequest) {
            null -> return@LaunchedEffect
            // The workout screen closes itself if no workout is active.
            MainActivity.OPEN_WORKOUT -> nav.openWorkout()
            else -> {
                nav.popBackStack(Routes.HOME, inclusive = false)
            }
        }
        onOpenRequestHandled()
    }
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    // The picker closes if the workout ends underneath it. Only after the workout has
    // been seen, since the first value of the flow is a placeholder null.
    var sawActive by remember { mutableStateOf(false) }
    LaunchedEffect(activeWorkout, currentRoute) {
        if (activeWorkout != null) {
            sawActive = true
        } else if (sawActive && currentRoute == Routes.PICK_EXERCISE) {
            nav.popBackStack(Routes.PICK_EXERCISE, inclusive = true)
        }
    }
    val onTab = currentRoute == null || Tabs.any { it.route == currentRoute }

    // A write that failed must never be silent (PRD 2.3).
    val writes = appContainer().writes
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(writes) {
        writes.failures.collect {
            snackbar.showSnackbar("That did not go through. Please try again.")
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (onTab) {
                Column {
                    activeWorkout?.let { workout ->
                        ActiveWorkoutBar(workout = workout, onClick = { nav.openWorkout() })
                    }
                    NavigationBar {
                        Tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { nav.navigateToTab(tab.route) },
                                icon = { Icon(painterResource(tab.iconRes), contentDescription = null) },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.tag),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onOpenWorkout = { nav.openWorkout() },
                    onEditRoutine = { id -> nav.navigate(Routes.routineEditor(id)) { launchSingleTop = true } },
                )
            }
            composable(Routes.PROGRESS) {
                ProgressScreen(onOpenExercise = { id ->
                    nav.navigate(Routes.exerciseGraph(id)) { launchSingleTop = true }
                })
            }
            composable(
                Routes.EXERCISE_GRAPH,
                arguments = listOf(navArgument("exerciseId") { type = NavType.LongType }),
            ) { entry ->
                ExerciseGraphScreen(
                    exerciseId = entry.arguments?.getLong("exerciseId") ?: 0L,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.HISTORY) {
                HistoryScreen(
                    onOpenWorkout = { id -> nav.navigate(Routes.workoutDetail(id)) { launchSingleTop = true } },
                )
            }
            composable(
                Routes.WORKOUT_DETAIL,
                arguments = listOf(navArgument("workoutId") { type = NavType.LongType }),
            ) { entry ->
                WorkoutDetailScreen(
                    workoutId = entry.arguments?.getLong("workoutId") ?: 0L,
                    // By route, so a second call (back after a delete, say) cannot pop the tab underneath.
                    onBack = { nav.popBackStack(Routes.WORKOUT_DETAIL, inclusive = true) },
                    onOpenActiveWorkout = {
                        nav.popBackStack(Routes.WORKOUT_DETAIL, inclusive = true)
                        nav.openWorkout()
                    },
                )
            }
            composable(Routes.SETTINGS) { SettingsScreen() }
            composable(Routes.WORKOUT) {
                ActiveWorkoutScreen(
                    onClose = { nav.popBackStack(Routes.WORKOUT, inclusive = true) },
                    onAddExercise = { nav.navigate(Routes.PICK_EXERCISE) { launchSingleTop = true } },
                    onFinished = {
                        nav.popBackStack(Routes.WORKOUT, inclusive = true)
                        val id = lastActiveId
                        if (id != null) {
                            nav.navigate(Routes.summary(id)) { launchSingleTop = true }
                        } else {
                            nav.navigateToTab(Routes.HISTORY)
                        }
                    },
                )
            }
            composable(
                Routes.SUMMARY,
                arguments = listOf(navArgument("workoutId") { type = NavType.LongType }),
            ) { entry ->
                WorkoutSummaryScreen(
                    workoutId = entry.arguments?.getLong("workoutId") ?: 0L,
                    onDone = {
                        if (!nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigateToTab(Routes.HOME)
                    },
                )
            }
            composable(
                Routes.ROUTINE_EDITOR,
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                val routineId = entry.arguments?.getLong("id")?.takeIf { it >= 0 }
                val picked by entry.savedStateHandle
                    .getStateFlow<Long?>(Routes.PICKED_EXERCISE_KEY, null)
                    .collectAsStateWithLifecycle()
                RoutineEditorScreen(
                    routineId = routineId,
                    onDone = { nav.popBackStack(Routes.ROUTINE_EDITOR, inclusive = true) },
                    onPickExercise = { nav.navigate(Routes.PICK_ROUTINE_EXERCISE) { launchSingleTop = true } },
                    pickedExercise = picked,
                    onPickedConsumed = { entry.savedStateHandle[Routes.PICKED_EXERCISE_KEY] = null },
                )
            }
            composable(Routes.PICK_ROUTINE_EXERCISE) {
                ExercisePickerScreen(
                    onPicked = { id ->
                        nav.previousBackStackEntry?.savedStateHandle?.set(Routes.PICKED_EXERCISE_KEY, id)
                        nav.popBackStack(Routes.PICK_ROUTINE_EXERCISE, inclusive = true)
                    },
                    onClose = { nav.popBackStack(Routes.PICK_ROUTINE_EXERCISE, inclusive = true) },
                )
            }
            composable(Routes.PICK_EXERCISE) {
                ExercisePickerScreen(
                    onPicked = { id ->
                        rootVm.addToActiveWorkout(id)
                        nav.popBackStack(Routes.PICK_EXERCISE, inclusive = true)
                    },
                    onClose = { nav.popBackStack(Routes.PICK_EXERCISE, inclusive = true) },
                )
            }
        }
    }
}

/**
 * Shown above the bottom navigation while a workout is active and its screen is
 * closed: workout name and running timer; tapping it reopens the workout (PRD 4.1).
 */
@Composable
private fun ActiveWorkoutBar(workout: Workout, onClick: () -> Unit) {
    val elapsed by rememberElapsedSeconds(workout.startedAt)
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Reopen workout", onClick = onClick)
            .testTag(TestTags.ACTIVE_WORKOUT_BAR),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                workout.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                formatClock(elapsed),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}
