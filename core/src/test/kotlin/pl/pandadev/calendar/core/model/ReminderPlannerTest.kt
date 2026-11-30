package pl.pandadev.calendar.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import pl.pandadev.calendar.core.model.Samples.WARSAW
import pl.pandadev.calendar.core.sync.EntityCodec

class ReminderPlannerTest {
    private val adult = Samples.adult.id
    private val kid = Samples.kid.id

    /** 30 minutes before, the day before at 18:00, for events with the adult. */
    private val defaults = ReminderDefaults.initial(adult)

    private val decemberStart = Instant.parse("2026-11-30T23:00:00Z")
    private val decemberEnd = Instant.parse("2026-12-31T23:00:00Z")

    private fun firings(
        events: List<Event>,
        sets: Map<String, List<Reminder>> = emptyMap(),
        defaults: ReminderDefaults = this.defaults,
        from: Instant = decemberStart,
        to: Instant = decemberEnd,
    ): List<Firing> = ReminderPlanner.firings(events, { Reminders.effective(it, sets, defaults) }, from, to, WARSAW)

    private fun instants(vararg texts: String) = texts.map(Instant::parse)

    @Test
    fun defaultsGoOffBeforeEveryOccurrence() {
        // Swimming: Thursdays 17:30 in Warsaw (UTC+1), 24 December cancelled. Nutcracker: all day on 5 December.
        assertEquals(
            instants(
                "2026-12-03T16:00:00Z",
                "2026-12-04T17:00:00Z",
                "2026-12-10T16:00:00Z",
                "2026-12-17T16:00:00Z",
                "2026-12-31T16:00:00Z",
            ),
            firings(listOf(Samples.swimming, Samples.nutcracker)).map { it.at },
        )
    }

    @Test
    fun defaultsAreOnlyForTheChosenMembers() {
        val kidOnly = Samples.swimming.copy(audience = Audience.of(setOf(kid)))
        assertEquals(emptyList<Firing>(), firings(listOf(kidOnly)))
        assertEquals(4, firings(listOf(kidOnly), defaults = defaults.copy(memberIds = setOf(kid))).size)
        // An event for everyone counts for every member; nobody chosen means no defaults.
        assertEquals(1, firings(listOf(Samples.nutcracker), defaults = defaults.copy(memberIds = setOf(kid))).size)
        val nobody = defaults.copy(memberIds = emptySet())
        assertEquals(emptyList<Firing>(), firings(listOf(Samples.nutcracker), defaults = nobody))
    }

    @Test
    fun ownSetReplacesDefaultsAndChangedOccurrenceKeepsTheSeriesSet() {
        val swimming = Samples.swimming
        val moved = Series.editOne(
            series = swimming,
            originalStart = LocalDateTime.parse("2026-12-10T17:30"),
            edited = swimming.copy(time = swimming.time.movedTo(LocalDateTime.parse("2026-12-11T16:00"))),
            overrideId = Samples.uuid(50),
        ).save.single()
        val sets = mapOf(Samples.swimming.id to listOf(Reminder.MinutesBefore(60), Reminder.MinutesBefore(0)))

        val result = firings(listOf(Samples.swimming, moved), sets)
        assertEquals(8, result.size)
        assertEquals(Instant.parse("2026-12-03T15:30:00Z"), result.first().at)
        assertEquals(
            instants("2026-12-11T14:00:00Z", "2026-12-11T15:00:00Z"),
            result.filter { it.occurrence.event == moved }.map { it.at },
        )

        // The changed occurrence's own set wins, even when it's empty.
        assertEquals(6, firings(listOf(Samples.swimming, moved), sets + (moved.id to emptyList())).size)
    }

    @Test
    fun remindersThatDontFitTheEventAreLeftOut() {
        val sets = mapOf(Samples.nutcracker.id to listOf(Reminder.MinutesBefore(30)))
        assertEquals(emptyList<Firing>(), firings(listOf(Samples.nutcracker), sets))
    }

    @Test
    fun occurrenceMovedToAllDayGetsTheAllDayDefaults() {
        val swimming = Samples.swimming
        val day = LocalDate.parse("2026-12-10")
        val allDay = Series.editOne(
            series = swimming,
            originalStart = LocalDateTime.parse("2026-12-10T17:30"),
            edited = swimming.copy(time = EventTime.AllDay(day, day.plusDays(1))),
            overrideId = Samples.uuid(51),
        ).save.single()
        val sets = mapOf(swimming.id to listOf(Reminder.MinutesBefore(60)))
        assertEquals(listOf(defaults.allDay), Reminders.effective(allDay, sets, defaults))
        // A series set to no reminders stays without them.
        assertEquals(emptyList<Reminder>(), Reminders.effective(allDay, mapOf(swimming.id to emptyList()), defaults))
    }

    @Test
    fun windowIncludesItsStartAndExcludesItsEnd() {
        val result = firings(
            listOf(Samples.swimming),
            from = Instant.parse("2026-12-03T16:00:00Z"),
            to = Instant.parse("2026-12-10T16:00:00Z"),
        )
        assertEquals(instants("2026-12-03T16:00:00Z"), result.map { it.at })
    }

    @Test
    fun allDayReminderOnTheDayGoesOffAfterTheEventStarts() {
        val sets = mapOf(Samples.nutcracker.id to listOf(Reminder.DaysBefore(0, LocalTime.of(9, 0))))
        val result = firings(
            listOf(Samples.nutcracker),
            sets,
            from = Instant.parse("2026-12-05T00:00:00Z"),
            to = Instant.parse("2026-12-06T00:00:00Z"),
        )
        assertEquals(instants("2026-12-05T08:00:00Z"), result.map { it.at })
    }

    @Test
    fun deletedEventsHaveNoReminders() {
        assertEquals(emptyList<Firing>(), firings(listOf(Samples.nutcracker.copy(deleted = true))))
    }

    @Test
    fun defaultsUseTheDocumentedFormatAndCheckTheirKinds() {
        val text = EntityCodec.json.encodeToString(ReminderDefaults.serializer(), defaults)
        assertEquals(
            """{"timed":{"minutesBefore":30},"allDay":{"daysBefore":1,"at":"18:00"},"memberIds":["$adult"]}""",
            text,
        )
        assertEquals(defaults, EntityCodec.json.decodeFromString(ReminderDefaults.serializer(), text))
        assertThrows(IllegalArgumentException::class.java) {
            ReminderDefaults(timed = Reminder.DaysBefore(1, LocalTime.NOON))
        }
    }
}
