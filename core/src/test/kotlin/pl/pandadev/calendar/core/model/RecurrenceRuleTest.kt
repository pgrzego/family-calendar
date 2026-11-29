package pl.pandadev.calendar.core.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecurrenceRuleTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")

    private fun rule(text: String): RecurrenceRule = requireNotNull(RecurrenceRule.parse(text)) { text }

    private fun starts(text: String, dtstart: String, limit: Int = 50): List<LocalDateTime> =
        rule(text).starts(LocalDateTime.parse(dtstart), warsaw).take(limit).toList()

    private fun dates(vararg values: String): List<LocalDateTime> = values.map { LocalDateTime.parse(it) }

    @Test
    fun parsesAndFormatsTheSubset() {
        val texts = listOf(
            "FREQ=DAILY",
            "FREQ=WEEKLY;BYDAY=TH",
            "FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,TH;UNTIL=20270225T225959Z",
            "FREQ=MONTHLY;BYDAY=2SA;COUNT=10",
            "FREQ=MONTHLY;BYMONTHDAY=-1",
            "FREQ=YEARLY;BYMONTH=5;BYDAY=-1SU",
            "FREQ=YEARLY;UNTIL=20300101",
        )
        for (text in texts) assertEquals(text, rule(text).format())
        assertEquals(
            RecurrenceRule(Frequency.WEEKLY, byDay = listOf(WeekdayNum(DayOfWeek.THURSDAY))),
            rule("RRULE:freq=weekly;byday=th"),
        )
    }

    @Test
    fun rejectsAnythingOutsideTheSubset() {
        val texts = listOf(
            "",
            "FREQ=HOURLY",
            "INTERVAL=2",
            "FREQ=WEEKLY;BYSETPOS=1",
            "FREQ=WEEKLY;BYDAY=2TH",
            "FREQ=YEARLY;BYDAY=20MO",
            "FREQ=DAILY;COUNT=5;UNTIL=20270101",
            "FREQ=DAILY;INTERVAL=0",
            "FREQ=MONTHLY;BYMONTHDAY=32",
            "FREQ=DAILY;UNTIL=2027",
            "FREQ=DAILY;FREQ=WEEKLY",
        )
        for (text in texts) assertNull(text, RecurrenceRule.parse(text))
    }

    @Test
    fun weeklyOnSeveralDaysEveryOtherWeek() {
        assertEquals(
            dates("2026-12-01T17:30", "2026-12-03T17:30", "2026-12-15T17:30", "2026-12-17T17:30", "2026-12-29T17:30"),
            starts("FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,TH", "2026-12-01T17:30", limit = 5),
        )
    }

    @Test
    fun localTimeStaysTheSameAcrossDaylightSaving() {
        val all = starts("FREQ=WEEKLY;BYDAY=TH", "2027-03-18T17:30", limit = 3)
        assertEquals(dates("2027-03-18T17:30", "2027-03-25T17:30", "2027-04-01T17:30"), all)
    }

    @Test
    fun countIncludesTheFirstOccurrence() {
        assertEquals(3, starts("FREQ=DAILY;COUNT=3", "2026-12-01T08:00").size)
    }

    @Test
    fun untilIsInclusiveInEveryForm() {
        val dtstart = "2026-12-03T17:30"
        assertEquals(2, starts("FREQ=WEEKLY;UNTIL=20261210", dtstart).size)
        assertEquals(2, starts("FREQ=WEEKLY;UNTIL=20261210T163000Z", dtstart).size)
        assertEquals(1, starts("FREQ=WEEKLY;UNTIL=20261210T162959Z", dtstart).size)
        assertEquals(2, starts("FREQ=WEEKLY;UNTIL=20261210T173000", dtstart).size)
        assertEquals(
            Until.Utc(Instant.parse("2026-12-10T16:30:00Z")),
            rule("FREQ=WEEKLY;UNTIL=20261210T163000Z").until,
        )
    }

    @Test
    fun monthlyOnTheSecondSaturdayAndTheLastFriday() {
        assertEquals(
            dates("2026-12-12T10:00", "2027-01-09T10:00", "2027-02-13T10:00"),
            starts("FREQ=MONTHLY;BYDAY=2SA", "2026-12-12T10:00", limit = 3),
        )
        assertEquals(
            dates("2026-12-25T19:00", "2027-01-29T19:00", "2027-02-26T19:00"),
            starts("FREQ=MONTHLY;BYDAY=-1FR", "2026-12-25T19:00", limit = 3),
        )
    }

    @Test
    fun monthlyOnThe31stSkipsShortMonths() {
        assertEquals(
            dates("2027-01-31T09:00", "2027-03-31T09:00", "2027-05-31T09:00"),
            starts("FREQ=MONTHLY", "2027-01-31T09:00", limit = 3),
        )
    }

    @Test
    fun yearlyOnLeapDayOnlyInLeapYears() {
        assertEquals(
            dates("2028-02-29T00:00", "2032-02-29T00:00"),
            starts("FREQ=YEARLY", "2028-02-29T00:00", limit = 2),
        )
    }

    @Test
    fun ruleThatNeverMatchesAgainEnds() {
        // February never has a 30th: after the first occurrence nothing more is generated.
        assertEquals(dates("2027-01-30T09:00"), starts("FREQ=MONTHLY;BYMONTH=2;BYMONTHDAY=30", "2027-01-30T09:00"))
    }

    @Test
    fun dailyWithWeekdayFilter() {
        val all = starts("FREQ=DAILY;BYDAY=MO,TU,WE,TH,FR", "2026-12-04T07:00", limit = 3)
        assertEquals(dates("2026-12-04T07:00", "2026-12-07T07:00", "2026-12-08T07:00"), all)
        assertEquals(LocalDate.parse("2026-12-07"), all[1].toLocalDate())
    }
}
