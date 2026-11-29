package pl.pandadev.calendar.ui.agenda

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventTime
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
)

data class AgendaDay(val date: LocalDate, val items: List<AgendaItem>)

/** Builds the agenda's week view from events. Pure, so it is unit-tested on the computer. */
object Agenda {
    private const val DAYS_PER_WEEK = 7L

    /** Weeks start on Monday in every language (doc/coding-rules.md, UI rules). */
    fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun weekRange(monday: LocalDate, zone: ZoneId): TimeRange =
        TimeRange(monday.atStartOfDay(zone).toInstant(), monday.plusDays(DAYS_PER_WEEK).atStartOfDay(zone).toInstant())

    /**
     * The days of the week starting on [monday] that have events, each with its events in display
     * order: all-day first, then by start time. An event spanning several days appears on each.
     * With [memberFilter], only events for that member or for everyone are included.
     *
     * A repeating event shows only its first occurrence until series expansion is added.
     */
    fun week(events: List<Event>, monday: LocalDate, zone: ZoneId, memberFilter: String?): List<AgendaDay> {
        val visible = events.filter {
            memberFilter == null || it.audience.everyone || memberFilter in it.audience.memberIds
        }
        val order = compareBy<AgendaItem>({ !it.allDay }, { it.start ?: LocalTime.MIN }, { it.title })
        return (0 until DAYS_PER_WEEK).mapNotNull { offset ->
            val day = monday.plusDays(offset)
            val dayStart = day.atStartOfDay(zone).toInstant()
            val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
            val items = visible.mapNotNull { itemOn(it, dayStart, dayEnd, zone) }.sortedWith(order)
            if (items.isEmpty()) null else AgendaDay(day, items)
        }
    }

    private fun itemOn(event: Event, dayStart: Instant, dayEnd: Instant, zone: ZoneId): AgendaItem? {
        val range = event.time.toRange(zone)
        val pointInDay = range.start == range.end && range.start >= dayStart
        if (range.start >= dayEnd || (range.end <= dayStart && !pointInDay)) return null
        val allDay = event.time is EventTime.AllDay
        return AgendaItem(
            eventId = event.id,
            title = event.title,
            location = event.location,
            allDay = allDay,
            start = if (allDay || range.start < dayStart) null else range.start.atZone(zone).toLocalTime(),
            end = if (allDay || range.end > dayEnd) null else range.end.atZone(zone).toLocalTime(),
            everyone = event.audience.everyone,
            memberIds = event.audience.memberIds,
        )
    }
}
