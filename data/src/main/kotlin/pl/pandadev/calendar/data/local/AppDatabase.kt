package pl.pandadev.calendar.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The phone's local copy of all family data, in app-private storage (SEC-STO-1). Every schema
 * change needs a migration and a migration test; destructive migration is forbidden
 * (doc/coding-rules.md, Build and release).
 */
@Database(
    entities = [
        EntityRow::class,
        OutboxRow::class,
        LocalValueRow::class,
        ReminderSetRow::class,
        PreparedBundleRow::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // 2: prepared_bundle table for sync.
        AutoMigration(from = 1, to = 2),
    ],
)
internal abstract class AppDatabase : RoomDatabase() {
    abstract fun entities(): EntityDao

    abstract fun outbox(): OutboxDao

    abstract fun localValues(): LocalValueDao

    abstract fun reminders(): ReminderDao

    abstract fun preparedBundles(): PreparedBundleDao

    companion object {
        const val FILE_NAME = "famcal.db"

        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, FILE_NAME).build()

        /** For tests. */
        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }
}
