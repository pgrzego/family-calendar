package pl.pandadev.calendar.data.local

import android.content.Context
import androidx.room.withTransaction
import java.security.SecureRandom
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import pl.pandadev.calendar.core.model.Attachment
import pl.pandadev.calendar.core.model.DeviceIds
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.Problem
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.core.model.ReminderSerializer
import pl.pandadev.calendar.core.model.SyncedEntity
import pl.pandadev.calendar.core.model.TimeRange
import pl.pandadev.calendar.core.model.Validation
import pl.pandadev.calendar.core.model.indexRange
import pl.pandadev.calendar.core.model.type
import pl.pandadev.calendar.core.sync.EntityCodec
import pl.pandadev.calendar.core.sync.FieldState
import pl.pandadev.calendar.core.sync.Op
import pl.pandadev.calendar.core.time.Hlc
import pl.pandadev.calendar.core.time.HlcClock

/**
 * The phone's copy of the family data (doc/data-model.md, Local storage).
 *
 * Every local edit stores the merged entity and queues its op in one transaction
 * (doc/sync.md, Push). Writes are serialised by a mutex, so HLCs and outbox order always agree.
 */
class LocalStore internal constructor(
    private val db: AppDatabase,
    private val clock: Clock,
    /** Returns that many bytes from `SecureRandom`; injected for tests. */
    private val randomBytes: (Int) -> ByteArray,
) {
    private class Identity(val deviceId: String, val hlc: HlcClock)

    private val writeMutex = Mutex()

    /** Guarded by [writeMutex]. */
    private var cachedIdentity: Identity? = null

    private val remindersSerializer = ListSerializer(ReminderSerializer)

    /** This phone's `deviceId`, created on first use and never changed afterwards. */
    suspend fun deviceId(): String = writeMutex.withLock { identityLocked().deviceId }

    /**
     * Creates or edits [entity]. Only changed fields go into the op. A new entity gets
     * `createdAt` and `createdBy` from this phone; `deleted` is changed only by [delete].
     */
    suspend fun save(entity: SyncedEntity): SaveResult = saveAll(listOf(entity))

    /**
     * Saves several entities and deletes events in one transaction, for example everything created
     * on first launch, or a split repeating event. Nothing is stored if any entity is invalid.
     * [myMemberId], if given, records in the same transaction which member uses this phone.
     */
    suspend fun saveAll(
        entities: List<SyncedEntity>,
        myMemberId: String? = null,
        deleteEventIds: List<String> = emptyList(),
    ): SaveResult {
        val problems = entities.flatMap { Validation.problems(it) }.distinct()
        if (problems.isNotEmpty()) return SaveResult.Invalid(problems)
        return writeMutex.withLock {
            val identity = identityLocked()
            db.withTransaction {
                val results = entities.map { saveLocked(identity, it) } +
                    deleteEventIds.map { deleteLocked(identity, EntityType.EVENT, it) }
                if (myMemberId != null) db.localValues().put(LocalValueRow(KEY_MY_MEMBER, myMemberId))
                when {
                    SaveResult.Deleted in results -> SaveResult.Deleted
                    SaveResult.Saved in results -> SaveResult.Saved
                    else -> SaveResult.Unchanged
                }
            }
        }
    }

    /** The member who uses this phone, shown as "Me"; null before family setup. */
    fun observeMyMemberId(): Flow<String?> = db.localValues().observe(KEY_MY_MEMBER)

    /**
     * Marks an entity as deleted. It stays in the DB so the deletion reaches the other phones.
     * Deleting an event also deletes its attachments (so their files can be cleaned up), the
     * changed single occurrences of a repeating event, and this phone's reminders for them.
     */
    suspend fun delete(type: EntityType, id: String): SaveResult = writeMutex.withLock {
        val identity = identityLocked()
        db.withTransaction { deleteLocked(identity, type, id) }
    }

    /** The changed single occurrences (overrides) of a repeating event that aren't deleted. */
    suspend fun overrides(seriesId: String): List<Event> =
        db.entities().liveChildren(EntityType.EVENT, seriesId).mapNotNull { decode(EntityKind.EVENT, it) }

    /** The entity, deleted or not; null if it doesn't exist here or is incomplete. */
    suspend fun <T : SyncedEntity> get(kind: EntityKind<T>, id: String): T? =
        db.entities().find(kind.type, id)?.let { decode(kind, it) }

    /** All entities of a kind that aren't deleted, updated on every change. */
    fun <T : SyncedEntity> observeAll(kind: EntityKind<T>): Flow<List<T>> =
        db.entities().observeVisible(kind.type).map { rows -> rows.mapNotNull { decode(kind, it) } }

    /**
     * Events that may have an occurrence in [range]: single events near it and every series
     * that starts before its end. Callers expand series and check exact overlap in the phone's
     * zone (`toRange`).
     */
    fun observeEvents(range: TimeRange): Flow<List<Event>> =
        db.entities()
            .observeVisibleInRange(EntityType.EVENT, range.start.toEpochMilli(), range.end.toEpochMilli())
            .map { rows -> rows.mapNotNull { decode(EntityKind.EVENT, it) } }

    fun observeAttachments(eventId: String): Flow<List<Attachment>> =
        db.entities()
            .observeVisibleChildren(EntityType.ATTACHMENT, eventId)
            .map { rows -> rows.mapNotNull { decode(EntityKind.ATTACHMENT, it) } }

    /** This phone's reminders for [eventId], or null if not set here (the defaults apply). */
    suspend fun reminders(eventId: String): List<Reminder>? =
        db.reminders().find(eventId)?.let { EntityCodec.json.decodeFromString(remindersSerializer, it.reminders) }

    /** Sets this phone's reminders for [event]. Local only: no op is created. */
    suspend fun setReminders(event: Event, reminders: List<Reminder>): SaveResult {
        val problems: List<Problem> = Validation.problems(reminders, event.time)
        if (problems.isNotEmpty()) return SaveResult.Invalid(problems)
        db.reminders().upsert(ReminderSetRow(event.id, EntityCodec.json.encodeToString(remindersSerializer, reminders)))
        return SaveResult.Saved
    }

    /**
     * Merges ops from another phone (or a snapshot) with the per-field rules. Returns how many
     * entities changed. Used by the sync worker.
     */
    internal suspend fun applyRemote(ops: List<Op>): Int = writeMutex.withLock {
        val identity = identityLocked()
        db.withTransaction {
            var changed = 0
            for (op in ops) {
                identity.hlc.receive(op.hlc)
                val current = loadState(op.type, op.id)
                val next = current.apply(op)
                if (next !== current) {
                    db.entities().upsert(rowOf(op.type, op.id, next))
                    changed++
                }
            }
            identity.hlc.latest?.let { storeClock(it) }
            changed
        }
    }

    /** Local ops not yet packed into a bundle, oldest first. */
    internal suspend fun pendingOps(): List<Op> = db.outbox().all().map { EntityCodec.decodeOp(it.op) }

    private suspend fun identityLocked(): Identity {
        cachedIdentity?.let { return it }
        val values = db.localValues()
        val deviceId = values.get(KEY_DEVICE_ID)
            ?: DeviceIds.fromRandomBytes(randomBytes(DeviceIds.RANDOM_BYTES)).also {
                values.put(LocalValueRow(KEY_DEVICE_ID, it))
            }
        val last = values.get(KEY_HLC_LAST)?.let { Hlc.parse(it) }
        return Identity(deviceId, HlcClock(deviceId, clock, last)).also { cachedIdentity = it }
    }

    /** Must run inside a transaction. */
    private suspend fun saveLocked(identity: Identity, entity: SyncedEntity): SaveResult {
        val current = loadState(entity.type, entity.id)
        val updated = EntityCodec.fieldsOf(entity)
        val set = when {
            current.isEmpty -> FieldState.creationSet(updated, now(), identity.deviceId)
            current.deleted -> return SaveResult.Deleted
            else -> current.changesTo(updated)
        }
        if (set.isEmpty()) return SaveResult.Unchanged
        writeLocalOp(current, Op(identity.hlc.now(), entity.type, entity.id, set))
        return SaveResult.Saved
    }

    /** Must run inside a transaction. */
    private suspend fun deleteLocked(identity: Identity, type: EntityType, id: String): SaveResult {
        val current = loadState(type, id)
        if (current.isEmpty) return SaveResult.NotFound
        if (current.deleted) return SaveResult.Unchanged
        writeLocalOp(current, Op(identity.hlc.now(), type, id, FieldState.DELETE_SET))
        if (type == EntityType.EVENT) {
            for (row in db.entities().liveChildren(EntityType.ATTACHMENT, id)) {
                writeLocalOp(stateOf(row), Op(identity.hlc.now(), row.type, row.id, FieldState.DELETE_SET))
            }
            for (row in db.entities().liveChildren(EntityType.EVENT, id)) {
                deleteLocked(identity, EntityType.EVENT, row.id)
            }
            db.reminders().delete(id)
        }
        return SaveResult.Saved
    }

    /** Must run inside a transaction. */
    private suspend fun writeLocalOp(current: FieldState, op: Op) {
        db.entities().upsert(rowOf(op.type, op.id, current.apply(op)))
        db.outbox().insert(OutboxRow(op = EntityCodec.encodeOp(op)))
        storeClock(op.hlc)
    }

    private suspend fun storeClock(latest: Hlc) {
        db.localValues().put(LocalValueRow(KEY_HLC_LAST, latest.encode()))
    }

    private suspend fun loadState(type: EntityType, id: String): FieldState =
        db.entities().find(type, id)?.let(::stateOf) ?: FieldState.EMPTY

    private fun stateOf(row: EntityRow): FieldState =
        FieldState(EntityCodec.decodeFields(row.fields), EntityCodec.decodeVersions(row.versions))

    private fun <T : SyncedEntity> decode(kind: EntityKind<T>, row: EntityRow): T? =
        EntityCodec.decodeOrNull(kind, row.id, EntityCodec.decodeFields(row.fields))

    private fun rowOf(type: EntityType, id: String, state: FieldState): EntityRow {
        val entity = EntityCodec.decodeOrNull(EntityKind.of(type), id, state.fields)
        val event = entity as? Event
        val range = event?.let { indexMillis(it) }
        return EntityRow(
            type = type,
            id = id,
            fields = EntityCodec.encodeFields(state.fields),
            versions = EntityCodec.encodeVersions(state.versions),
            deleted = state.deleted,
            decodable = entity != null && (event == null || range != null),
            parentId = (entity as? Attachment)?.eventId ?: event?.seriesId,
            rangeStart = range?.first,
            rangeEnd = range?.second,
            recurring = event?.recurrence != null,
        )
    }

    /** Null for dates too far out to fit in epoch millis (only possible with broken data). */
    private fun indexMillis(event: Event): Pair<Long, Long>? =
        try {
            val range = event.time.indexRange()
            range.start.toEpochMilli() to range.end.toEpochMilli()
        } catch (e: ArithmeticException) {
            null
        }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    companion object {
        private const val KEY_DEVICE_ID = "device.id"
        private const val KEY_HLC_LAST = "hlc.last"
        private const val KEY_MY_MEMBER = "member.me"

        fun create(context: Context, clock: Clock): LocalStore {
            val random = SecureRandom()
            return LocalStore(AppDatabase.open(context), clock) { size -> ByteArray(size).also(random::nextBytes) }
        }
    }
}
