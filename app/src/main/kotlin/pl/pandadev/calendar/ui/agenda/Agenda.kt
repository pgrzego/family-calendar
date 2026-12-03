package pl.pandadev.calendar.ui.agenda

import java.time.DayOfWeek
import java.time.Instant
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

/** Builds the agenda's week view from events. Pure, so it is unit-tested on the computer. */
object Agenda {
    private const val DAYS_PER_WEEK = 7L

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

    /** The days of the week starting on [monday] that have events; see [days]. */
    fun week(events: List<Event>, monday: LocalDate, zone: ZoneId, memberFilter: String?): List<AgendaDay> =
        days(events, monday, DAYS_PER_WEEK, zone, memberFilter)

    /**
     * Of the [count] days from [first] on, those that have events, each with its events in display
     * order: all-day first, then by start time. An event spanning several days appears on each.
     * With [memberFilter], only events for that member or for everyone are included. Repeating
     * events are expanded into their occurrences.
     */
    fun days(
        events: List<Event>,
        first: LocalDate,
        count: Long,
        zone: ZoneId,
        memberFilter: String?,
    ): List<AgendaDay> {
        val range = TimeRange(
            first.atStartOfDay(zone).toInstant(),
            first.plusDays(count).atStartOfDay(zone).toInstant(),
        )
        // Overrides hide their occurrence even when the filter leaves the override itself out.
        val occurrences = Occurrences.inRange(events, range, zone).filter {
            val audience = it.event.audience
            memberFilter == null || audience.everyone || memberFilter in audience.memberIds
        }
        val order = compareBy<AgendaItem>({ !it.allDay }, { it.start ?: LocalTime.MIN }, { it.title })
        return (0 until count).mapNotNull { offset ->
            val day = first.plusDays(offset)
            val dayStart = day.atStartOfDay(zone).toInstant()
            val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
            val items = occurrences.mapNotNull { itemOn(it, dayStart, dayEnd, zone) }.sortedWith(order)
            if (items.isEmpty()) null else AgendaDay(day, items)
        }
    }

    private fun itemOn(occurrence: Occurrence, dayStart: Instant, dayEnd: Instant, zone: ZoneId): AgendaItem? {
        val event = occurrence.event
        val range = occurrence.time.toRange(zone)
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
