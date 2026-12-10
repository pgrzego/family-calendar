package pl.pandadev.calendar.core.model

import java.time.ZoneOffset

/** Limits from doc/data-model.md. Lengths count Unicode code points. */
public object Limits {
    public const val FAMILY_NAME_MAX: Int = 60
    public const val MEMBER_NAME_MAX: Int = 40
    public const val DEVICE_LABEL_MAX: Int = 60
    public const val CALENDAR_NAME_MAX: Int = 60
    public const val EVENT_TITLE_MAX: Int = 200
    public const val LOCATION_MAX: Int = 500
    public const val NOTES_MAX: Int = 10_000
    public const val RRULE_MAX: Int = 500
    public const val EX_DATES_MAX: Int = 1_000
    public const val FILE_NAME_MAX: Int = 255
    public const val ATTACHMENT_MAX_BYTES: Long = 20L * 1024 * 1024
    /** Event dates outside these years are rejected (typos, broken imports). */
    public val EVENT_YEARS: IntRange = 1800..2400
    public const val REMINDERS_MAX: Int = 5
    public const val REMINDER_MINUTES_MAX: Int = 4 * 7 * 24 * 60
    public const val REMINDER_DAYS_MAX: Int = 28
    public const val LIST_NAME_MAX: Int = 60
    public const val LIST_ITEM_MAX: Int = 500
    public const val LISTS_MAX: Int = 100
    public const val LIST_ITEMS_MAX: Int = 1_000
    public val ATTACHMENT_MIME_TYPES: Set<String> = setOf("application/pdf", "image/jpeg", "image/webp", "image/png")
}

public enum class Problem {
    ID_INVALID,
    NAME_BLANK,
    NAME_TOO_LONG,
    COLOR_SLOT_INVALID,
    TITLE_BLANK,
    TITLE_TOO_LONG,
    LOCATION_TOO_LONG,
    NOTES_TOO_LONG,
    END_NOT_AFTER_START,
    DATE_OUT_OF_RANGE,
    NO_MEMBERS,
    RECURRENCE_INVALID,
    FILE_NAME_INVALID,
    FILE_TOO_LARGE,
    MIME_TYPE_NOT_ALLOWED,
    CONTENT_ID_INVALID,
    TOO_MANY_REMINDERS,
    REMINDER_INVALID,
    ITEM_BLANK,
    ITEM_TOO_LONG,
    POSITION_INVALID,
}

/**
 * Input checks (doc/data-model.md, Rules when applying ops). The UI runs them before saving;
 * entities from other phones that fail them are kept and shown as "needs attention".
 */
public object Validation {
    private val CONTENT_ID = Regex("[0-9a-f]{64}")

    public fun problems(entity: SyncedEntity): List<Problem> = buildList {
        val idOk = if (entity is Device) DeviceIds.isValid(entity.id) else Ids.isUuid(entity.id)
        if (!idOk) add(Problem.ID_INVALID)
        when (entity) {
            is Family -> checkName(entity.name, Limits.FAMILY_NAME_MAX)
            is Member -> {
                checkName(entity.name, Limits.MEMBER_NAME_MAX)
                if (entity.colorSlot < 0) add(Problem.COLOR_SLOT_INVALID)
            }
            is Device -> checkName(entity.label, Limits.DEVICE_LABEL_MAX)
            is Calendar -> {
                checkName(entity.name, Limits.CALENDAR_NAME_MAX)
                if ((entity.colorSlot ?: 0) < 0) add(Problem.COLOR_SLOT_INVALID)
            }
            is Event -> checkEvent(entity)
            is Attachment -> checkAttachment(entity)
            is Checklist -> {
                checkName(entity.name, Limits.LIST_NAME_MAX)
                if (!OrderKey.isValid(entity.position)) add(Problem.POSITION_INVALID)
            }
            is ChecklistItem -> {
                if (entity.text.isBlank()) add(Problem.ITEM_BLANK)
                if (entity.text.codePointLength() > Limits.LIST_ITEM_MAX) add(Problem.ITEM_TOO_LONG)
                if (!Ids.isUuid(entity.listId)) add(Problem.ID_INVALID)
                if (!OrderKey.isValid(entity.position)) add(Problem.POSITION_INVALID)
            }
        }
    }

    public fun problems(reminders: List<Reminder>, time: EventTime): List<Problem> = buildList {
        if (reminders.size > Limits.REMINDERS_MAX) add(Problem.TOO_MANY_REMINDERS)
        val allValid = reminders.all { reminder ->
            when (reminder) {
                is Reminder.MinutesBefore ->
                    time is EventTime.Timed && reminder.minutes in 0..Limits.REMINDER_MINUTES_MAX
                is Reminder.DaysBefore ->
                    time is EventTime.AllDay && reminder.days in 0..Limits.REMINDER_DAYS_MAX
            }
        }
        if (!allValid) add(Problem.REMINDER_INVALID)
    }

    private fun MutableList<Problem>.checkName(name: String, max: Int) {
        if (name.isBlank()) add(Problem.NAME_BLANK)
        if (name.codePointLength() > max) add(Problem.NAME_TOO_LONG)
    }

    private fun MutableList<Problem>.checkEvent(event: Event) {
        if (event.title.isBlank()) add(Problem.TITLE_BLANK)
        if (event.title.codePointLength() > Limits.EVENT_TITLE_MAX) add(Problem.TITLE_TOO_LONG)
        if ((event.location?.codePointLength() ?: 0) > Limits.LOCATION_MAX) add(Problem.LOCATION_TOO_LONG)
        if ((event.notes?.codePointLength() ?: 0) > Limits.NOTES_MAX) add(Problem.NOTES_TOO_LONG)
        val (startDate, endDate) = when (val time = event.time) {
            is EventTime.Timed -> time.start.toLocalDate() to time.end.toLocalDate()
            is EventTime.AllDay -> time.startDate to time.endDate
        }
        val endAfterStart = when (val time = event.time) {
            is EventTime.Timed -> time.end.isAfter(time.start)
            is EventTime.AllDay -> time.endDate.isAfter(time.startDate)
        }
        if (!endAfterStart) add(Problem.END_NOT_AFTER_START)
        if (startDate.year !in Limits.EVENT_YEARS || endDate.year !in Limits.EVENT_YEARS) add(Problem.DATE_OUT_OF_RANGE)
        if (!event.audience.everyone && event.audience.memberIds.isEmpty()) add(Problem.NO_MEMBERS)
        val recurrence = event.recurrence
        if (recurrence != null && !recurrenceValid(recurrence, event.time)) add(Problem.RECURRENCE_INVALID)
    }

    /** Readable within the v1 subset, not too long, and not ending before it starts. */
    private fun recurrenceValid(recurrence: Recurrence, time: EventTime): Boolean {
        if (recurrence.rrule.length > Limits.RRULE_MAX || recurrence.exDates.size > Limits.EX_DATES_MAX) return false
        val rule = RecurrenceRule.parse(recurrence.rrule) ?: return false
        val start = time.startDateTime()
        return when (val until = rule.until) {
            null -> true
            is Until.Date -> !until.date.isBefore(start.toLocalDate())
            is Until.Floating -> !until.dateTime.isBefore(start)
            is Until.Utc -> {
                val zone = (time as? EventTime.Timed)?.zone ?: ZoneOffset.UTC
                !until.instant.isBefore(start.atZone(zone).toInstant())
            }
        }
    }

    private fun MutableList<Problem>.checkAttachment(attachment: Attachment) {
        val name = attachment.fileName
        val unsafeChar = name.any { it == '/' || it == '\\' || it.isISOControl() }
        if (name.isBlank() || name.codePointLength() > Limits.FILE_NAME_MAX || unsafeChar) {
            add(Problem.FILE_NAME_INVALID)
        }
        if (attachment.sizeBytes !in 0..Limits.ATTACHMENT_MAX_BYTES) add(Problem.FILE_TOO_LARGE)
        if (attachment.mimeType !in Limits.ATTACHMENT_MIME_TYPES) add(Problem.MIME_TYPE_NOT_ALLOWED)
        if (!CONTENT_ID.matches(attachment.contentId)) add(Problem.CONTENT_ID_INVALID)
    }

    private fun String.codePointLength(): Int = codePointCount(0, length)
}
