package pl.pandadev.calendar.ui.event

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import pl.pandadev.calendar.core.model.Audience
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Recurrence
import pl.pandadev.calendar.core.model.RecurrenceRule
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.core.model.ReminderDefaults
import pl.pandadev.calendar.core.model.firstDate
import pl.pandadev.calendar.core.model.movedTo

/**
 * The editor's fields. For all-day events [endDate] is the last day, inclusive, as people say it;
 * the stored event uses an exclusive end date (doc/data-model.md, Event). Times are kept while
 * "All day" is on, so switching it off restores them.
 */
data class EventForm(
    val title: String,
    val everyone: Boolean,
    val memberIds: Set<String>,
    val allDay: Boolean,
    val startDate: LocalDate,
    val startTime: LocalTime,
    val endDate: LocalDate,
    val endTime: LocalTime,
    /** Zone of a timed event: the phone's for new events, the event's own when editing. */
    val zone: ZoneId,
    val location: String = "",
    val notes: String = "",
    /** Null when the event doesn't repeat, or when its rule is a [customRule]. */
    val repeat: Repeat? = null,
    /** A stored rule the editor can't show; kept unchanged unless another repeat option is chosen. */
    val customRule: String? = null,
    /** The rule as stored when editing began, kept as written while the repeat options don't change. */
    val originalRule: String? = null,
    /**
     * This phone's own reminders for the event; null while it follows the defaults. Not synced
     * (doc/data-model.md, Local-only data).
     */
    val reminders: List<Reminder>? = null,
) {
    private val start: LocalDateTime get() = LocalDateTime.of(startDate, startTime)
    private val end: LocalDateTime get() = LocalDateTime.of(endDate, endTime)

    /** Moving the start keeps the event's length, as in most calendar apps. */
    fun withStartDate(date: LocalDate): EventForm = moveStartTo(LocalDateTime.of(date, startTime))

    fun withStartTime(time: LocalTime): EventForm = moveStartTo(LocalDateTime.of(startDate, time))

    fun withEndDate(date: LocalDate): EventForm = copy(endDate = date)

    fun withEndTime(time: LocalTime): EventForm = copy(endTime = time)

    /** Reminders of the other kind don't fit, so the event goes back to the defaults. */
    fun withAllDay(on: Boolean): EventForm {
        val switched = copy(allDay = on, reminders = if (on == allDay) reminders else null)
        return when {
            on && endDate.isBefore(startDate) -> switched.copy(endDate = startDate)
            !on && !end.isAfter(start) -> switched.withEnd(start.plus(DEFAULT_LENGTH))
            else -> switched
        }
    }

    fun withRepeat(value: Repeat?): EventForm = copy(repeat = value, customRule = null)

    /** The defaults that apply to the event as it's filled in now: they depend on who it's for and on "All day". */
    fun defaultReminders(defaults: ReminderDefaults): List<Reminder> = defaults.forEvent(toEvent(null, "", ""))

    fun withEveryone(): EventForm = copy(everyone = true, memberIds = emptySet())

    /** Tapping a member while "Everyone" is on selects just that member. */
    fun toggleMember(id: String): EventForm {
        val ids = when {
            everyone -> setOf(id)
            id in memberIds -> memberIds - id
            else -> memberIds + id
        }
        return copy(everyone = false, memberIds = ids)
    }

    /** The event to save: [original] with the edited fields, or a new event. */
    fun toEvent(original: Event?, newId: String, calendarId: String): Event {
        val time = if (allDay) EventTime.AllDay(startDate, endDate.plusDays(1)) else EventTime.Timed(start, end, zone)
        val audience = if (everyone) Audience.EVERYONE else Audience.of(memberIds)
        val recurrence = rrule()?.let { Recurrence(it, original?.recurrence?.exDates.orEmpty()) }
        val cleanTitle = title.trim()
        val cleanLocation = location.trim().ifEmpty { null }
        val cleanNotes = notes.trim().ifEmpty { null }
        return original?.copy(
            title = cleanTitle,
            time = time,
            audience = audience,
            location = cleanLocation,
            notes = cleanNotes,
            recurrence = recurrence,
        ) ?: Event(
            id = newId,
            calendarId = calendarId,
            title = cleanTitle,
            time = time,
            audience = audience,
            location = cleanLocation,
            notes = cleanNotes,
            recurrence = recurrence,
        )
    }

    private fun rrule(): String? {
        if (customRule != null) return customRule
        val chosen = repeat ?: return null
        val stored = originalRule ?: return chosen.toRule(startDate, allDay, zone).format()
        val storedRepeat = RecurrenceRule.parse(stored)?.let { Repeat.from(it, startDate, zone) }
        return if (storedRepeat == chosen) stored else chosen.toRule(startDate, allDay, zone).format()
    }

    private fun moveStartTo(newStart: LocalDateTime): EventForm {
        val length = Duration.between(start, end).takeUnless { it.isNegative } ?: DEFAULT_LENGTH
        return copy(startDate = newStart.toLocalDate(), startTime = newStart.toLocalTime())
            .withEnd(newStart.plus(length))
    }

    private fun withEnd(newEnd: LocalDateTime): EventForm =
        copy(endDate = newEnd.toLocalDate(), endTime = newEnd.toLocalTime())

    companion object {
        val DEFAULT_LENGTH: Duration = Duration.ofHours(1)
        private val EVENING: LocalTime = LocalTime.of(18, 0)
        private val LAST_FULL_HOUR: LocalTime = LocalTime.of(23, 0)

        /**
         * A new one-hour event on [date] for [myMemberId] (or everyone if unknown): starting at the
         * next full hour when [date] is today, otherwise at 18:00.
         */
        fun new(date: LocalDate, now: ZonedDateTime, myMemberId: String?): EventForm {
            val startTime = when {
                date != now.toLocalDate() -> EVENING
                now.toLocalTime() >= LAST_FULL_HOUR -> LAST_FULL_HOUR
                else -> now.toLocalTime().truncatedTo(ChronoUnit.HOURS).plusHours(1)
            }
            val end = LocalDateTime.of(date, startTime).plus(DEFAULT_LENGTH)
            return EventForm(
                title = "",
                everyone = myMemberId == null,
                memberIds = setOfNotNull(myMemberId),
                allDay = false,
                startDate = date,
                startTime = startTime,
                endDate = end.toLocalDate(),
                endTime = end.toLocalTime(),
                zone = now.zone,
            )
        }

        /**
         * The fields of an existing event, or of its occurrence starting at [occurrenceStart].
         * All-day events get 18:00 to 19:00 in case they're switched to timed.
         */
        fun from(event: Event, phoneZone: ZoneId, occurrenceStart: LocalDateTime? = null): EventForm {
            val shown = occurrenceStart?.let { event.time.movedTo(it) } ?: event.time
            val zone = (shown as? EventTime.Timed)?.zone ?: phoneZone
            val rrule = event.recurrence?.rrule
            val repeat = rrule?.let { RecurrenceRule.parse(it) }?.let { Repeat.from(it, shown.firstDate(), zone) }
            val base = EventForm(
                title = event.title,
                everyone = event.audience.everyone,
                memberIds = event.audience.memberIds,
                allDay = false,
                startDate = LocalDate.MIN,
                startTime = EVENING,
                endDate = LocalDate.MIN,
                endTime = EVENING.plus(DEFAULT_LENGTH),
                zone = phoneZone,
                location = event.location.orEmpty(),
                notes = event.notes.orEmpty(),
                repeat = repeat,
                customRule = rrule.takeIf { repeat == null },
                originalRule = rrule,
            )
            return when (val time = shown) {
                is EventTime.Timed -> base.copy(
                    startDate = time.start.toLocalDate(),
                    startTime = time.start.toLocalTime(),
                    endDate = time.end.toLocalDate(),
                    endTime = time.end.toLocalTime(),
                    zone = time.zone,
                )
                is EventTime.AllDay -> base.copy(
                    allDay = true,
                    startDate = time.startDate,
                    endDate = time.endDate.minusDays(1),
                )
            }
        }
    }
}
