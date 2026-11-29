package pl.pandadev.calendar.core.model

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * One occurrence of an event. [originalStart] identifies an occurrence of a series in `exDates`
 * and in overrides (doc/data-model.md, Recurrence); it is null for single events.
 */
public data class Occurrence(
    val event: Event,
    val originalStart: LocalDateTime?,
    val time: EventTime,
)

/** The start as a local date-time; all-day events start at 00:00. Also the key of an occurrence. */
public fun EventTime.startDateTime(): LocalDateTime = when (this) {
    is EventTime.Timed -> start
    is EventTime.AllDay -> startDate.atStartOfDay()
}

public fun EventTime.firstDate(): LocalDate = startDateTime().toLocalDate()

/** The same length of time, starting at [start]. */
public fun EventTime.movedTo(start: LocalDateTime): EventTime = when (this) {
    is EventTime.Timed -> EventTime.Timed(start, start.plus(Duration.between(this.start, end)), zone)
    is EventTime.AllDay -> {
        val days = ChronoUnit.DAYS.between(startDate, endDate)
        EventTime.AllDay(start.toLocalDate(), start.toLocalDate().plusDays(days))
    }
}

public object Occurrences {
    /**
     * Occurrences of [events] that overlap [range]. Series are expanded; occurrences listed in
     * `exDates`, or replaced by an override among [events], are left out. All-day events cover
     * whole days in [allDayZone]. A series whose rule can't be read shows only its first
     * occurrence.
     */
    public fun inRange(events: List<Event>, range: TimeRange, allDayZone: ZoneId): List<Occurrence> {
        val replaced: Map<String, Set<LocalDateTime>> = events
            .mapNotNull { event -> event.originalStart?.let { start -> event.seriesId?.let { it to start } } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, starts) -> starts.toSet() }
        return events.flatMap { occurrencesOf(it, range, allDayZone, replaced[it.id].orEmpty()) }
    }

    private fun occurrencesOf(
        event: Event,
        range: TimeRange,
        allDayZone: ZoneId,
        replaced: Set<LocalDateTime>,
    ): List<Occurrence> {
        val recurrence = event.recurrence
        val rule = recurrence?.let { RecurrenceRule.parse(it.rrule) }
        if (recurrence == null || rule == null) {
            val single = Occurrence(event, originalStart = null, time = event.time)
            return if (overlaps(event.time.toRange(allDayZone), range)) listOf(single) else emptyList()
        }
        val excluded = recurrence.exDates.toSet() + replaced
        val ruleZone = (event.time as? EventTime.Timed)?.zone ?: allDayZone
        val result = mutableListOf<Occurrence>()
        for (start in rule.starts(event.time.startDateTime(), ruleZone)) {
            val time = event.time.movedTo(start)
            val span = time.toRange(allDayZone)
            if (span.start >= range.end) break
            if (start !in excluded && overlaps(span, range)) result += Occurrence(event, start, time)
        }
        return result
    }

    /** Half-open overlap; a zero-length event counts when it starts inside [range]. */
    private fun overlaps(span: TimeRange, range: TimeRange): Boolean =
        span.overlaps(range) || (span.start == span.end && span.start >= range.start && span.start < range.end)
}
