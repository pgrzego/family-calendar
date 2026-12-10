package pl.pandadev.calendar.ui.agenda

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import pl.pandadev.calendar.core.model.Audience
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Recurrence

class MonthGridTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private val me = "6f1c2a0e-0000-4000-8000-000000000002"
    private val kid = "6f1c2a0e-0000-4000-8000-000000000003"
    private val december = YearMonth.of(2026, 12)

    private fun timed(id: String, start: String, end: String, audience: Audience = Audience.EVERYONE) = Event(
        id = id,
        calendarId = "calendar",
        title = id,
        time = EventTime.Timed(LocalDateTime.parse(start), LocalDateTime.parse(end), warsaw),
        audience = audience,
    )

    /** The grid's days that have events, as the list holds them. */
    private fun gridDays(events: List<Event>, month: YearMonth, zone: ZoneId, memberFilter: String?): List<AgendaDay> {
        val first = MonthGrid.firstDay(month)
        return Agenda.days(events, first, first.plusDays(MonthGrid.dayCount(month)), zone, memberFilter)
    }

    @Test
    fun gridIsWholeWeeksFromMonday() {
        // December 2026: Monday 30 November to Sunday 3 January.
        assertEquals(LocalDate.parse("2026-11-30"), MonthGrid.firstDay(december))
        assertEquals(35, MonthGrid.dayCount(december))
        // February 2027 starts on a Monday and ends on a Sunday; August 2026 needs six weeks.
        assertEquals(28, MonthGrid.dayCount(YearMonth.of(2027, 2)))
        assertEquals(42, MonthGrid.dayCount(YearMonth.of(2026, 8)))
    }

    @Test
    fun cellsHaveDotsAndMarkTheNeighbouringMonths() {
        val swimming = timed(
            "swimming",
            "2026-12-03T17:30",
            "2026-12-03T18:30",
            Audience.of(setOf(kid)),
        ).copy(recurrence = Recurrence("FREQ=WEEKLY"))
        val newYear = timed("new-year", "2026-12-31T20:00", "2027-01-01T02:00")
        val days = gridDays(listOf(swimming, newYear), december, warsaw, memberFilter = null)
        val cells = MonthGrid.cells(december, days, memberOrder = listOf(me, kid))

        assertEquals(35, cells.size)
        assertEquals(listOf(false, true), listOf(cells.first().inMonth, cells[1].inMonth))
        val byDate = cells.associateBy { it.date }
        assertEquals(listOf(kid), byDate.getValue(LocalDate.parse("2026-12-03")).dots)
        assertEquals(listOf(kid, null), byDate.getValue(LocalDate.parse("2026-12-31")).dots)
        // The party runs past midnight, so it shows on 1 January too, greyed as the next month.
        val firstOfJanuary = byDate.getValue(LocalDate.parse("2027-01-01"))
        assertEquals(listOf<String?>(null), firstOfJanuary.dots)
        assertEquals(false, firstOfJanuary.inMonth)
    }

    @Test
    fun filterLeavesOutOtherPeoplesEvents() {
        val gym = timed("gym", "2026-12-08T19:00", "2026-12-08T20:00", Audience.of(setOf(me)))
        val days = gridDays(listOf(gym), december, warsaw, memberFilter = kid)
        assertEquals(emptyList<String?>(), MonthGrid.cells(december, days, listOf(me, kid)).flatMap { it.dots })
    }
}
