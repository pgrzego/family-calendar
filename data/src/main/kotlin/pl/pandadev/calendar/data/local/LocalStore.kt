package pl.pandadev.calendar.data.local

import android.content.Context
import androidx.room.withTransaction
import java.security.SecureRandom
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import pl.pandadev.calendar.core.model.Attachment
import pl.pandadev.calendar.core.model.ChecklistItem
import pl.pandadev.calendar.core.model.DeviceIds
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.Problem
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.core.model.ReminderDefaults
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

    /**
     * Deletes several entities of one kind in one transaction, for example a list's ticked items.
     * Deleting a list also deletes its items.
     */
    suspend fun deleteAll(type: EntityType, ids: List<String>): SaveResult = writeMutex.withLock {
        val identity = identityLocked()
        db.withTransaction {
            val results = ids.map { deleteLocked(identity, type, it) }
            if (SaveResult.Saved in results) SaveResult.Saved else SaveResult.Unchanged
        }
    }

    /** The changed single occurrences (overrides) of a repeating event that aren't deleted. */
    suspend fun overrides(seriesId: String): List<Event> =
        db.entities().liveChildren(EntityType.EVENT, seriesId).mapNotNull { decode(EntityKind.EVENT, it) }

    /** The entity, deleted or not; null if it doesn't exist here or is incomplete. */
    suspend fun <T : SyncedEntity> get(kind: EntityKind<T>, id: String): T? =
        db.entities().find(kind.type, id)?.let { decode(kind, it) }

    /** Emits now and after every change to the family data, made here or arriving from another phone. */
    fun observeDataChanges(): Flow<Unit> = db.entities().observeWrites().map { }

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

    /** The items of a list that aren't deleted, in no particular order. */
    fun observeListItems(listId: String): Flow<List<ChecklistItem>> =
        db.entities()
            .observeVisibleChildren(EntityType.LIST_ITEM, listId)
            .map { rows -> rows.mapNotNull { decode(EntityKind.LIST_ITEM, it) } }

    fun observeAttachments(eventId: String): Flow<List<Attachment>> =
        db.entities()
            .observeVisibleChildren(EntityType.ATTACHMENT, eventId)
            .map { rows -> rows.mapNotNull { decode(EntityKind.ATTACHMENT, it) } }

    /** This phone's reminders for [eventId], or null if not set here (the defaults apply). */
    suspend fun reminders(eventId: String): List<Reminder>? =
        db.reminders().find(eventId)?.let { row -> decodeOrNull { decodeReminders(row.reminders) } }

    /** Sets this phone's reminders for [event]. Local only: no op is created. */
    suspend fun setReminders(event: Event, reminders: List<Reminder>): SaveResult {
        val problems: List<Problem> = Validation.problems(reminders, event.time)
        if (problems.isNotEmpty()) return SaveResult.Invalid(problems)
        db.reminders().upsert(ReminderSetRow(event.id, EntityCodec.json.encodeToString(remindersSerializer, reminders)))
        return SaveResult.Saved
    }

    /** Removes this phone's own reminders for [eventId], so the defaults apply to it again. */
    suspend fun clearReminders(eventId: String) {
        db.reminders().delete(eventId)
    }

    /** This phone's reminder sets by event id, updated on every change. Unreadable sets are left out. */
    fun observeReminderSets(): Flow<Map<String, List<Reminder>>> =
        db.reminders().observeAll().map { rows ->
            rows.mapNotNull { row ->
                decodeOrNull { decodeReminders(row.reminders) }?.let { row.eventId to it }
            }.toMap()
        }

    /**
     * This phone's default reminders (doc/data-model.md, Local-only data). Until they are changed
     * here: [ReminderDefaults.initial] for the member who uses this phone.
     */
    fun observeReminderDefaults(): Flow<ReminderDefaults> =
        combine(db.localValues().observe(KEY_REMINDER_DEFAULTS), observeMyMemberId()) { text, me ->
            text?.let { decodeOrNull { EntityCodec.json.decodeFromString(ReminderDefaults.serializer(), it) } }
                ?: ReminderDefaults.initial(me)
        }

    suspend fun setReminderDefaults(defaults: ReminderDefaults) {
        val text = EntityCodec.json.encodeToString(ReminderDefaults.serializer(), defaults)
        db.localValues().put(LocalValueRow(KEY_REMINDER_DEFAULTS, text))
    }

    /** Until when this phone has shown reminders; null before reminders were first checked. */
    suspend fun remindersShownUntil(): Instant? =
        db.localValues().get(KEY_REMINDERS_SHOWN_UNTIL)?.let { decodeOrNull { Instant.parse(it) } }

    suspend fun setRemindersShownUntil(time: Instant) {
        db.localValues().put(LocalValueRow(KEY_REMINDERS_SHOWN_UNTIL, time.toString()))
    }

    /** Whether this phone has already asked to allow notifications; it asks once (SEC-PLT-7). */
    suspend fun notificationsAsked(): Boolean = db.localValues().get(KEY_NOTIFICATIONS_ASKED) != null

    suspend fun setNotificationsAsked() {
        db.localValues().put(LocalValueRow(KEY_NOTIFICATIONS_ASKED, "true"))
    }

    private fun decodeReminders(text: String): List<Reminder> =
        EntityCodec.json.decodeFromString(remindersSerializer, text)

    /**
     * Reminder values are written only by this app; one it can't read (from another version)
     * counts as unset. [SerializationException] is an [IllegalArgumentException].
     */
    private inline fun <T> decodeOrNull(decode: () -> T): T? =
        try {
            decode()
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: DateTimeException) {
            null
        }

    /**
     * Merges ops from another phone (or a snapshot) with the per-field rules. Returns how many
     * entities changed. Used by the sync worker.
     */
    internal suspend fun applyRemote(ops: List<Op>): Int = writeMutex.withLock {
        val identity = identityLocked()
        db.withTransaction { applyLocked(identity, ops) }
    }

    /**
     * Applies one bundle from another device and records it as applied, in one transaction
     * (doc/sync.md, Pull). Returns how many entities changed.
     */
    internal suspend fun applyBundle(deviceId: String, seq: Long, ops: List<Op>): Int = writeMutex.withLock {
        val identity = identityLocked()
        db.withTransaction {
            val changed = applyLocked(identity, ops)
            db.localValues().put(LocalValueRow(appliedKey(deviceId), seq.toString()))
            changed
        }
    }

    /** Local ops not yet packed into a bundle, oldest first. */
    internal suspend fun pendingOps(): List<Op> = db.outbox().all().map { EntityCodec.decodeOp(it.op) }

    /** How many local changes wait to be uploaded. */
    fun observePendingCount(): Flow<Int> = db.outbox().observeCount()

    /**
     * The bundle to upload next. An earlier prepared bundle is returned unchanged; otherwise up to
     * [maxOps] outbox ops get the next `seq`, are sealed by [seal] and moved out of the outbox, in
     * one transaction (doc/sync.md, Push). [seal] returns null when the result is too large; it is
     * then called again with half as many ops. Null when there is nothing to upload.
     */
    internal suspend fun prepareBundle(maxOps: Int, seal: (seq: Long, ops: List<Op>) -> ByteArray?): PreparedBundle? =
        writeMutex.withLock {
            db.withTransaction {
                db.preparedBundles().first()?.let { return@withTransaction PreparedBundle(it.seq, it.bytes) }
                val rows = db.outbox().first(maxOps)
                if (rows.isEmpty()) return@withTransaction null
                val seq = (db.localValues().get(KEY_LAST_SEQ)?.toLongOrNull() ?: 0L) + 1
                var count = rows.size
                var bytes = seal(seq, rows.map { EntityCodec.decodeOp(it.op) })
                while (bytes == null && count > 1) {
                    count /= 2
                    bytes = seal(seq, rows.take(count).map { EntityCodec.decodeOp(it.op) })
                }
                checkNotNull(bytes) { "a single op exceeds the bundle size limit" }
                db.preparedBundles().insert(PreparedBundleRow(seq, bytes))
                db.outbox().deleteUpTo(rows[count - 1].position)
                PreparedBundle(seq, bytes)
            }
        }

    /** The prepared bundle [seq] is in the mailbox. */
    internal suspend fun markUploaded(seq: Long): Unit = writeMutex.withLock {
        db.withTransaction {
            db.preparedBundles().delete(seq)
            db.localValues().put(LocalValueRow(KEY_LAST_SEQ, seq.toString()))
        }
    }

    /** The last bundle `seq` this phone uploaded; 0 before the first. */
    internal suspend fun lastUploadedSeq(): Long = db.localValues().get(KEY_LAST_SEQ)?.toLongOrNull() ?: 0L

    /** The last applied bundle `seq` of every other device. */
    internal suspend fun appliedSeqs(): Map<String, Long> =
        db.localValues().withPrefix(APPLIED_PREFIX).mapNotNull { row ->
            row.content.toLongOrNull()?.let { row.name.removePrefix(APPLIED_PREFIX) to it }
        }.toMap()

    internal suspend fun localValue(name: String): String? = db.localValues().get(name)

    internal fun observeLocalValue(name: String): Flow<String?> = db.localValues().observe(name)

    /** Stores several local values in one transaction. Never secrets (SEC-STO-2). */
    internal suspend fun setLocalValues(values: Map<String, String>): Unit = writeMutex.withLock {
        db.withTransaction {
            for ((name, content) in values) db.localValues().put(LocalValueRow(name, content))
        }
    }

    /** Must run inside a transaction. */
    private suspend fun applyLocked(identity: Identity, ops: List<Op>): Int {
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
        return changed
    }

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
        if (type == EntityType.LIST) {
            for (row in db.entities().liveChildren(EntityType.LIST_ITEM, id)) {
                writeLocalOp(stateOf(row), Op(identity.hlc.now(), row.type, row.id, FieldState.DELETE_SET))
            }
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
            parentId = when (entity) {
                is Attachment -> entity.eventId
                is ChecklistItem -> entity.listId
                is Event -> entity.seriesId
                else -> null
            },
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
        private const val KEY_LAST_SEQ = "sync.lastSeq"
        private const val APPLIED_PREFIX = "sync.applied."
        private const val KEY_REMINDER_DEFAULTS = "reminders.defaults"
        private const val KEY_REMINDERS_SHOWN_UNTIL = "reminders.shownUntil"
        private const val KEY_NOTIFICATIONS_ASKED = "notifications.asked"

        internal fun appliedKey(deviceId: String): String = APPLIED_PREFIX + deviceId

        fun create(context: Context, clock: Clock): LocalStore {
            val random = SecureRandom()
            return LocalStore(AppDatabase.open(context), clock) { size -> ByteArray(size).also(random::nextBytes) }
        }
    }
}
