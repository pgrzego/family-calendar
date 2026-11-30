package pl.pandadev.calendar.core.model

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/**
 * This phone's default reminders (doc/data-model.md, Local-only data). An event without its own
 * reminders on this phone gets [timed] or [allDay] if it is for any of [memberIds]; an event for
 * everyone counts for every member. Changing the defaults changes every such event.
 */
@Serializable
public data class ReminderDefaults(
    /** For timed events, a [Reminder.MinutesBefore]; null for none. */
    val timed: Reminder? = null,
    /** For all-day events, a [Reminder.DaysBefore]; null for none. */
    val allDay: Reminder? = null,
    @Serializable(with = SortedStringSetSerializer::class) val memberIds: Set<String> = emptySet(),
) {
    init {
        require(timed == null || timed is Reminder.MinutesBefore) { "timed default must be minutes before" }
        require(allDay == null || allDay is Reminder.DaysBefore) { "all-day default must be days before" }
    }

    /** The defaults for [event]: none if it isn't for any of [memberIds]. */
    public fun forEvent(event: Event): List<Reminder> {
        val audience = event.audience
        val forThem = memberIds.isNotEmpty() && (audience.everyone || audience.memberIds.any { it in memberIds })
        if (!forThem) return emptyList()
        return listOfNotNull(if (event.time is EventTime.Timed) timed else allDay)
    }

    public companion object {
        /** Until changed on this phone: 30 minutes before, the day before at 18:00, for events with [me]. */
        public fun initial(me: String?): ReminderDefaults = ReminderDefaults(
            timed = Reminder.MinutesBefore(30),
            allDay = Reminder.DaysBefore(1, LocalTime.of(18, 0)),
            memberIds = setOfNotNull(me),
        )
    }
}

public object Reminders {
    /** The reminders that apply to [event] on this phone: its [ownSet], else the [defaults]. */
    public fun effective(event: Event, sets: Map<String, List<Reminder>>, defaults: ReminderDefaults): List<Reminder> =
        ownSet(event, sets) ?: defaults.forEvent(event)

    /**
     * This phone's set for [event] or, for a changed occurrence without one, its series' set; null
     * when the defaults apply. [sets] holds this phone's sets by event id. Reminders that don't fit
     * the event's kind of time are left out, and a series' set with none that fit counts as none:
     * a "30 min before" series whose occurrence was moved to all day gets the all-day defaults.
     */
    public fun ownSet(event: Event, sets: Map<String, List<Reminder>>): List<Reminder>? {
        sets[event.id]?.let { own -> return own.filter { fits(it, event.time) } }
        val series = event.seriesId?.let { sets[it] } ?: return null
        val fitting = series.filter { fits(it, event.time) }
        return fitting.takeIf { it.isNotEmpty() || series.isEmpty() }
    }

    public fun fits(reminder: Reminder, time: EventTime): Boolean =
        Validation.problems(listOf(reminder), time).isEmpty()

    /** When [reminder] goes off for an occurrence at [time]; all-day dates are taken in [zone]. */
    public fun fireAt(reminder: Reminder, time: EventTime, zone: ZoneId): Instant? = when {
        reminder is Reminder.MinutesBefore && time is EventTime.Timed ->
            time.start.atZone(time.zone).toInstant().minus(Duration.ofMinutes(reminder.minutes.toLong()))
        reminder is Reminder.DaysBefore && time is EventTime.AllDay ->
            time.startDate.minusDays(reminder.days.toLong()).atTime(reminder.at).atZone(zone).toInstant()
        else -> null
    }
}

/** [reminder] goes off at [at] for [occurrence]. */
public data class Firing(val at: Instant, val occurrence: Occurrence, val reminder: Reminder)

/** Which reminders go off when (doc/architecture.md, Reminders). */
public object ReminderPlanner {
    /** Reminders go off at most 28 days before an occurrence; two more days cover zones and DST. */
    private val LEAD_MAX: Duration = Duration.ofDays(Limits.REMINDER_DAYS_MAX + 2L)

    /** An all-day reminder "on the day" goes off up to a day after the occurrence starts. */
    private val LAG_MAX: Duration = Duration.ofDays(2)

    /**
     * Reminders going off in `[from, to)`, earliest first. [remindersOf] gives an event's
     * reminders (see [Reminders.effective]); all-day events are placed in [zone]. Deleted events,
     * cancelled occurrences and occurrences replaced by a changed one are left out.
     */
    public fun firings(
        events: List<Event>,
        remindersOf: (Event) -> List<Reminder>,
        from: Instant,
        to: Instant,
        zone: ZoneId,
    ): List<Firing> {
        if (!from.isBefore(to)) return emptyList()
        val range = TimeRange(from.minus(LAG_MAX), to.plus(LEAD_MAX))
        val remindersById = HashMap<String, List<Reminder>>()
        return Occurrences.inRange(events.filterNot { it.deleted }, range, zone)
            .flatMap { occurrence ->
                val reminders = remindersById.getOrPut(occurrence.event.id) { remindersOf(occurrence.event) }
                reminders.mapNotNull { reminder ->
                    Reminders.fireAt(reminder, occurrence.time, zone)
                        ?.takeIf { !it.isBefore(from) && it.isBefore(to) }
                        ?.let { Firing(it, occurrence, reminder) }
                }
            }
            .distinctBy { Triple(it.at, it.occurrence.event.id, it.occurrence.originalStart) }
            .sortedBy { it.at }
    }
}
