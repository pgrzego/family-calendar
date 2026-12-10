package pl.pandadev.calendar.core.model

import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.pandadev.calendar.core.model.Samples.swimming
import pl.pandadev.calendar.core.model.Samples.ticket

class ValidationTest {
    @Test
    fun samplesAreValid() {
        for (entity in Samples.all) {
            assertEquals(entity.toString(), emptyList<Problem>(), Validation.problems(entity))
        }
    }

    @Test
    fun listProblems() {
        assertEquals(
            listOf(Problem.NAME_BLANK, Problem.POSITION_INVALID),
            Validation.problems(Samples.shopping.copy(name = "  ", position = "a0")),
        )
        val item = Samples.milk.copy(text = "x".repeat(Limits.LIST_ITEM_MAX + 1), listId = "shopping", position = "")
        assertEquals(
            listOf(Problem.ITEM_TOO_LONG, Problem.ID_INVALID, Problem.POSITION_INVALID),
            Validation.problems(item),
        )
        assertEquals(listOf(Problem.ITEM_BLANK), Validation.problems(Samples.milk.copy(text = " ")))
    }

    @Test
    fun eventProblems() {
        val start = LocalDateTime.parse("2026-12-03T17:30")
        val broken = swimming.copy(
            title = " ",
            time = EventTime.Timed(start, start, Samples.WARSAW),
            audience = Audience.of(emptySet()),
            notes = "x".repeat(Limits.NOTES_MAX + 1),
            recurrence = Recurrence(""),
        )
        assertEquals(
            listOf(
                Problem.TITLE_BLANK,
                Problem.NOTES_TOO_LONG,
                Problem.END_NOT_AFTER_START,
                Problem.NO_MEMBERS,
                Problem.RECURRENCE_INVALID,
            ),
            Validation.problems(broken),
        )
    }

    @Test
    fun absurdDatesAreRejected() {
        val start = LocalDateTime.parse("9999-01-01T10:00")
        val broken = swimming.copy(time = EventTime.Timed(start, start.plusHours(1), Samples.WARSAW))
        assertEquals(listOf(Problem.DATE_OUT_OF_RANGE), Validation.problems(broken))
    }

    @Test
    fun lengthsCountCodePoints() {
        val emoji = "🏊" // one code point, two UTF-16 units
        assertTrue(Validation.problems(swimming.copy(title = emoji.repeat(Limits.EVENT_TITLE_MAX))).isEmpty())
        assertEquals(
            listOf(Problem.TITLE_TOO_LONG),
            Validation.problems(swimming.copy(title = emoji.repeat(Limits.EVENT_TITLE_MAX + 1))),
        )
    }

    @Test
    fun attachmentProblems() {
        val broken = ticket.copy(
            id = "not-a-uuid",
            fileName = "../secret",
            mimeType = "text/html",
            sizeBytes = Limits.ATTACHMENT_MAX_BYTES + 1,
            contentId = "../../x",
        )
        assertEquals(
            listOf(
                Problem.ID_INVALID,
                Problem.FILE_NAME_INVALID,
                Problem.FILE_TOO_LARGE,
                Problem.MIME_TYPE_NOT_ALLOWED,
                Problem.CONTENT_ID_INVALID,
            ),
            Validation.problems(broken),
        )
    }

    @Test
    fun deviceIdIsBase32NotUuid() {
        assertEquals(listOf(Problem.ID_INVALID), Validation.problems(Samples.device.copy(id = Samples.uuid(1))))
    }

    @Test
    fun remindersMatchEventKind() {
        val timed = swimming.time
        val allDay = Samples.nutcracker.time
        val minutes = Reminder.MinutesBefore(120)
        val days = Reminder.DaysBefore(1, LocalTime.of(18, 0))
        assertTrue(Validation.problems(listOf(minutes), timed).isEmpty())
        assertTrue(Validation.problems(listOf(days), allDay).isEmpty())
        assertEquals(listOf(Problem.REMINDER_INVALID), Validation.problems(listOf(days), timed))
        assertEquals(listOf(Problem.REMINDER_INVALID), Validation.problems(listOf(Reminder.MinutesBefore(-1)), timed))
        assertEquals(listOf(Problem.TOO_MANY_REMINDERS), Validation.problems(List(6) { minutes }, timed))
    }
}
