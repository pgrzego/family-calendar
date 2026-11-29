package pl.pandadev.calendar.ui.event

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.pandadev.calendar.core.model.Frequency
import pl.pandadev.calendar.core.model.RecurrenceRule
import pl.pandadev.calendar.core.model.Until

class RepeatTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private val thursday = LocalDate.parse("2026-12-03")

    private fun rule(text: String) = requireNotNull(RecurrenceRule.parse(text))

    private fun format(repeat: Repeat, start: LocalDate = thursday, allDay: Boolean = false) =
        repeat.toRule(start, allDay, warsaw).format()

    @Test
    fun weeklyFollowsTheStartUnlessDaysAreChosen() {
        assertEquals("FREQ=WEEKLY;BYDAY=TH", format(Repeat(Frequency.WEEKLY)))
        assertEquals("FREQ=WEEKLY;BYDAY=FR", format(Repeat(Frequency.WEEKLY), start = thursday.plusDays(1)))
        val tuesdayAndThursday = Repeat(Frequency.WEEKLY).toggleWeekday(DayOfWeek.TUESDAY, thursday)
        assertEquals("FREQ=WEEKLY;BYDAY=TU,TH", format(tuesdayAndThursday))
        assertEquals(Repeat(Frequency.WEEKLY), tuesdayAndThursday.toggleWeekday(DayOfWeek.TUESDAY, thursday))
        // The last day can't be cleared.
        assertEquals(Repeat(Frequency.WEEKLY), Repeat(Frequency.WEEKLY).toggleWeekday(DayOfWeek.THURSDAY, thursday))
    }

    @Test
    fun monthlyByDayOrByNthWeekday() {
        assertEquals("FREQ=MONTHLY", format(Repeat(Frequency.MONTHLY)))
        assertEquals("FREQ=MONTHLY;BYDAY=1TH", format(Repeat(Frequency.MONTHLY, monthlyByWeekday = true)))
        val fifthThursday = LocalDate.parse("2026-12-31")
        assertEquals(
            "FREQ=MONTHLY;BYDAY=-1TH",
            format(Repeat(Frequency.MONTHLY, monthlyByWeekday = true), start = fifthThursday),
        )
    }

    @Test
    fun endsBecomeCountOrUntil() {
        assertEquals("FREQ=DAILY;INTERVAL=2;COUNT=10", format(Repeat(Frequency.DAILY, 2, end = RepeatEnd.After(10))))
        val until = Repeat(Frequency.YEARLY, end = RepeatEnd.OnDate(LocalDate.parse("2030-12-03")))
        assertEquals("FREQ=YEARLY;UNTIL=20301203T225959Z", format(until))
        assertEquals("FREQ=YEARLY;UNTIL=20301203", format(until, allDay = true))
        assertEquals(
            Until.Utc(Instant.parse("2030-12-03T22:59:59Z")),
            Repeat.untilFor(LocalDate.parse("2030-12-03"), allDay = false, zone = warsaw),
        )
    }

    @Test
    fun storedRulesAreReadBack() {
        val repeats = listOf(
            Repeat(Frequency.DAILY),
            Repeat(Frequency.WEEKLY, interval = 2),
            Repeat(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY)),
            Repeat(Frequency.MONTHLY, monthlyByWeekday = true, end = RepeatEnd.After(5)),
            Repeat(Frequency.YEARLY, end = RepeatEnd.OnDate(LocalDate.parse("2030-12-03"))),
        )
        for (repeat in repeats) {
            assertEquals(repeat, Repeat.from(repeat.toRule(thursday, false, warsaw), thursday, warsaw))
        }
    }

    @Test
    fun rulesTheEditorCantShowAreNotRead() {
        assertNull(Repeat.from(rule("FREQ=YEARLY;BYMONTH=5;BYDAY=-1SU"), thursday, warsaw))
        assertNull(Repeat.from(rule("FREQ=MONTHLY;BYDAY=2SA"), thursday, warsaw))
        assertNull(Repeat.from(rule("FREQ=MONTHLY;BYMONTHDAY=1,15"), thursday, warsaw))
        assertNull(Repeat.from(rule("FREQ=DAILY;BYDAY=MO,TU,WE,TH,FR"), thursday, warsaw))
    }
}
