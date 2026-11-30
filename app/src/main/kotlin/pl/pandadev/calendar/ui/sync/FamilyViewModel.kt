package pl.pandadev.calendar.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.pandadev.calendar.core.model.Device
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.ReminderDefaults
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.sync.SyncEngine
import pl.pandadev.calendar.data.sync.SyncScheduler
import pl.pandadev.calendar.data.sync.SyncStatus
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.observeFamily

data class FamilyUiState(
    val family: FamilyState,
    val sync: SyncStatus,
    val devices: List<Device>,
    val thisDeviceId: String,
    val now: Instant,
    val reminderDefaults: ReminderDefaults,
)

class FamilyViewModel(
    private val store: LocalStore,
    engine: SyncEngine,
    private val scheduler: SyncScheduler,
    private val clock: Clock,
) : ViewModel() {
    val state: StateFlow<FamilyUiState?> = combine(
        store.observeFamily(),
        engine.observeStatus(),
        store.observeAll(EntityKind.DEVICE),
        flow { emit(store.deviceId()) },
        store.observeReminderDefaults(),
    ) { family, sync, devices, deviceId, defaults ->
        val phones = devices.filterNot { it.retired }.sortedBy { it.label }
        FamilyUiState(family, sync, phones, deviceId, clock.instant(), defaults)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun syncNow() = scheduler.syncNow()

    fun setReminderDefaults(defaults: ReminderDefaults) {
        viewModelScope.launch { store.setReminderDefaults(defaults) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
