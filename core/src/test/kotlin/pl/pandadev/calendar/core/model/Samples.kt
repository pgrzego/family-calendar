package pl.pandadev.calendar.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Fixed entities for tests. */
internal object Samples {
    const val DEVICE_A = "AAAAAAAAAAAAAAAAAAAAAAAAAA"
    const val DEVICE_B = "BBBBBBBBBBBBBBBBBBBBBBBBBB"
    val CREATED: Instant = Instant.parse("2026-11-29T10:00:00Z")
    val WARSAW: ZoneId = ZoneId.of("Europe/Warsaw")

    fun uuid(n: Int): String = "6f1c2a0e-0000-4000-8000-" + n.toString().padStart(12, '0')

    val family = Family(uuid(1), "Our family", CREATED, DEVICE_A)
    val adult = Member(uuid(2), "Piotr", MemberKind.ADULT, colorSlot = 0, sortOrder = 0, CREATED, DEVICE_A)
    val kid = Member(uuid(3), "Kid", MemberKind.CHILD, colorSlot = 2, sortOrder = 2, CREATED, DEVICE_A)
    val device =
        Device(DEVICE_A, adult.id, "Pixel 9", storageKeyId = "AKIAEXAMPLE", createdAt = CREATED, createdBy = DEVICE_A)
    val calendar = Calendar(uuid(4), "Family", CalendarKind.FAMILY, createdAt = CREATED, createdBy = DEVICE_A)

    val swimming = Event(
        id = uuid(10),
        calendarId = calendar.id,
        title = "Swimming lesson",
        time = EventTime.Timed(
            LocalDateTime.parse("2026-12-03T17:30"),
            LocalDateTime.parse("2026-12-03T18:30"),
            WARSAW,
        ),
        audience = Audience.of(setOf(kid.id, adult.id)),
        location = "Pool",
        recurrence = Recurrence("FREQ=WEEKLY;BYDAY=TH", listOf(LocalDateTime.parse("2026-12-24T17:30"))),
        createdAt = CREATED,
        createdBy = DEVICE_A,
    )

    val nutcracker = Event(
        id = uuid(11),
        calendarId = calendar.id,
        title = "The Nutcracker",
        time = EventTime.AllDay(LocalDate.parse("2026-12-05"), LocalDate.parse("2026-12-06")),
        audience = Audience.EVERYONE,
        notes = "Row 7",
        source = EventSource(EventSourceType.ICS_FILE, uid = "abc@example.com", importedAt = CREATED),
        createdAt = CREATED,
        createdBy = DEVICE_B,
    )

    val ticket = Attachment(
        id = uuid(20),
        eventId = nutcracker.id,
        fileName = "tickets.pdf",
        mimeType = "application/pdf",
        sizeBytes = 123_456,
        contentId = "0123456789abcdef".repeat(4),
        createdAt = CREATED,
        createdBy = DEVICE_B,
    )

    val shopping = Checklist(uuid(30), "Shopping", position = "V", createdAt = CREATED, createdBy = DEVICE_A)
    val milk = ChecklistItem(uuid(31), shopping.id, "Milk", checked = true, position = "V", CREATED, DEVICE_B)

    val all: List<SyncedEntity> =
        listOf(family, adult, kid, device, calendar, swimming, nutcracker, ticket, shopping, milk)
}
