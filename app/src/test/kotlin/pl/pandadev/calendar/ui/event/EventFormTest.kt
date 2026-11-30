package pl.pandadev.calendar.ui.event

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.pandadev.calendar.core.model.Audience
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventSource
import pl.pandadev.calendar.core.model.EventSourceType
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Frequency
import pl.pandadev.calendar.core.model.Recurrence
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.core.model.ReminderDefaults

class EventFormTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private val me = "6f1c2a0e-0000-4000-8000-000000000002"
    private val kid = "6f1c2a0e-0000-4000-8000-000000000003"
    private val today = LocalDate.parse("2026-12-03")
    private val now = ZonedDateTime.of(today, LocalTime.of(16, 20), warsaw)

    @Test
    fun newEventTodayStartsAtTheNextFullHour() {
        val form = EventForm.new(today, now, me)
        assertEquals(LocalTime.of(17, 0), form.startTime)
        assertEquals(LocalTime.of(18, 0), form.endTime)
        assertEquals(setOf(me), form.memberIds)
        assertFalse(form.everyone)
        assertEquals(warsaw, form.zone)
    }

    @Test
    fun newEventOnAnotherDayStartsInTheEveningForEveryone() {
        val form = EventForm.new(LocalDate.parse("2026-12-05"), now, myMemberId = null)
        assertEquals(LocalTime.of(18, 0), form.startTime)
        assertEquals(LocalTime.of(19, 0), form.endTime)
        assertTrue(form.everyone)
    }

    @Test
    fun lateEveningStartsAt23() {
        val form = EventForm.new(today, ZonedDateTime.of(today, LocalTime.of(23, 30), warsaw), me)
        assertEquals(LocalTime.of(23, 0), form.startTime)
        assertEquals(today.plusDays(1), form.endDate)
        assertEquals(LocalTime.MIDNIGHT, form.endTime)
    }

    @Test
    fun movingTheStartKeepsTheLength() {
        val form = EventForm.new(today, now, me).withEndTime(LocalTime.of(18, 30))
        assertEquals(LocalTime.of(20, 30), form.withStartTime(LocalTime.of(19, 0)).endTime)
        val nextWeek = form.withStartDate(today.plusWeeks(1))
        assertEquals(today.plusWeeks(1), nextWeek.endDate)
        assertEquals(LocalTime.of(18, 30), nextWeek.endTime)
    }

    @Test
    fun allDayEndIsInclusiveInTheFormAndExclusiveInTheEvent() {
        val form = EventForm.new(LocalDate.parse("2026-12-24"), now, me)
            .withAllDay(true)
            .withEndDate(LocalDate.parse("2026-12-26"))
        val event = form.toEvent(original = null, newId = "id", calendarId = "calendar")
        assertEquals(EventTime.AllDay(LocalDate.parse("2026-12-24"), LocalDate.parse("2026-12-27")), event.time)
        assertEquals(form, EventForm.from(event, warsaw))
    }

    @Test
    fun switchingAllDayOffRepairsAnEmptyTimeRange() {
        val form = EventForm(
            title = "",
            everyone = true,
            memberIds = emptySet(),
            allDay = true,
            startDate = today,
            startTime = LocalTime.of(18, 0),
            endDate = today,
            endTime = LocalTime.of(18, 0),
            zone = warsaw,
        )
        assertEquals(LocalTime.of(19, 0), form.withAllDay(false).endTime)
    }

    @Test
    fun defaultRemindersFollowWhoAndAllDay() {
        val defaults = ReminderDefaults.initial(me)
        val form = EventForm.new(today, now, me)
        assertEquals(listOf(Reminder.MinutesBefore(30)), form.defaultReminders(defaults))
        assertEquals(listOf(defaults.allDay), form.withAllDay(true).defaultReminders(defaults))
        assertEquals(emptyList<Reminder>(), form.toggleMember(kid).toggleMember(me).defaultReminders(defaults))
    }

    @Test
    fun switchingAllDayDropsOwnReminders() {
        val form = EventForm.new(today, now, me).copy(reminders = listOf(Reminder.MinutesBefore(10)))
        assertEquals(null, form.withAllDay(true).reminders)
        assertEquals(listOf(Reminder.MinutesBefore(10)), form.withAllDay(false).reminders)
    }

    @Test
    fun choosingPeople() {
        val everyone = EventForm.new(today, now, myMemberId = null)
        val kidOnly = everyone.toggleMember(kid)
        assertEquals(setOf(kid), kidOnly.memberIds)
        assertFalse(kidOnly.everyone)
        val both = kidOnly.toggleMember(me)
        assertEquals(setOf(kid, me), both.memberIds)
        assertEquals(setOf(me), both.toggleMember(kid).memberIds)
        assertTrue(both.withEveryone().everyone)
        assertTrue(both.withEveryone().memberIds.isEmpty())
    }

    @Test
    fun occurrenceOfASeriesIsShownAtItsOwnDate() {
        val series = Event(
            id = "6f1c2a0e-0000-4000-8000-000000000010",
            calendarId = "calendar",
            title = "Swimming",
            time = EventTime.Timed(
                LocalDateTime.parse("2026-12-03T17:30"),
                LocalDateTime.parse("2026-12-03T18:30"),
                warsaw,
            ),
            audience = Audience.of(setOf(kid)),
            recurrence = Recurrence("FREQ=WEEKLY;BYDAY=TH;UNTIL=20270225T225959Z"),
        )
        val form = EventForm.from(series, warsaw, occurrenceStart = LocalDateTime.parse("2026-12-17T17:30"))
        assertEquals(LocalDate.parse("2026-12-17"), form.startDate)
        assertEquals(LocalDate.parse("2026-12-17"), form.endDate)
        assertEquals(Repeat(Frequency.WEEKLY, end = RepeatEnd.OnDate(LocalDate.parse("2027-02-25"))), form.repeat)
        // Unchanged repeat options keep the stored rule exactly as written.
        assertEquals(series.recurrence, form.toEvent(series, "unused", "unused").recurrence)
        // Moving the start to a Friday moves a weekly series to Fridays.
        val friday = form.withStartDate(LocalDate.parse("2026-12-18")).toEvent(series, "unused", "unused")
        assertEquals("FREQ=WEEKLY;BYDAY=FR;UNTIL=20270225T225959Z", friday.recurrence?.rrule)
    }

    @Test
    fun customRulesAreKeptUntilReplaced() {
        val imported = Event(
            id = "6f1c2a0e-0000-4000-8000-000000000011",
            calendarId = "calendar",
            title = "Mother's Day",
            time = EventTime.AllDay(LocalDate.parse("2027-05-30"), LocalDate.parse("2027-05-31")),
            audience = Audience.EVERYONE,
            recurrence = Recurrence("FREQ=YEARLY;BYMONTH=5;BYDAY=-1SU"),
        )
        val form = EventForm.from(imported, warsaw)
        assertEquals(null, form.repeat)
        assertEquals("FREQ=YEARLY;BYMONTH=5;BYDAY=-1SU", form.toEvent(imported, "unused", "unused").recurrence?.rrule)
        val yearly = form.withRepeat(Repeat(Frequency.YEARLY)).toEvent(imported, "unused", "unused")
        assertEquals("FREQ=YEARLY", yearly.recurrence?.rrule)
        assertEquals(null, form.withRepeat(null).toEvent(imported, "unused", "unused").recurrence)
    }

    @Test
    fun editingKeepsOtherFieldsAndTrimsText() {
        val original = Event(
            id = "6f1c2a0e-0000-4000-8000-000000000010",
            calendarId = "calendar",
            title = "Swim",
            time = EventTime.Timed(
                LocalDateTime.parse("2026-12-03T17:30"),
                LocalDateTime.parse("2026-12-03T18:30"),
                warsaw,
            ),
            audience = Audience.of(setOf(kid)),
            location = "Pool",
            recurrence = Recurrence("FREQ=WEEKLY;BYDAY=TH"),
            source = EventSource(EventSourceType.ICS_FILE, uid = "abc@example.com"),
        )
        val edited = EventForm.from(original, ZoneId.of("UTC"))
            .copy(title = "  Swimming  ", location = "  ", notes = " Goggles ")
            .toEvent(original, newId = "unused", calendarId = "unused")
        assertEquals(original.copy(title = "Swimming", location = null, notes = "Goggles"), edited)
    }
}
