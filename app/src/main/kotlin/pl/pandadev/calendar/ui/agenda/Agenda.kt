package pl.pandadev.calendar.ui.agenda

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Occurrence
import pl.pandadev.calendar.core.model.Occurrences
import pl.pandadev.calendar.core.model.TimeRange
import pl.pandadev.calendar.core.model.toRange

/** One event as shown on one day of the agenda. */
data class AgendaItem(
    val eventId: String,
    val title: String,
    val location: String?,
    val allDay: Boolean,
    /** Start on this day, in the phone's zone; null for all-day events and events that began on an earlier day. */
    val start: LocalTime?,
    /** End on this day; null for all-day events and events that end on a later day. */
    val end: LocalTime?,
    val everyone: Boolean,
    val memberIds: Set<String>,
    /** Identifies the occurrence of a repeating event; null for single events. */
    val originalStart: LocalDateTime?,
    /** Part of a repeating event: an occurrence, or a changed single occurrence. */
    val repeats: Boolean,
)

data class AgendaDay(val date: LocalDate, val items: List<AgendaItem>)

/** Builds the agenda's list and the calendar's dots from events. Pure, so it is unit-tested on the computer. */
object Agenda {
    /** Four dots fit under a day: three people and "everyone". */
    private const val MAX_DOTS = 4

    /**
     * Whose events [day] has, for the dots under it in the week strip: member ids in the order
     * they first appear, and null for an event for everyone. People of one event come in
     * [memberOrder]. Avatars in the list name them, so colour is never the only cue.
     */
    fun dots(day: AgendaDay, memberOrder: List<String>): List<String?> =
        day.items
            .flatMap { item -> if (item.everyone) listOf(null) else memberOrder.filter { it in item.memberIds } }
            .distinct()
            .take(MAX_DOTS)

    /** Weeks start on Monday in every language (doc/coding-rules.md, UI rules). */
    fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /**
     * The years the list holds around [day]: its own and one either side, so at least a year
     * either side of it. The list reloads only when the selection enters another year.
     */
    fun listYears(day: LocalDate): IntRange = day.year - 1..day.year + 1

    /** From the start of [first] to the start of [end], to load the events of those days. */
    fun range(first: LocalDate, end: LocalDate, zone: ZoneId): TimeRange =
        TimeRange(first.atStartOfDay(zone).toInstant(), end.atStartOfDay(zone).toInstant())

    /**
     * Where the list goes for [day]: its own entry, or the next day with events, or the last day
     * when none follows. Null when the list is empty.
     */
    fun indexFor(days: List<AgendaDay>, day: LocalDate): Int? {
        if (days.isEmpty()) return null
        return days.indexOfFirst { !it.date.isBefore(day) }.takeIf { it >= 0 } ?: days.lastIndex
    }

    /**
     * Of the days from [first] up to, not including, [end], those that have events, each with its
     * events in display order: all-day first, then by start time. An event spanning several days
     * appears on each. With [memberFilter], only events for that member or for everyone are
     * included. Repeating events are expanded into their occurrences.
     */
    fun days(
        events: List<Event>,
        first: LocalDate,
        end: LocalDate,
        zone: ZoneId,
        memberFilter: String?,
    ): List<AgendaDay> {
        // Overrides hide their occurrence even when the filter leaves the override itself out.
        val occurrences = Occurrences.inRange(events, range(first, end, zone), zone).filter {
            val audience = it.event.audience
            memberFilter == null || audience.everyone || memberFilter in audience.memberIds
        }
        val order = compareBy<AgendaItem>({ !it.allDay }, { it.start ?: LocalTime.MIN }, { it.title })
        return occurrences
            .flatMap { itemsOf(it, first, end, zone) }
            .groupBy({ it.first }, { it.second })
            .map { (date, items) -> AgendaDay(date, items.sortedWith(order)) }
            .sortedBy { it.date }
    }

    /** [occurrence] on each of its days between [first] and [end]; only the days it spans are tried. */
    private fun itemsOf(
        occurrence: Occurrence,
        first: LocalDate,
        end: LocalDate,
        zone: ZoneId,
    ): List<Pair<LocalDate, AgendaItem>> {
        val range = occurrence.time.toRange(zone)
        val from = range.start.atZone(zone).toLocalDate().let { if (it.isBefore(first)) first else it }
        val to = range.end.atZone(zone).toLocalDate().let { if (it.isBefore(end)) it else end.minusDays(1) }
        return generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) }
            .mapNotNull { day -> itemOn(occurrence, range, day, zone)?.let { day to it } }
            .toList()
    }

    private fun itemOn(occurrence: Occurrence, range: TimeRange, day: LocalDate, zone: ZoneId): AgendaItem? {
        val event = occurrence.event
        val dayStart = day.atStartOfDay(zone).toInstant()
        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
        val pointInDay = range.start == range.end && range.start >= dayStart
        if (range.start >= dayEnd || (range.end <= dayStart && !pointInDay)) return null
        val allDay = occurrence.time is EventTime.AllDay
        return AgendaItem(
            eventId = event.id,
            title = event.title,
            location = event.location,
            allDay = allDay,
            start = if (allDay || range.start < dayStart) null else range.start.atZone(zone).toLocalTime(),
            end = if (allDay || range.end > dayEnd) null else range.end.atZone(zone).toLocalTime(),
            everyone = event.audience.everyone,
            memberIds = event.audience.memberIds,
            originalStart = occurrence.originalStart,
            repeats = occurrence.originalStart != null || event.seriesId != null,
        )
    }
}
