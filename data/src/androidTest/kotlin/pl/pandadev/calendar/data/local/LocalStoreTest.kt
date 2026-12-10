package pl.pandadev.calendar.data.local

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.pandadev.calendar.core.model.Attachment
import pl.pandadev.calendar.core.model.Audience
import pl.pandadev.calendar.core.model.Calendar
import pl.pandadev.calendar.core.model.Checklist
import pl.pandadev.calendar.core.model.ChecklistItem
import pl.pandadev.calendar.core.model.CalendarKind
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Family
import pl.pandadev.calendar.core.model.Member
import pl.pandadev.calendar.core.model.MemberKind
import pl.pandadev.calendar.core.model.Problem
import pl.pandadev.calendar.core.model.Recurrence
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.core.model.ReminderDefaults
import pl.pandadev.calendar.core.model.Series
import pl.pandadev.calendar.core.model.TimeRange
import pl.pandadev.calendar.core.model.movedTo
import pl.pandadev.calendar.core.sync.EntityCodec
import pl.pandadev.calendar.core.sync.FieldState
import pl.pandadev.calendar.core.sync.Op
import pl.pandadev.calendar.core.time.Hlc

/** Runs on a phone or emulator against an in-memory Room database. */
@RunWith(AndroidJUnit4::class)
class LocalStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = AppDatabase.inMemory(context)
    private val clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00.123456Z"), ZoneOffset.UTC)
    private val store = newStore()
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private val partner = "BBBBBBBBBBBBBBBBBBBBBBBBBB"

    private fun newStore() = LocalStore(db, clock) { size -> ByteArray(size) }

    private fun uuid(n: Int) = "6f1c2a0e-0000-4000-8000-" + n.toString().padStart(12, '0')

    private val swimming = Event(
        id = uuid(10),
        calendarId = uuid(4),
        title = "Swimming lesson",
        time = EventTime.Timed(
            LocalDateTime.parse("2026-12-03T17:30"),
            LocalDateTime.parse("2026-12-03T18:30"),
            warsaw,
        ),
        audience = Audience.of(setOf(uuid(3))),
    )

    private val ticket = Attachment(
        id = uuid(20),
        eventId = swimming.id,
        fileName = "ticket.pdf",
        mimeType = "application/pdf",
        sizeBytes = 1000,
        contentId = "ab".repeat(32),
    )

    @After
    fun close() {
        db.close()
    }

    @Test
    fun deviceIdIsCreatedOnceAndKept() = runBlocking<Unit> {
        val id = store.deviceId()
        assertEquals("A".repeat(26), id)
        assertEquals(id, newStore().deviceId())
    }

    @Test
    fun newEntityIsStampedAndQueuedWithAllFields() = runBlocking<Unit> {
        assertEquals(SaveResult.Saved, store.save(swimming))
        val stored = store.get(EntityKind.EVENT, swimming.id)
        val expected =
            swimming.copy(createdAt = Instant.parse("2026-11-29T10:00:00.123Z"), createdBy = store.deviceId())
        assertEquals(expected, stored)
        val op = store.pendingOps().single()
        assertEquals(EntityType.EVENT, op.type)
        assertEquals(EntityCodec.fieldsOf(expected).keys - FieldState.DELETED, op.set.keys)
    }

    @Test
    fun editQueuesOnlyChangedFields() = runBlocking<Unit> {
        store.save(swimming)
        val stored = requireNotNull(store.get(EntityKind.EVENT, swimming.id))
        assertEquals(SaveResult.Unchanged, store.save(stored))
        assertEquals(SaveResult.Saved, store.save(stored.copy(location = "Pool B")))
        val ops = store.pendingOps()
        assertEquals(2, ops.size)
        assertEquals(JsonObject(mapOf("location" to JsonPrimitive("Pool B"))), ops[1].set)
        assertTrue(ops[1].hlc > ops[0].hlc)
    }

    @Test
    fun invalidEntityIsRejected() = runBlocking<Unit> {
        val result = store.save(swimming.copy(title = ""))
        assertEquals(SaveResult.Invalid(listOf(Problem.TITLE_BLANK)), result)
        assertTrue(store.pendingOps().isEmpty())
    }

    @Test
    fun deletingAnEventDeletesItsAttachmentsAndReminders() = runBlocking<Unit> {
        store.save(swimming)
        store.save(ticket)
        store.setReminders(swimming, listOf(Reminder.MinutesBefore(60)))
        assertEquals(listOf(ticket.id), store.observeAttachments(swimming.id).first().map { it.id })

        assertEquals(SaveResult.Saved, store.delete(EntityType.EVENT, swimming.id))

        assertTrue(store.observeAll(EntityKind.EVENT).first().isEmpty())
        assertTrue(store.observeAttachments(swimming.id).first().isEmpty())
        assertTrue(requireNotNull(store.get(EntityKind.ATTACHMENT, ticket.id)).deleted)
        assertNull(store.reminders(swimming.id))
        assertEquals(SaveResult.Unchanged, store.delete(EntityType.EVENT, swimming.id))
        assertEquals(SaveResult.NotFound, store.delete(EntityType.EVENT, uuid(99)))
    }

    @Test
    fun editingAnEventDeletedByPartnerReportsIt() = runBlocking<Unit> {
        store.save(swimming)
        val stored = requireNotNull(store.get(EntityKind.EVENT, swimming.id))
        val delete = Op(Hlc(clock.millis() + 1, 0, partner), EntityType.EVENT, swimming.id, FieldState.DELETE_SET)
        store.applyRemote(listOf(delete))
        assertEquals(SaveResult.Deleted, store.save(stored.copy(title = "Swimming")))
    }

    @Test
    fun remoteOpsMergeAndMoveTheClockForward() = runBlocking<Unit> {
        store.save(swimming)
        val future = Hlc(clock.millis() + 3_600_000, 0, partner)
        val changed = store.applyRemote(
            listOf(Op(future, EntityType.EVENT, swimming.id, JsonObject(mapOf("title" to JsonPrimitive("Swim")))))
        )
        assertEquals(1, changed)
        assertEquals("Swim", store.get(EntityKind.EVENT, swimming.id)?.title)
        assertEquals(0, store.applyRemote(listOf(Op(future, EntityType.EVENT, swimming.id, JsonObject(emptyMap())))))

        store.save(requireNotNull(store.get(EntityKind.EVENT, swimming.id)).copy(notes = "Goggles"))
        assertTrue(store.pendingOps().last().hlc > future)
        // A new store on the same DB continues from the stored clock.
        newStore().save(requireNotNull(store.get(EntityKind.EVENT, swimming.id)).copy(notes = "Towel"))
        assertTrue(store.pendingOps().last().hlc > future)
    }

    @Test
    fun editArrivingBeforeCreateIsHiddenUntilComplete() = runBlocking<Unit> {
        val id = uuid(30)
        val title = JsonObject(mapOf("title" to JsonPrimitive("Late")))
        val edit = Op(Hlc(clock.millis() + 2, 0, partner), EntityType.EVENT, id, title)
        store.applyRemote(listOf(edit))
        assertNull(store.get(EntityKind.EVENT, id))
        assertTrue(store.observeAll(EntityKind.EVENT).first().isEmpty())

        val create = Op(
            Hlc(clock.millis() + 1, 0, partner),
            EntityType.EVENT,
            id,
            FieldState.creationSet(EntityCodec.fieldsOf(swimming.copy(id = id)), clock.instant(), partner),
        )
        store.applyRemote(listOf(create))
        assertEquals("Late", store.get(EntityKind.EVENT, id)?.title)
    }

    @Test
    fun eventsAreFoundByRange() = runBlocking<Unit> {
        val weekly = swimming.copy(id = uuid(11), recurrence = Recurrence("FREQ=WEEKLY;BYDAY=TH"))
        val christmas = swimming.copy(
            id = uuid(12),
            time = EventTime.AllDay(LocalDate.parse("2026-12-24"), LocalDate.parse("2026-12-27")),
            audience = Audience.EVERYONE,
        )
        listOf(swimming, weekly, christmas).forEach { assertEquals(SaveResult.Saved, store.save(it)) }

        suspend fun idsIn(from: String, to: String): Set<String> =
            store.observeEvents(TimeRange(Instant.parse(from), Instant.parse(to))).first().map { it.id }.toSet()
        assertEquals(setOf(swimming.id, weekly.id), idsIn("2026-12-03T00:00:00Z", "2026-12-04T00:00:00Z"))
        assertEquals(setOf(weekly.id, christmas.id), idsIn("2026-12-25T00:00:00Z", "2026-12-26T00:00:00Z"))
        assertEquals(emptySet<String>(), idsIn("2026-11-01T00:00:00Z", "2026-11-02T00:00:00Z"))
    }

    @Test
    fun saveAllStoresEverythingOrNothing() = runBlocking<Unit> {
        val me = Member(uuid(2), "Piotr", MemberKind.ADULT, colorSlot = 0, sortOrder = 0)
        val kid = Member(uuid(3), "Kid", MemberKind.CHILD, colorSlot = 2, sortOrder = 1)
        val family = Family(uuid(1), "Our family")
        val calendar = Calendar(uuid(4), "Family", CalendarKind.FAMILY)

        val invalid = store.saveAll(listOf(family, calendar, me, kid.copy(name = " ")), myMemberId = me.id)
        assertEquals(SaveResult.Invalid(listOf(Problem.NAME_BLANK)), invalid)
        assertTrue(store.observeAll(EntityKind.MEMBER).first().isEmpty())
        assertNull(store.observeMyMemberId().first())

        assertEquals(SaveResult.Saved, store.saveAll(listOf(family, calendar, me, kid), myMemberId = me.id))
        assertEquals(setOf(me.id, kid.id), store.observeAll(EntityKind.MEMBER).first().map { it.id }.toSet())
        assertEquals(me.id, store.observeMyMemberId().first())
        assertEquals(4, store.pendingOps().size)
    }

    @Test
    fun deletingASeriesAlsoDeletesItsChangedOccurrences() = runBlocking<Unit> {
        val weekly = swimming.copy(recurrence = Recurrence("FREQ=WEEKLY;BYDAY=TH"))
        store.save(weekly)
        val second = LocalDateTime.parse("2026-12-10T17:30")
        val moved = weekly.copy(title = "Swim", time = weekly.time.movedTo(second.plusMinutes(30)))
        val override = Series.editOne(weekly, second, moved, overrideId = uuid(31)).save.single()
        assertEquals(SaveResult.Saved, store.save(override))
        assertEquals(listOf(override.id), store.overrides(weekly.id).map { it.id })

        val change = Series.deleteAll(weekly)
        assertEquals(SaveResult.Saved, store.saveAll(change.save, deleteEventIds = change.deleteIds))
        assertTrue(store.overrides(weekly.id).isEmpty())
        assertTrue(requireNotNull(store.get(EntityKind.EVENT, override.id)).deleted)
    }

    @Test
    fun remindersAreValidatedAndKeptPerPhone() = runBlocking<Unit> {
        store.save(swimming)
        assertNull(store.reminders(swimming.id))
        val daily = listOf(Reminder.DaysBefore(1, LocalTime.of(18, 0)))
        assertEquals(SaveResult.Invalid(listOf(Problem.REMINDER_INVALID)), store.setReminders(swimming, daily))
        val reminders = listOf(Reminder.MinutesBefore(120), Reminder.MinutesBefore(15))
        assertEquals(SaveResult.Saved, store.setReminders(swimming, reminders))
        assertEquals(reminders, store.reminders(swimming.id))
        assertEquals(mapOf(swimming.id to reminders), store.observeReminderSets().first())
        assertEquals(1, store.pendingOps().size)

        store.clearReminders(swimming.id)
        assertNull(store.reminders(swimming.id))
        assertEquals(emptyMap<String, List<Reminder>>(), store.observeReminderSets().first())
    }

    @Test
    fun deletingAListDeletesItsItems() = runBlocking<Unit> {
        val shopping = Checklist(uuid(40), "Shopping", position = "V")
        val milk = ChecklistItem(uuid(41), shopping.id, "Milk", position = "V")
        val bread = ChecklistItem(uuid(42), shopping.id, "Bread", checked = true, position = "W")
        assertEquals(SaveResult.Saved, store.saveAll(listOf(shopping, milk, bread)))
        assertEquals(setOf("Milk", "Bread"), store.observeListItems(shopping.id).first().map { it.text }.toSet())

        assertEquals(SaveResult.Saved, store.deleteAll(EntityType.LIST_ITEM, listOf(bread.id)))
        assertEquals(listOf("Milk"), store.observeListItems(shopping.id).first().map { it.text })

        store.delete(EntityType.LIST, shopping.id)
        assertTrue(requireNotNull(store.get(EntityKind.LIST_ITEM, milk.id)).deleted)
        assertEquals(emptyList<ChecklistItem>(), store.observeListItems(shopping.id).first())
        // Each deletion is its own op, so it reaches the other phones: 3 saves and 3 deletes.
        assertEquals(6, store.pendingOps().size)
    }

    @Test
    fun reminderDefaultsStartWithThisPhonesMember() = runBlocking<Unit> {
        assertEquals(ReminderDefaults.initial(null), store.observeReminderDefaults().first())
        val me = Member(uuid(2), "Piotr", MemberKind.ADULT, colorSlot = 0, sortOrder = 0)
        store.saveAll(listOf(Family(uuid(1), "Our family"), me), myMemberId = me.id)
        assertEquals(ReminderDefaults.initial(me.id), store.observeReminderDefaults().first())

        val changed = ReminderDefaults(timed = Reminder.MinutesBefore(60), memberIds = setOf(me.id, uuid(3)))
        store.setReminderDefaults(changed)
        assertEquals(changed, store.observeReminderDefaults().first())
        // Local only: no ops besides the family and the member.
        assertEquals(2, store.pendingOps().size)

        assertNull(store.remindersShownUntil())
        store.setRemindersShownUntil(clock.instant())
        assertEquals(clock.instant(), store.remindersShownUntil())
    }
}
