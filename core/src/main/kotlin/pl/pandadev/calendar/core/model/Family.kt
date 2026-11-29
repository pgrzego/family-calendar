@file:UseSerializers(InstantSerializer::class)

package pl.pandadev.calendar.core.model

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** The single family row; [id] is the `familyId` (doc/data-model.md, Family). */
@Serializable
public data class Family(
    override val id: String,
    val name: String,
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity

@Serializable
public enum class MemberKind { ADULT, CHILD }

@Serializable
public data class Member(
    override val id: String,
    val name: String,
    val kind: MemberKind,
    /** Index into the member palette; the UI wraps it to the palette size. */
    val colorSlot: Int,
    val sortOrder: Int,
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity

/** A paired phone. [id] is its `deviceId`; [createdAt] is when it was paired. */
@Serializable
public data class Device(
    override val id: String,
    val memberId: String,
    val label: String,
    /** Access key ID (never the secret) of this phone's storage user. */
    val storageKeyId: String,
    val retired: Boolean = false,
    override val createdAt: Instant = Instant.EPOCH,
    override val createdBy: String = "",
    override val deleted: Boolean = false,
) : SyncedEntity
