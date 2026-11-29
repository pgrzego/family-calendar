package pl.pandadev.calendar.core.model

import java.time.LocalTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * A personal reminder, stored only on this phone and never synced (doc/data-model.md,
 * Local-only data). For a repeating event it applies to every occurrence.
 */
@Serializable(with = ReminderSerializer::class)
public sealed interface Reminder {
    /** For timed events: `{"minutesBefore": 120}`. */
    public data class MinutesBefore(val minutes: Int) : Reminder

    /** For all-day events: `{"daysBefore": 1, "at": "18:00"}`. */
    public data class DaysBefore(val days: Int, val at: LocalTime) : Reminder
}

/** JSON only; reminders are kept in the local DB and never leave the phone. */
public object ReminderSerializer : KSerializer<Reminder> {
    private const val MINUTES_BEFORE = "minutesBefore"
    private const val DAYS_BEFORE = "daysBefore"
    private const val AT = "at"

    override val descriptor: SerialDescriptor = JsonObject.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Reminder) {
        val json = encoder as? JsonEncoder ?: throw SerializationException("Reminder supports JSON only")
        val element = when (value) {
            is Reminder.MinutesBefore -> buildJsonObject { put(MINUTES_BEFORE, value.minutes) }
            is Reminder.DaysBefore -> buildJsonObject {
                put(DAYS_BEFORE, value.days)
                put(AT, value.at.toString())
            }
        }
        json.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): Reminder {
        val json = decoder as? JsonDecoder ?: throw SerializationException("Reminder supports JSON only")
        val element = json.decodeJsonElement().jsonObject
        val minutes = (element[MINUTES_BEFORE] as? JsonPrimitive)?.intOrNull
        val days = (element[DAYS_BEFORE] as? JsonPrimitive)?.intOrNull
        val at = (element[AT] as? JsonPrimitive)?.contentOrNull
        return when {
            minutes != null -> Reminder.MinutesBefore(minutes)
            days != null && at != null -> Reminder.DaysBefore(days, LocalTime.parse(at))
            else -> throw SerializationException("unknown reminder")
        }
    }
}
