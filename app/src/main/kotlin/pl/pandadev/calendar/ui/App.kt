package pl.pandadev.calendar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.sync.SyncEngine
import pl.pandadev.calendar.reminders.EventLink
import pl.pandadev.calendar.ui.setup.SetupScreen
import pl.pandadev.calendar.ui.sync.ChooseMemberScreen
import pl.pandadev.calendar.ui.sync.DownloadingScreen
import pl.pandadev.calendar.ui.sync.JoinScreen

sealed interface AppState {
    data object Loading : AppState

    /** First launch: no family on this phone yet. */
    data object NeedsSetup : AppState

    /** Joined a family; its data hasn't arrived yet. */
    data object Downloading : AppState

    /** Joined a family; which member uses this phone? */
    data object ChooseMember : AppState

    data object Ready : AppState
}

class AppViewModel(store: LocalStore, sync: SyncEngine) : ViewModel() {
    val state: StateFlow<AppState> = combine(
        store.observeAll(EntityKind.FAMILY),
        store.observeMyMemberId(),
        sync.observeStatus(),
    ) { families, me, status ->
        when {
            families.isNotEmpty() && me != null -> AppState.Ready
            families.isNotEmpty() -> AppState.ChooseMember
            status.configured -> AppState.Downloading
            else -> AppState.NeedsSetup
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AppState.Loading)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/**
 * Root of the UI: family setup or joining on first launch, the main screens afterwards.
 * [eventToOpen] comes from a tapped reminder; it waits until the main screens show.
 */
@Composable
fun App(eventToOpen: EventLink?, onEventOpened: () -> Unit) {
    val viewModel = containerViewModel { AppViewModel(it.localStore, it.syncEngine) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (state) {
        AppState.Loading -> Box(Modifier.fillMaxSize())
        AppState.NeedsSetup -> FirstLaunch()
        AppState.Downloading -> DownloadingScreen()
        AppState.ChooseMember -> ChooseMemberScreen()
        AppState.Ready -> MainNavigation(eventToOpen, onEventOpened)
    }
}

/** Create a new family, or join one from another phone. */
@Composable
private fun FirstLaunch() {
    var joining by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = joining) { joining = false }
    if (joining) {
        JoinScreen(onBack = { joining = false })
    } else {
        SetupScreen(onJoin = { joining = true })
    }
}
