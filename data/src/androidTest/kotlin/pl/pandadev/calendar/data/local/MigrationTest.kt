package pl.pandadev.calendar.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every schema change keeps the phone's data (doc/coding-rules.md, Build and release). */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun version1To2KeepsDataAndAddsPreparedBundles() {
        helper.createDatabase(NAME, 1).apply {
            execSQL("INSERT INTO local_value (name, content) VALUES ('device.id', 'AAAAAAAAAAAAAAAAAAAAAAAAAA')")
            close()
        }
        val db = helper.runMigrationsAndValidate(NAME, 2, true)
        db.query("SELECT content FROM local_value WHERE name = 'device.id'").use { cursor ->
            cursor.moveToFirst()
            assertEquals("AAAAAAAAAAAAAAAAAAAAAAAAAA", cursor.getString(0))
        }
        db.query("SELECT COUNT(*) FROM prepared_bundle").use { cursor ->
            cursor.moveToFirst()
            assertEquals(0, cursor.getInt(0))
        }
        db.close()
    }

    private companion object {
        const val NAME = "migration-test.db"
    }
}
