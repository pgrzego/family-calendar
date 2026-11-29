package pl.pandadev.calendar.core.time

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Writes an [Hlc] as its fixed-width text form (doc/sync.md). */
public object HlcSerializer : KSerializer<Hlc> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("pl.pandadev.calendar.Hlc", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Hlc): Unit = encoder.encodeString(value.encode())

    override fun deserialize(decoder: Decoder): Hlc = Hlc.parse(decoder.decodeString())
}
