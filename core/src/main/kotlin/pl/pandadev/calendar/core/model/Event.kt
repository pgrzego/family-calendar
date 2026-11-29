@file:UseSerializers(InstantSerializer::class, LocalDateTimeSerializer::class)

package pl.pandadev.calendar.core.model

import java.time.Instant
import java.time.LocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * A calendar event (doc/data-model.md, Event). [time], [audience] and [recurrence] are field
 * groups: each is versioned and replaced as one unit when ops are merged.
 */
@Serializable
public data class Event(
    override val id: String,
    val calendarId: String,
    val title: String,
    @SerialName("when") @Serializable(with = EventTimeSerializer::class) val time: EventTime,
    val audience: Audience,
    val location: String? = null,
    val notes: String? = null,
    /** Null for a single event. */
    val recurrence: Recurrence? = null,
    /** Set on a changed single occurrence: the id of its series. */
    val seriesId: String? = null,
    /** Set on a changed single occurrence: the original start of the occurrence it replaces. */
    val originalStart: LocalDateTime? = null,
    val source: EventSource = EventSource(EventSourceType.MANUAL),
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity

/** Who an event is for. With [everyone] set, [memberIds] is ignored and members added later are included. */
@Serializable
public data class Audience(
    val everyone: Boolean,
    @Serializable(with = SortedStringSetSerializer::class) val memberIds: Set<String> = emptySet(),
) {
    public companion object {
        public val EVERYONE: Audience = Audience(everyone = true)

        public fun of(memberIds: Set<String>): Audience = Audience(everyone = false, memberIds = memberIds)
    }
}

/**
 * RFC 5545 RRULE (v1 subset, see doc/data-model.md) and cancelled occurrences, identified by
 * their original start. For all-day series an occurrence's start is its date at 00:00.
 */
@Serializable
public data class Recurrence(
    val rrule: String,
    val exDates: List<@Serializable(with = LocalDateTimeSerializer::class) LocalDateTime> = emptyList(),
)

@Serializable
public enum class EventSourceType { MANUAL, PHONE_CALENDAR, ICS_FILE, ICS_SUBSCRIPTION }

/** Where an event came from; [uid] lets a repeated import skip events it already brought in. */
@Serializable
public data class EventSource(
    val type: EventSourceType,
    val uid: String? = null,
    val importedAt: Instant? = null,
)
