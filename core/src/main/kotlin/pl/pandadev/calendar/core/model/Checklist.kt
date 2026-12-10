@file:UseSerializers(InstantSerializer::class)

package pl.pandadev.calendar.core.model

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * A shared checklist for shopping, to-dos or packing (doc/data-model.md, List). Its op type is
 * `list`; the class has another name so it doesn't clash with Kotlin's `List`.
 */
@Serializable
public data class Checklist(
    override val id: String,
    val name: String,
    /** Place among the lists: an [OrderKey]. */
    val position: String,
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity

/** One item of a [Checklist] (doc/data-model.md, List item); op type `listItem`. */
@Serializable
public data class ChecklistItem(
    override val id: String,
    val listId: String,
    /** One line. */
    val text: String,
    val checked: Boolean = false,
    /** Place in its list: an [OrderKey]. Ticking doesn't change it. */
    val position: String,
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity
