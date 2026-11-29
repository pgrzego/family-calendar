package pl.pandadev.calendar.core.model

import java.time.LocalTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import pl.pandadev.calendar.core.sync.EntityCodec

class ReminderTest {
    private val serializer = ListSerializer(ReminderSerializer)

    @Test
    fun usesDocumentedFormat() {
        val reminders = listOf(Reminder.MinutesBefore(120), Reminder.DaysBefore(1, LocalTime.of(18, 0)))
        val text = EntityCodec.json.encodeToString(serializer, reminders)
        assertEquals("""[{"minutesBefore":120},{"daysBefore":1,"at":"18:00"}]""", text)
        assertEquals(reminders, EntityCodec.json.decodeFromString(serializer, text))
    }

    @Test
    fun rejectsUnknownShape() {
        assertThrows(SerializationException::class.java) {
            EntityCodec.json.decodeFromString(serializer, """[{"weeksBefore":1}]""")
        }
    }
}
