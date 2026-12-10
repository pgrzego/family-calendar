package pl.pandadev.calendar.ui.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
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
    /** The days with events in the years the list holds ([Agenda.listYears]): the list, and the calendar's dots. */
    val days: List<AgendaDay>,
    /** The selected day's month, for the opened calendar. */
    val cells: List<MonthCell>,
    /**
     * Changes each time the calendar, Today or the person filter sets the selection; the list then
     * scrolls to [selectedDay]. The list's own scrolling leaves it as it is.
     */
    val scrollRequest: Int,
) {
    val monday: LocalDate get() = Agenda.weekStart(selectedDay)
}

class AgendaViewModel(
    store: LocalStore,
    clock: Clock,
    private val zone: () -> ZoneId,
) : ViewModel() {
    private data class Selection(val day: LocalDate, val memberFilter: String?, val scrollRequest: Int = 0)

    /** The list's days for [years], with [memberFilter] applied. */
    private data class Loaded(val years: IntRange, val memberFilter: String?, val days: List<AgendaDay>)

    private val today: LocalDate = LocalDate.now(clock.withZone(zone()))
    private val selection = MutableStateFlow(Selection(today, memberFilter = null))

    /** One query serves the list, the week and the month; it is reloaded when the selection enters another year. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val loaded = selection
        .map { Agenda.listYears(it.day) to it.memberFilter }
        .distinctUntilChanged()
        .flatMapLatest { (years, memberFilter) ->
            val zone = zone()
            val first = LocalDate.of(years.first, 1, 1)
            val end = LocalDate.of(years.last + 1, 1, 1)
            store.observeEvents(Agenda.range(first, end, zone)).map { events ->
                Loaded(years, memberFilter, Agenda.days(events, first, end, zone, memberFilter))
            }
        }
        .flowOn(Dispatchers.Default)

    val state: StateFlow<AgendaUiState?> =
        combine(selection, loaded, store.observeFamily()) { selected, list, family ->
            // Until the list has the selected day's year and filter, keep showing the last state.
            if (selected.day.year !in list.years || selected.memberFilter != list.memberFilter) return@combine null
            AgendaUiState(
                today = today,
                selectedDay = selected.day,
                memberFilter = selected.memberFilter,
                family = family,
                days = list.days,
                cells = MonthGrid.cells(YearMonth.from(selected.day), list.days, family.members.map { it.id }),
                scrollRequest = selected.scrollRequest,
            )
        }.filterNotNull().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun selectDay(day: LocalDate) = move { day }

    /** The day at the top of the list, as the user scrolls it: the list is already there. */
    fun selectFromList(day: LocalDate) = selection.update { it.copy(day = day) }

    fun showPreviousWeek() = move { it.minusWeeks(1) }

    fun showNextWeek() = move { it.plusWeeks(1) }

    fun showPreviousMonth() = move { it.minusMonths(1) }

    fun showNextMonth() = move { it.plusMonths(1) }

    fun showToday() = move { today }

    fun setMemberFilter(memberId: String?) =
        selection.update { it.copy(memberFilter = memberId, scrollRequest = it.scrollRequest + 1) }

    /** A new selection from the calendar or Today, which the list scrolls to. */
    private fun move(to: (LocalDate) -> LocalDate) =
        selection.update { it.copy(day = to(it.day), scrollRequest = it.scrollRequest + 1) }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
