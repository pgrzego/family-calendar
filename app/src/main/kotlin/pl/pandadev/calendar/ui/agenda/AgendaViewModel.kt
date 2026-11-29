package pl.pandadev.calendar.ui.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.observeFamily

data class AgendaUiState(
    val today: LocalDate,
    val selectedDay: LocalDate,
    /** Member id, or null for everyone's events. */
    val memberFilter: String?,
    val family: FamilyState,
    val days: List<AgendaDay>,
) {
    val monday: LocalDate get() = Agenda.weekStart(selectedDay)
}

class AgendaViewModel(
    store: LocalStore,
    clock: Clock,
    private val zone: () -> ZoneId,
) : ViewModel() {
    private data class Selection(val day: LocalDate, val memberFilter: String?)

    private val today: LocalDate = LocalDate.now(clock.withZone(zone()))
    private val selection = MutableStateFlow(Selection(today, memberFilter = null))

    @OptIn(ExperimentalCoroutinesApi::class)
    private val weekEvents = selection
        .map { Agenda.weekStart(it.day) }
        .distinctUntilChanged()
        .flatMapLatest { monday ->
            store.observeEvents(Agenda.weekRange(monday, zone())).map { events -> monday to events }
        }

    val state: StateFlow<AgendaUiState?> =
        combine(selection, weekEvents, store.observeFamily()) { selected, (monday, events), family ->
            AgendaUiState(
                today = today,
                selectedDay = selected.day,
                memberFilter = selected.memberFilter,
                family = family,
                days = Agenda.week(events, monday, zone(), selected.memberFilter),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun selectDay(day: LocalDate) = selection.update { it.copy(day = day) }

    fun showPreviousWeek() = selection.update { it.copy(day = it.day.minusWeeks(1)) }

    fun showNextWeek() = selection.update { it.copy(day = it.day.plusWeeks(1)) }

    fun showToday() = selection.update { it.copy(day = today) }

    fun setMemberFilter(memberId: String?) = selection.update { it.copy(memberFilter = memberId) }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
