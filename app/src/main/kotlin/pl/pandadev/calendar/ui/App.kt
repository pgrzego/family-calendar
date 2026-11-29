package pl.pandadev.calendar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.ui.setup.SetupScreen

sealed interface AppState {
    data object Loading : AppState

    /** First launch: no family on this phone yet. */
    data object NeedsSetup : AppState

    data object Ready : AppState
}

class AppViewModel(store: LocalStore) : ViewModel() {
    val state: StateFlow<AppState> = store.observeAll(EntityKind.FAMILY)
        .map { families -> if (families.isEmpty()) AppState.NeedsSetup else AppState.Ready }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AppState.Loading)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/** Root of the UI: family setup on first launch, the main screens afterwards. */
@Composable
fun App() {
    val viewModel = containerViewModel { AppViewModel(it.localStore) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (state) {
        AppState.Loading -> Box(Modifier.fillMaxSize())
        AppState.NeedsSetup -> SetupScreen()
        AppState.Ready -> MainNavigation()
    }
}
