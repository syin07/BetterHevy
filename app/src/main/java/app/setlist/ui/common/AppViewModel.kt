package app.setlist.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.setlist.AppContainer
import app.setlist.SetlistApp

/** The app's dependency container, from any composable. */
@Composable
fun appContainer(): AppContainer =
    (LocalContext.current.applicationContext as SetlistApp).container

/**
 * Creates or returns a screen's view model, built from the [AppContainer].
 *
 *     val vm = appViewModel { HomeViewModel(it.workouts, it.writes) }
 */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    crossinline create: (AppContainer) -> VM,
): VM {
    val container = appContainer()
    return viewModel(
        key = key,
        factory = viewModelFactory { initializer { create(container) } },
    )
}
