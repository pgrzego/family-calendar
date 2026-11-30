package pl.pandadev.calendar.ui.sync

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.local.SaveResult
import pl.pandadev.calendar.data.sync.JoinResult
import pl.pandadev.calendar.data.sync.SyncEngine
import pl.pandadev.calendar.data.sync.SyncError
import pl.pandadev.calendar.data.sync.SyncScheduler
import pl.pandadev.calendar.data.sync.SyncStatus
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.observeFamily

enum class JoinMessage { INVALID_CODE, FAMILY_NOT_FOUND, WRONG_CODE, ALREADY_SET_UP, SCAN_FAILED }

data class JoinUiState(
    val working: Boolean = false,
    val message: JoinMessage? = null,
    val syncError: SyncError? = null,
)

/** New phone: joins the family with the scanned pairing code. */
class JoinViewModel(private val engine: SyncEngine) : ViewModel() {
    private val mutableState = MutableStateFlow(JoinUiState())
    val state: StateFlow<JoinUiState> = mutableState.asStateFlow()

    fun join(code: String) {
        if (mutableState.value.working) return
        mutableState.update { JoinUiState(working = true) }
        viewModelScope.launch {
            // On success the app moves on by itself once the family's data has arrived.
            val result = engine.join(code)
            mutableState.update {
                when (result) {
                    JoinResult.Joined -> it.copy(working = false)
                    JoinResult.InvalidCode -> JoinUiState(message = JoinMessage.INVALID_CODE)
                    JoinResult.FamilyNotFound -> JoinUiState(message = JoinMessage.FAMILY_NOT_FOUND)
                    JoinResult.WrongCode -> JoinUiState(message = JoinMessage.WRONG_CODE)
                    JoinResult.AlreadySetUp -> JoinUiState(message = JoinMessage.ALREADY_SET_UP)
                    is JoinResult.Failed -> JoinUiState(syncError = result.error)
                }
            }
        }
    }

    fun scanFailed() = mutableState.update { JoinUiState(message = JoinMessage.SCAN_FAILED) }
}

/** Joined, waiting for the family's data to arrive. */
class DownloadingViewModel(engine: SyncEngine, private val scheduler: SyncScheduler) : ViewModel() {
    val status: StateFlow<SyncStatus?> =
        engine.observeStatus().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun retry() = scheduler.syncNow()
}

/** Joined phone: which member uses it. */
class ChooseMemberViewModel(
    store: LocalStore,
    private val engine: SyncEngine,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    val family: StateFlow<FamilyState> = store.observeFamily()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FamilyState())

    fun choose(memberId: String) {
        viewModelScope.launch {
            // On success the app shows the agenda by itself.
            if (engine.completeJoin(memberId, Build.MODEL) == SaveResult.Saved) scheduler.syncNow()
        }
    }
}

private const val STOP_TIMEOUT_MILLIS = 5_000L
