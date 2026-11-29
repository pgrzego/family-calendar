package pl.pandadev.calendar.core.model

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A half-open span of time, `[start, end)`. */
public data class TimeRange(val start: Instant, val end: Instant) {
    init {
        require(!end.isBefore(start)) { "end before start" }
    }

    public fun overlaps(other: TimeRange): Boolean = start < other.end && other.start < end
}

/**
 * The exact span of a single (non-repeating) occurrence. A timed event uses its own zone; an
 * all-day event covers whole days in [allDayZone], normally the phone's current zone. An
 * invalid end (before the start) is treated as a zero-length event.
 */
public fun EventTime.toRange(allDayZone: ZoneId): TimeRange {
    val (from, to) = when (this) {
        is EventTime.Timed -> start.atZone(zone).toInstant() to end.atZone(zone).toInstant()
        is EventTime.AllDay ->
            startDate.atStartOfDay(allDayZone).toInstant() to endDate.atStartOfDay(allDayZone).toInstant()
    }
    return TimeRange(from, maxOf(from, to))
}

/**
 * A span that contains the event in every time zone, for a coarse database filter that does not
 * depend on the phone's zone. All-day events get one extra day on each side (zones are within
 * UTC−12 and UTC+14). Exact overlap is checked afterwards with [toRange].
 */
public fun EventTime.indexRange(): TimeRange = when (this) {
    is EventTime.Timed -> toRange(ZoneOffset.UTC)
    is EventTime.AllDay -> {
        val from = startDate.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        val to = endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        TimeRange(from, maxOf(from, to))
    }
}
