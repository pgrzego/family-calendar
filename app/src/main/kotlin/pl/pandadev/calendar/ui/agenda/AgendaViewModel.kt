package pl.pandadev.calendar.ui.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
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
    /** The selected week's days that have events. */
    val days: List<AgendaDay>,
    /** The selected day's month, for the opened calendar. */
    val cells: List<MonthCell>,
) {
    val monday: LocalDate get() = Agenda.weekStart(selectedDay)

    /** What the list shows: the selected day's events, in display order. */
    val selectedItems: List<AgendaItem>
        get() = days.firstOrNull { it.date == selectedDay }?.items.orEmpty()
}

class AgendaViewModel(
    store: LocalStore,
    clock: Clock,
    private val zone: () -> ZoneId,
) : ViewModel() {
    private data class Selection(val day: LocalDate, val memberFilter: String?)

    private val today: LocalDate = LocalDate.now(clock.withZone(zone()))
    private val selection = MutableStateFlow(Selection(today, memberFilter = null))

    /** The selected day's month grid covers its week too, so one query serves both. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val monthEvents = selection
        .map { YearMonth.from(it.day) }
        .distinctUntilChanged()
        .flatMapLatest { month ->
            store.observeEvents(MonthGrid.range(month, zone())).map { events -> month to events }
        }

    val state: StateFlow<AgendaUiState?> =
        combine(selection, monthEvents, store.observeFamily()) { selected, (month, events), family ->
            // Right after moving to another month its events are still loading: keep showing the last state.
            if (YearMonth.from(selected.day) != month) return@combine null
            val zone = zone()
            val monthDays = MonthGrid.days(events, month, zone, selected.memberFilter)
            AgendaUiState(
                today = today,
                selectedDay = selected.day,
                memberFilter = selected.memberFilter,
                family = family,
                days = Agenda.week(events, Agenda.weekStart(selected.day), zone, selected.memberFilter),
                cells = MonthGrid.cells(month, monthDays, family.members.map { it.id }),
            )
        }.filterNotNull().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun selectDay(day: LocalDate) = selection.update { it.copy(day = day) }

    fun showPreviousWeek() = selection.update { it.copy(day = it.day.minusWeeks(1)) }

    fun showNextWeek() = selection.update { it.copy(day = it.day.plusWeeks(1)) }

    fun showPreviousMonth() = selection.update { it.copy(day = it.day.minusMonths(1)) }

    fun showNextMonth() = selection.update { it.copy(day = it.day.plusMonths(1)) }

    fun showToday() = selection.update { it.copy(day = today) }

    fun setMemberFilter(memberId: String?) = selection.update { it.copy(memberFilter = memberId) }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
