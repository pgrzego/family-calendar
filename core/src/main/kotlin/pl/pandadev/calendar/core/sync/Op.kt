package pl.pandadev.calendar.core.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.time.Hlc
import pl.pandadev.calendar.core.time.HlcSerializer

/**
 * One change to one entity (doc/sync.md, Bundle content): any number of fields or field groups,
 * all with the same [hlc]. A new entity is an op that sets all its fields.
 */
@Serializable
public data class Op(
    @Serializable(with = HlcSerializer::class) val hlc: Hlc,
    val type: EntityType,
    val id: String,
    val set: JsonObject,
)
