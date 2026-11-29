@file:UseSerializers(InstantSerializer::class)

package pl.pandadev.calendar.core.model

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * A file attached to an event (doc/data-model.md, Attachment). The bytes live in the blob named
 * after [contentId]; this entity only describes them.
 */
@Serializable
public data class Attachment(
    override val id: String,
    val eventId: String,
    /** As shown to the user. Never used to build a path. */
    val fileName: String,
    val mimeType: String,
    /** Plaintext size. */
    val sizeBytes: Long,
    /** Hex HMAC-SHA256 of the content (doc/security.md, Keys). */
    val contentId: String,
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity
