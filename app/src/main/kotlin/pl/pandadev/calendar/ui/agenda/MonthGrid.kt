package pl.pandadev.calendar.ui.agenda

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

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

    /** Every day of the grid, Monday first, with dots from [days] (the list's days; see [Agenda.days]). */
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
