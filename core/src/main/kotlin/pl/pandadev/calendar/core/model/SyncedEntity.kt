package pl.pandadev.calendar.core.model

import java.time.Instant
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * An entity that every phone holds and that is synced through ops (doc/data-model.md).
 *
 * [createdAt] and [createdBy] are stamped by the local store when the entity is first saved;
 * whatever the caller passes for a new entity is replaced. [deleted] is changed only through
 * the store's delete function, never by saving an edited copy.
 */
public sealed interface SyncedEntity {
    public val id: String
    public val createdAt: Instant
    public val createdBy: String
    public val deleted: Boolean
}

/** The `type` of an op. Adding a value is a schema change (doc/coding-rules.md, Sync format). */
@Serializable
public enum class EntityType {
    @SerialName("family") FAMILY,
    @SerialName("member") MEMBER,
    @SerialName("device") DEVICE,
    @SerialName("calendar") CALENDAR,
    @SerialName("event") EVENT,
    @SerialName("attachment") ATTACHMENT,

    /** Schema 2. */
    @SerialName("list") LIST,

    /** Schema 2. */
    @SerialName("listItem") LIST_ITEM,
}

public val SyncedEntity.type: EntityType
    get() = when (this) {
        is Family -> EntityType.FAMILY
        is Member -> EntityType.MEMBER
        is Device -> EntityType.DEVICE
        is Calendar -> EntityType.CALENDAR
        is Event -> EntityType.EVENT
        is Attachment -> EntityType.ATTACHMENT
        is Checklist -> EntityType.LIST
        is ChecklistItem -> EntityType.LIST_ITEM
    }

/** Ties an [EntityType] to its Kotlin class, for typed reads from the store. */
public class EntityKind<out T : SyncedEntity> private constructor(
    public val type: EntityType,
    internal val deserializer: DeserializationStrategy<T>,
) {
    override fun toString(): String = "EntityKind($type)"

    public companion object {
        public val FAMILY: EntityKind<Family> = EntityKind(EntityType.FAMILY, Family.serializer())
        public val MEMBER: EntityKind<Member> = EntityKind(EntityType.MEMBER, Member.serializer())
        public val DEVICE: EntityKind<Device> = EntityKind(EntityType.DEVICE, Device.serializer())
        public val CALENDAR: EntityKind<Calendar> = EntityKind(EntityType.CALENDAR, Calendar.serializer())
        public val EVENT: EntityKind<Event> = EntityKind(EntityType.EVENT, Event.serializer())
        public val ATTACHMENT: EntityKind<Attachment> = EntityKind(EntityType.ATTACHMENT, Attachment.serializer())
        public val LIST: EntityKind<Checklist> = EntityKind(EntityType.LIST, Checklist.serializer())
        public val LIST_ITEM: EntityKind<ChecklistItem> = EntityKind(EntityType.LIST_ITEM, ChecklistItem.serializer())

        public fun of(type: EntityType): EntityKind<SyncedEntity> = when (type) {
            EntityType.FAMILY -> FAMILY
            EntityType.MEMBER -> MEMBER
            EntityType.DEVICE -> DEVICE
            EntityType.CALENDAR -> CALENDAR
            EntityType.EVENT -> EVENT
            EntityType.ATTACHMENT -> ATTACHMENT
            EntityType.LIST -> LIST
            EntityType.LIST_ITEM -> LIST_ITEM
        }
    }
}
