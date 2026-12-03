package pl.pandadev.calendar.ui.agenda

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.TimeRange

/**
 * One day in the month grid. [inMonth] is false for the days of the neighbouring months that fill
 * the first and last week. [dots] are whose events the day has (see [Agenda.dots]).
 */
data class MonthCell(val date: LocalDate, val inMonth: Boolean, val dots: List<String?>)

/**
 * The month grid that the Agenda's week strip opens into. Pure, so it is unit-tested on the
 * computer.
 */
object MonthGrid {
    /** The grid starts on the Monday on or before the month's first day. */
    fun firstDay(month: YearMonth): LocalDate = Agenda.weekStart(month.atDay(1))

    /** Whole weeks, up to the Sunday on or after the month's last day: 28 to 42 days. */
    fun dayCount(month: YearMonth): Long {
        val lastDay = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        return ChronoUnit.DAYS.between(firstDay(month), lastDay) + 1
    }

    /** The span of the whole grid, to load its events. */
    fun range(month: YearMonth, zone: ZoneId): TimeRange = TimeRange(
        firstDay(month).atStartOfDay(zone).toInstant(),
        firstDay(month).plusDays(dayCount(month)).atStartOfDay(zone).toInstant(),
    )

    /** The grid's days that have events, with their events (see [Agenda.days]). */
    fun days(events: List<Event>, month: YearMonth, zone: ZoneId, memberFilter: String?): List<AgendaDay> =
        Agenda.days(events, firstDay(month), dayCount(month), zone, memberFilter)

    /** Every day of the grid, Monday first, with dots from [days]. */
    fun cells(month: YearMonth, days: List<AgendaDay>, memberOrder: List<String>): List<MonthCell> {
        val byDate = days.associateBy { it.date }
        val first = firstDay(month)
        return (0 until dayCount(month)).map { offset ->
            val date = first.plusDays(offset)
            val dots = byDate[date]?.let { Agenda.dots(it, memberOrder) }.orEmpty()
            MonthCell(date, YearMonth.from(date) == month, dots)
        }
    }
}
