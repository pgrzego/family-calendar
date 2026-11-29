package pl.pandadev.calendar.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeRangeTest {
    private fun timed(start: String, end: String) =
        EventTime.Timed(LocalDateTime.parse(start), LocalDateTime.parse(end), Samples.WARSAW)

    @Test
    fun timedEventKeepsLocalTimeAcrossDaylightSaving() {
        val winter = timed("2026-12-03T17:30", "2026-12-03T18:30").toRange(ZoneId.of("UTC"))
        val summer = timed("2026-07-02T17:30", "2026-07-02T18:30").toRange(ZoneId.of("UTC"))
        assertEquals(TimeRange(Instant.parse("2026-12-03T16:30:00Z"), Instant.parse("2026-12-03T17:30:00Z")), winter)
        assertEquals(TimeRange(Instant.parse("2026-07-02T15:30:00Z"), Instant.parse("2026-07-02T16:30:00Z")), summer)
    }

    @Test
    fun allDayEventUsesGivenZone() {
        val day = EventTime.AllDay(LocalDate.parse("2026-12-05"), LocalDate.parse("2026-12-06"))
        assertEquals(
            TimeRange(Instant.parse("2026-12-04T23:00:00Z"), Instant.parse("2026-12-05T23:00:00Z")),
            day.toRange(Samples.WARSAW),
        )
    }

    @Test
    fun indexRangeContainsEventInEveryZone() {
        val day = EventTime.AllDay(LocalDate.parse("2026-12-05"), LocalDate.parse("2026-12-06"))
        val index = day.indexRange()
        for (zone in listOf("Pacific/Kiritimati", "Etc/GMT+12", "Europe/Warsaw", "UTC")) {
            val exact = day.toRange(ZoneId.of(zone))
            assertTrue(zone, !exact.start.isBefore(index.start) && !exact.end.isAfter(index.end))
        }
    }

    @Test
    fun invalidEndBecomesZeroLength() {
        val range = timed("2026-12-03T18:30", "2026-12-03T17:30").toRange(Samples.WARSAW)
        assertEquals(range.start, range.end)
    }

    @Test
    fun overlapIsHalfOpen() {
        val a = TimeRange(Instant.ofEpochSecond(0), Instant.ofEpochSecond(10))
        assertTrue(a.overlaps(TimeRange(Instant.ofEpochSecond(9), Instant.ofEpochSecond(20))))
        assertFalse(a.overlaps(TimeRange(Instant.ofEpochSecond(10), Instant.ofEpochSecond(20))))
    }
}
