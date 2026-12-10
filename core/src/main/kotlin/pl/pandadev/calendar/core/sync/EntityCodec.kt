package pl.pandadev.calendar.core.sync

import java.time.DateTimeException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import pl.pandadev.calendar.core.model.Attachment
import pl.pandadev.calendar.core.model.Calendar
import pl.pandadev.calendar.core.model.Checklist
import pl.pandadev.calendar.core.model.ChecklistItem
import pl.pandadev.calendar.core.model.Device
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.Family
import pl.pandadev.calendar.core.model.Member
import pl.pandadev.calendar.core.model.SyncedEntity
import pl.pandadev.calendar.core.time.Hlc
import pl.pandadev.calendar.core.time.HlcSerializer

/** JSON forms of entities, field states and ops, shared by the local DB and the sync files. */
public object EntityCodec {
    /**
     * Every field is written, nulls and defaults included, so a field cleared on one phone is
     * cleared on the other. Unknown keys are ignored when reading (forward compatibility).
     */
    public val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val versionsSerializer = MapSerializer(String.serializer(), HlcSerializer)

    /** All fields of [entity] except `id`, keyed as in ops. */
    public fun fieldsOf(entity: SyncedEntity): JsonObject {
        val element = when (entity) {
            is Family -> json.encodeToJsonElement(Family.serializer(), entity)
            is Member -> json.encodeToJsonElement(Member.serializer(), entity)
            is Device -> json.encodeToJsonElement(Device.serializer(), entity)
            is Calendar -> json.encodeToJsonElement(Calendar.serializer(), entity)
            is Event -> json.encodeToJsonElement(Event.serializer(), entity)
            is Attachment -> json.encodeToJsonElement(Attachment.serializer(), entity)
            is Checklist -> json.encodeToJsonElement(Checklist.serializer(), entity)
            is ChecklistItem -> json.encodeToJsonElement(ChecklistItem.serializer(), entity)
        }
        return JsonObject(element.jsonObject - FieldState.ID)
    }

    /** Throws [IllegalArgumentException] or [DateTimeException] when [fields] don't form a valid [T]. */
    public fun <T : SyncedEntity> decode(kind: EntityKind<T>, id: String, fields: JsonObject): T =
        json.decodeFromJsonElement(kind.deserializer, JsonObject(fields + (FieldState.ID to JsonPrimitive(id))))

    /**
     * Null when the fields are incomplete or malformed, for example when an edit arrived before
     * the op that created the entity. Such entities are kept but not shown.
     */
    public fun <T : SyncedEntity> decodeOrNull(kind: EntityKind<T>, id: String, fields: JsonObject): T? =
        try {
            decode(kind, id, fields)
        } catch (e: IllegalArgumentException) { // includes SerializationException
            null
        } catch (e: DateTimeException) {
            null
        }

    public fun encodeFields(fields: JsonObject): String = json.encodeToString(JsonObject.serializer(), fields)

    public fun decodeFields(text: String): JsonObject = json.parseToJsonElement(text).jsonObject

    public fun encodeVersions(versions: Map<String, Hlc>): String = json.encodeToString(versionsSerializer, versions)

    public fun decodeVersions(text: String): Map<String, Hlc> = json.decodeFromString(versionsSerializer, text)

    public fun encodeOp(op: Op): String = json.encodeToString(Op.serializer(), op)

    public fun decodeOp(text: String): Op = json.decodeFromString(Op.serializer(), text)
}
