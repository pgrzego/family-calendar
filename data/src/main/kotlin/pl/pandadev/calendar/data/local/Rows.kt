package pl.pandadev.calendar.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import pl.pandadev.calendar.core.model.EntityType

/**
 * One synced entity in its merged form (doc/data-model.md, Local storage). [fields] and
 * [versions] are the source of truth; the other columns are derived from them on every write,
 * only for querying.
 */
@Entity(
    tableName = "synced_entity",
    primaryKeys = ["type", "id"],
    indices = [Index(value = ["type", "parent_id"]), Index(value = ["type", "range_start"])],
)
internal data class EntityRow(
    val type: EntityType,
    val id: String,
    /** `FieldState.fields` as JSON. */
    val fields: String,
    /** `FieldState.versions` as JSON: field name to HLC text. */
    val versions: String,
    val deleted: Boolean,
    /** False while the fields don't form a valid entity (for example an edit that arrived before the create). */
    val decodable: Boolean,
    /** The event of an attachment, or the series of a changed single occurrence; otherwise null. */
    @ColumnInfo(name = "parent_id") val parentId: String?,
    /** Events only: a span in epoch millis that contains the first occurrence in every time zone. */
    @ColumnInfo(name = "range_start") val rangeStart: Long?,
    @ColumnInfo(name = "range_end") val rangeEnd: Long?,
    /** Events only: true for a series, whose later occurrences lie beyond [rangeEnd]. */
    val recurring: Boolean,
)

/** A local op waiting to be packed into a bundle (doc/sync.md, Push). */
@Entity(tableName = "outbox")
internal data class OutboxRow(
    @PrimaryKey(autoGenerate = true) val position: Long = 0,
    /** The op as JSON. */
    val op: String,
)

/** Small local-only values: device identity, clock, sync cursors. Never secrets (SEC-STO-2). */
@Entity(tableName = "local_value")
internal data class LocalValueRow(
    @PrimaryKey val name: String,
    val content: String,
)

/**
 * The next bundle, sealed and numbered but not yet confirmed as uploaded. It is uploaded again
 * unchanged until that succeeds, so a `seq` always means the same bytes (doc/sync.md, Push).
 */
@Entity(tableName = "prepared_bundle")
internal class PreparedBundleRow(
    @PrimaryKey val seq: Long,
    val bytes: ByteArray,
)

/** This phone's reminders for one event. Local only, never synced or backed up. */
@Entity(tableName = "reminder_set")
internal data class ReminderSetRow(
    @PrimaryKey @ColumnInfo(name = "event_id") val eventId: String,
    /** JSON list of reminders, for example `[{"minutesBefore":120}]`. */
    val reminders: String,
)
