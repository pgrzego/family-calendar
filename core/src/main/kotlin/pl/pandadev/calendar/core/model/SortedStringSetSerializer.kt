package pl.pandadev.calendar.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Writes a set as a sorted JSON array, so equal sets always encode to equal JSON and an
 * unchanged set never shows up as a change in an op.
 */
public object SortedStringSetSerializer : KSerializer<Set<String>> {
    private val delegate = ListSerializer(String.serializer())

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: Set<String>): Unit =
        encoder.encodeSerializableValue(delegate, value.sorted())

    override fun deserialize(decoder: Decoder): Set<String> = decoder.decodeSerializableValue(delegate).toSet()
}
