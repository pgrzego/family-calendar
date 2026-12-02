package pl.pandadev.calendar.ui.agenda

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.pandadev.calendar.core.model.Audience
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Recurrence

class AgendaTest {
    @Test
    fun dotsShowWhoseEventsADayHasInTheOrderTheyComeUp() {
        val events = listOf(
            timed("swimming", "2026-12-03T17:30", "2026-12-03T18:30", Audience.of(setOf(kid, me))),
            timed("dentist", "2026-12-03T09:00", "2026-12-03T10:00", Audience.of(setOf(kid))),
            timed("dinner", "2026-12-03T19:00", "2026-12-03T20:00"),
            timed("gym", "2026-12-03T20:00", "2026-12-03T21:00", Audience.of(setOf(me))),
        )
        val day = Agenda.week(events, monday, warsaw, memberFilter = null).single()
        // Kid (dentist), then me (swimming, after the kid), then everyone (dinner); gym adds nothing new.
        assertEquals(listOf(kid, me, null), Agenda.dots(day, memberOrder = listOf(me, kid)))
    }

    private val warsaw = ZoneId.of("Europe/Warsaw")
    private val me = "6f1c2a0e-0000-4000-8000-000000000002"
    private val kid = "6f1c2a0e-0000-4000-8000-000000000003"
    private val monday = LocalDate.parse("2026-11-30")

    private fun timed(
        id: String,
        start: String,
        end: String,
        audience: Audience = Audience.EVERYONE,
        zone: ZoneId = warsaw,
    ) = Event(
        id = id,
        calendarId = "calendar",
        title = id,
        time = EventTime.Timed(LocalDateTime.parse(start), LocalDateTime.parse(end), zone),
        audience = audience,
    )

    private fun allDay(id: String, start: String, endExclusive: String) = Event(
        id = id,
        calendarId = "calendar",
        title = id,
        time = EventTime.AllDay(LocalDate.parse(start), LocalDate.parse(endExclusive)),
        audience = Audience.EVERYONE,
    )

    private fun date(text: String) = LocalDate.parse(text)

    @Test
    fun weekStartsOnMonday() {
        assertEquals(monday, Agenda.weekStart(monday))
        assertEquals(monday, Agenda.weekStart(date("2026-12-03")))
        assertEquals(monday, Agenda.weekStart(date("2026-12-06")))
    }

    @Test
    fun eventsAreGroupedByDayAllDayFirstThenByStart() {
        val events = listOf(
            timed("football", "2026-12-03T20:00", "2026-12-03T21:30"),
            timed("swimming", "2026-12-03T17:30", "2026-12-03T18:30"),
            allDay("trip", "2026-12-03", "2026-12-04"),
            timed("yoga", "2026-12-04T19:00", "2026-12-04T20:15"),
            timed("next-week", "2026-12-07T10:00", "2026-12-07T11:00"),
        )
        val days = Agenda.week(events, monday, warsaw, memberFilter = null)
        assertEquals(listOf(date("2026-12-03"), date("2026-12-04")), days.map { it.date })
        assertEquals(listOf("trip", "swimming", "football"), days[0].items.map { it.eventId })
        assertEquals(LocalTime.of(17, 30), days[0].items[1].start)
        assertEquals(LocalTime.of(18, 30), days[0].items[1].end)
    }

    @Test
    fun memberFilterKeepsTheirEventsAndEveryonesEvents() {
        val events = listOf(
            timed("kid", "2026-12-03T17:30", "2026-12-03T18:30", Audience.of(setOf(kid))),
            timed("me", "2026-12-03T20:00", "2026-12-03T21:30", Audience.of(setOf(me))),
            timed("all", "2026-12-06T13:00", "2026-12-06T16:00"),
        )
        val ids = Agenda.week(events, monday, warsaw, memberFilter = kid).flatMap { it.items }.map { it.eventId }
        assertEquals(listOf("kid", "all"), ids)
    }

    @Test
    fun multiDayEventsAppearOnEachDay() {
        val events = listOf(
            allDay("christmas", "2026-12-04", "2026-12-07"),
            timed("night", "2026-12-01T22:00", "2026-12-02T02:00"),
        )
        val days = Agenda.week(events, monday, warsaw, memberFilter = null)
        val tuesday = days.first { it.date == date("2026-12-01") }.items.single()
        assertEquals(LocalTime.of(22, 0), tuesday.start)
        assertNull(tuesday.end)
        val wednesday = days.first { it.date == date("2026-12-02") }.items.single()
        assertNull(wednesday.start)
        assertEquals(LocalTime.of(2, 0), wednesday.end)
        assertEquals(
            listOf(date("2026-12-04"), date("2026-12-05"), date("2026-12-06")),
            days.filter { day -> day.items.any { it.eventId == "christmas" } }.map { it.date },
        )
    }

    @Test
    fun eventEndingAtMidnightStaysOnItsDay() {
        val days = Agenda.week(listOf(timed("late", "2026-12-03T22:00", "2026-12-04T00:00")), monday, warsaw, null)
        assertEquals(listOf(date("2026-12-03")), days.map { it.date })
        assertEquals(LocalTime.MIDNIGHT, days.single().items.single().end)
    }

    @Test
    fun repeatingEventsShowEveryOccurrence() {
        val swimming = timed("swimming", "2026-11-05T17:30", "2026-11-05T18:30", Audience.of(setOf(kid)))
            .copy(recurrence = Recurrence("FREQ=WEEKLY;BYDAY=TU,TH"))
        val days = Agenda.week(listOf(swimming), monday, warsaw, memberFilter = kid)
        assertEquals(listOf(date("2026-12-01"), date("2026-12-03")), days.map { it.date })
        val item = days[1].items.single()
        assertEquals(LocalDateTime.parse("2026-12-03T17:30"), item.originalStart)
        assertEquals(true, item.repeats)
        assertEquals(emptyList<AgendaDay>(), Agenda.week(listOf(swimming), monday, warsaw, memberFilter = me))
    }

    @Test
    fun timesAreShownInThePhonesZone() {
        val call = timed("call", "2026-12-03T09:00", "2026-12-03T10:00", zone = ZoneId.of("Europe/London"))
        val item = Agenda.week(listOf(call), monday, warsaw, null).single().items.single()
        assertEquals(LocalTime.of(10, 0), item.start)
    }
}
