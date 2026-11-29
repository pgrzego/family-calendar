@file:UseSerializers(InstantSerializer::class)

package pl.pandadev.calendar.core.model

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

@Serializable
public enum class CalendarKind { FAMILY, ICS_SUBSCRIPTION }

@Serializable
public data class Calendar(
    override val id: String,
    val name: String,
    val kind: CalendarKind,
    val colorSlot: Int? = null,
    /** v2 subscriptions only. */
    val sourceUrl: String? = null,
    /** v2: the device that refreshes the subscription. */
    val ownerDeviceId: String? = null,
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity
