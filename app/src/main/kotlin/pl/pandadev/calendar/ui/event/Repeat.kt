package pl.pandadev.calendar.ui.event

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import pl.pandadev.calendar.core.model.Frequency
import pl.pandadev.calendar.core.model.RecurrenceRule
import pl.pandadev.calendar.core.model.Until
import pl.pandadev.calendar.core.model.WeekdayNum

sealed interface RepeatEnd {
    data object Never : RepeatEnd

    /** The last day an occurrence may start on, inclusive. */
    data class OnDate(val date: LocalDate) : RepeatEnd

    data class After(val count: Int) : RepeatEnd
}

/**
 * The repeat options the editor offers. Everything not stored here follows the start date: the
 * weekday of a weekly event (unless [weekdays] says otherwise), the day or nth weekday of a
 * monthly event, the date of a yearly event. So moving the start moves the series with it.
 */
data class Repeat(
    val frequency: Frequency,
    val interval: Int = 1,
    /** Weekly only. Empty means the start's weekday. */
    val weekdays: Set<DayOfWeek> = emptySet(),
    /** Monthly only: on the start's nth weekday (the second Saturday) instead of its day of the month. */
    val monthlyByWeekday: Boolean = false,
    val end: RepeatEnd = RepeatEnd.Never,
) {
    /** The weekly days for a start date; never empty. */
    fun weekdaysFor(start: LocalDate): Set<DayOfWeek> = weekdays.ifEmpty { setOf(start.dayOfWeek) }

    /** Selects or clears [day], keeping at least one day selected. */
    fun toggleWeekday(day: DayOfWeek, start: LocalDate): Repeat {
        val current = weekdaysFor(start)
        val updated = if (day in current) current - day else current + day
        return when {
            updated.isEmpty() -> this
            updated == setOf(start.dayOfWeek) -> copy(weekdays = emptySet())
            else -> copy(weekdays = updated)
        }
    }

    fun toRule(start: LocalDate, allDay: Boolean, zone: ZoneId): RecurrenceRule = RecurrenceRule(
        frequency = frequency,
        interval = interval,
        byDay = when (frequency) {
            Frequency.WEEKLY -> weekdaysFor(start).sorted().map { WeekdayNum(it) }
            Frequency.MONTHLY ->
                if (monthlyByWeekday) listOf(WeekdayNum(start.dayOfWeek, weekdayOrdinal(start))) else emptyList()
            Frequency.DAILY, Frequency.YEARLY -> emptyList()
        },
        count = (end as? RepeatEnd.After)?.count,
        until = (end as? RepeatEnd.OnDate)?.let { untilFor(it.date, allDay, zone) },
    )

    companion object {
        const val MAX_INTERVAL = 99
        const val MAX_COUNT = 999

        /** Which weekday of its month [date] is: 1 to 4, or -1 for the fifth (which is always the last). */
        fun weekdayOrdinal(date: LocalDate): Int {
            val n = (date.dayOfMonth - 1) / DAYS_PER_WEEK + 1
            return if (n > LAST_NUMBERED) -1 else n
        }

        /** A timed series may start until the end of that day in its zone; an all-day series on that date. */
        fun untilFor(date: LocalDate, allDay: Boolean, zone: ZoneId): Until =
            if (allDay) {
                Until.Date(date)
            } else {
                Until.Utc(date.plusDays(1).atStartOfDay(zone).toInstant().minusSeconds(1))
            }

        /** The editor's view of a stored rule; null if the editor can't show it (it's then kept unchanged). */
        fun from(rule: RecurrenceRule, start: LocalDate, zone: ZoneId): Repeat? {
            if (rule.byMonth.isNotEmpty() || rule.byMonthDay.any { it != start.dayOfMonth }) return null
            if (rule.interval > MAX_INTERVAL || (rule.count ?: 0) > MAX_COUNT) return null
            val end = when (val until = rule.until) {
                null -> rule.count?.let { RepeatEnd.After(it) } ?: RepeatEnd.Never
                is Until.Date -> RepeatEnd.OnDate(until.date)
                is Until.Utc -> RepeatEnd.OnDate(until.instant.atZone(zone).toLocalDate())
                is Until.Floating -> RepeatEnd.OnDate(until.dateTime.toLocalDate())
            }
            val base = Repeat(rule.frequency, rule.interval, end = end)
            return when (rule.frequency) {
                Frequency.DAILY, Frequency.YEARLY -> base.takeIf { rule.byDay.isEmpty() }
                Frequency.WEEKLY -> {
                    val days = rule.byDay.map { it.day }.toSet()
                    val readable = rule.byDay.all { it.ordinal == null } &&
                        (rule.weekStart == DayOfWeek.MONDAY || rule.interval == 1)
                    val followsStart = days == setOf(start.dayOfWeek)
                    if (!readable) null else base.copy(weekdays = if (followsStart) emptySet() else days)
                }
                Frequency.MONTHLY -> when {
                    rule.byDay.isEmpty() -> base
                    rule.byMonthDay.isEmpty() &&
                        rule.byDay == listOf(WeekdayNum(start.dayOfWeek, weekdayOrdinal(start))) ->
                        base.copy(monthlyByWeekday = true)
                    else -> null
                }
            }
        }

        private const val DAYS_PER_WEEK = 7
        private const val LAST_NUMBERED = 4
    }
}
