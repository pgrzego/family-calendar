package pl.pandadev.calendar.core.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** When an event happens: the `when` field group (doc/data-model.md, Event). */
@Serializable(with = EventTimeSerializer::class)
public sealed interface EventTime {
    /** Local date-times in the event's own time zone, so 17:30 stays 17:30 across DST changes. */
    public data class Timed(val start: LocalDateTime, val end: LocalDateTime, val zone: ZoneId) : EventTime

    /** Whole days. [endDate] is exclusive, as in iCalendar. */
    public data class AllDay(val startDate: LocalDate, val endDate: LocalDate) : EventTime
}

/** Wire form, flat as in doc/sync.md: `{"allDay": false, "start": …, "end": …, "timeZone": …}`. */
@Serializable
private data class EventTimeWire(
    val allDay: Boolean,
    val start: String,
    val end: String,
    val timeZone: String? = null,
)

public object EventTimeSerializer : KSerializer<EventTime> {
    override val descriptor: SerialDescriptor = EventTimeWire.serializer().descriptor

    override fun serialize(encoder: Encoder, value: EventTime) {
        val wire = when (value) {
            is EventTime.Timed -> EventTimeWire(false, value.start.toString(), value.end.toString(), value.zone.id)
            is EventTime.AllDay -> EventTimeWire(true, value.startDate.toString(), value.endDate.toString())
        }
        encoder.encodeSerializableValue(EventTimeWire.serializer(), wire)
    }

    override fun deserialize(decoder: Decoder): EventTime {
        val wire = decoder.decodeSerializableValue(EventTimeWire.serializer())
        return if (wire.allDay) {
            EventTime.AllDay(LocalDate.parse(wire.start), LocalDate.parse(wire.end))
        } else {
            val zone = requireNotNull(wire.timeZone) { "timed event without time zone" }
            EventTime.Timed(LocalDateTime.parse(wire.start), LocalDateTime.parse(wire.end), ZoneId.of(zone))
        }
    }
}
