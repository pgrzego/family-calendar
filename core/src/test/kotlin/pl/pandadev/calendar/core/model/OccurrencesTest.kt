package pl.pandadev.calendar.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test
import pl.pandadev.calendar.core.model.Samples.WARSAW

class OccurrencesTest {
    /** Weekly on Thursday 17:30 to 18:30 from 3 December 2026; 24 December is cancelled. */
    private val swimming = Samples.swimming

    private fun december(): TimeRange =
        TimeRange(Instant.parse("2026-11-30T23:00:00Z"), Instant.parse("2026-12-31T23:00:00Z"))

    private fun starts(occurrences: List<Occurrence>) = occurrences.map { it.time.startDateTime() }

    private fun at(text: String) = LocalDateTime.parse(text)

    @Test
    fun seriesIsExpandedWithoutCancelledDates() {
        val occurrences = Occurrences.inRange(listOf(swimming), december(), WARSAW)
        assertEquals(
            listOf(at("2026-12-03T17:30"), at("2026-12-10T17:30"), at("2026-12-17T17:30"), at("2026-12-31T17:30")),
            starts(occurrences),
        )
        assertEquals(occurrences.map { it.time.startDateTime() }, occurrences.map { it.originalStart })
        assertEquals(at("2026-12-10T18:30"), (occurrences[1].time as EventTime.Timed).end)
    }

    @Test
    fun overrideReplacesItsOccurrence() {
        val moved = Series.editOne(
            series = swimming,
            originalStart = at("2026-12-10T17:30"),
            edited = swimming.copy(time = swimming.time.movedTo(at("2026-12-11T16:00"))),
            overrideId = Samples.uuid(50),
        ).save.single()
        val occurrences = Occurrences.inRange(listOf(swimming, moved), december(), WARSAW)
        assertEquals(
            listOf(at("2026-12-03T17:30"), at("2026-12-17T17:30"), at("2026-12-31T17:30"), at("2026-12-11T16:00")),
            starts(occurrences),
        )
        assertEquals(null, occurrences.last().originalStart)
    }

    @Test
    fun singleEventsAndUnreadableRulesGiveOneOccurrence() {
        val single = swimming.copy(id = Samples.uuid(60), recurrence = null)
        val unreadable = swimming.copy(id = Samples.uuid(61), recurrence = Recurrence("FREQ=HOURLY"))
        val occurrences = Occurrences.inRange(listOf(single, unreadable), december(), WARSAW)
        assertEquals(listOf(at("2026-12-03T17:30"), at("2026-12-03T17:30")), starts(occurrences))
    }

    @Test
    fun multiDaySeriesOverlappingTheRangeStartIsIncluded() {
        val camp = Samples.nutcracker.copy(
            time = EventTime.AllDay(LocalDate.parse("2026-11-27"), LocalDate.parse("2026-12-02")),
            recurrence = Recurrence("FREQ=YEARLY"),
        )
        val occurrences = Occurrences.inRange(listOf(camp), december(), WARSAW)
        assertEquals(listOf(at("2026-11-27T00:00")), starts(occurrences))
    }
}
