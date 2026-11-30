package pl.pandadev.calendar.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pl.pandadev.calendar.core.model.EntityType

@Dao
internal interface EntityDao {
    @Query("SELECT * FROM synced_entity WHERE type = :type AND id = :id")
    suspend fun find(type: EntityType, id: String): EntityRow?

    @Upsert
    suspend fun upsert(row: EntityRow)

    @Query("SELECT * FROM synced_entity WHERE type = :type AND parent_id = :parentId AND deleted = 0")
    suspend fun liveChildren(type: EntityType, parentId: String): List<EntityRow>

    @Query("SELECT * FROM synced_entity WHERE type = :type AND deleted = 0 AND decodable = 1")
    fun observeVisible(type: EntityType): Flow<List<EntityRow>>

    /** Room runs this again after every write to the table, so it emits on every change. */
    @Query("SELECT COUNT(*) FROM synced_entity")
    fun observeWrites(): Flow<Int>

    @Query(
        "SELECT * FROM synced_entity WHERE type = :type AND deleted = 0 AND decodable = 1 " +
            "AND range_start < :toMillis AND (recurring = 1 OR range_end > :fromMillis)",
    )
    fun observeVisibleInRange(type: EntityType, fromMillis: Long, toMillis: Long): Flow<List<EntityRow>>

    @Query("SELECT * FROM synced_entity WHERE type = :type AND parent_id = :parentId AND deleted = 0 AND decodable = 1")
    fun observeVisibleChildren(type: EntityType, parentId: String): Flow<List<EntityRow>>
}

@Dao
internal interface OutboxDao {
    @Insert
    suspend fun insert(row: OutboxRow)

    @Query("SELECT * FROM outbox ORDER BY position")
    suspend fun all(): List<OutboxRow>

    @Query("SELECT * FROM outbox ORDER BY position LIMIT :limit")
    suspend fun first(limit: Int): List<OutboxRow>

    @Query("DELETE FROM outbox WHERE position <= :position")
    suspend fun deleteUpTo(position: Long)

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeCount(): Flow<Int>
}

@Dao
internal interface PreparedBundleDao {
    @Query("SELECT * FROM prepared_bundle ORDER BY seq LIMIT 1")
    suspend fun first(): PreparedBundleRow?

    @Insert
    suspend fun insert(row: PreparedBundleRow)

    @Query("DELETE FROM prepared_bundle WHERE seq = :seq")
    suspend fun delete(seq: Long)
}

@Dao
internal interface LocalValueDao {
    @Query("SELECT content FROM local_value WHERE name = :name")
    suspend fun get(name: String): String?

    @Query("SELECT content FROM local_value WHERE name = :name")
    fun observe(name: String): Flow<String?>

    @Query("SELECT * FROM local_value WHERE name LIKE :prefix || '%'")
    suspend fun withPrefix(prefix: String): List<LocalValueRow>

    @Upsert
    suspend fun put(row: LocalValueRow)
}

@Dao
internal interface ReminderDao {
    @Query("SELECT * FROM reminder_set WHERE event_id = :eventId")
    suspend fun find(eventId: String): ReminderSetRow?

    @Query("SELECT * FROM reminder_set")
    fun observeAll(): Flow<List<ReminderSetRow>>

    @Upsert
    suspend fun upsert(row: ReminderSetRow)

    @Query("DELETE FROM reminder_set WHERE event_id = :eventId")
    suspend fun delete(eventId: String)
}
