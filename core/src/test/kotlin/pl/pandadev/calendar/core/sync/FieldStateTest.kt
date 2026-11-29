package pl.pandadev.calendar.core.sync

import java.time.Instant
import kotlin.random.Random
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.Samples
import pl.pandadev.calendar.core.model.Samples.DEVICE_A
import pl.pandadev.calendar.core.model.Samples.DEVICE_B
import pl.pandadev.calendar.core.time.Hlc

class FieldStateTest {
    private val id = Samples.swimming.id

    private fun op(wall: Long, device: String, vararg set: Pair<String, JsonElement>) =
        Op(Hlc(wall, 0, device), EntityType.EVENT, id, JsonObject(mapOf(*set)))

    private fun text(value: String) = JsonPrimitive(value)

    private val created: FieldState =
        FieldState.EMPTY.apply(
            Op(
                Hlc(1, 0, DEVICE_A),
                EntityType.EVENT,
                id,
                FieldState.creationSet(EntityCodec.fieldsOf(Samples.swimming), Samples.CREATED, DEVICE_A),
            ),
        )

    @Test
    fun creationSetStampsAndLeavesOutDeleted() {
        val set = FieldState.creationSet(
            EntityCodec.fieldsOf(Samples.swimming.copy(createdBy = "")),
            Instant.parse("2026-12-01T08:00:00Z"),
            DEVICE_B,
        )
        assertFalse(FieldState.DELETED in set)
        assertEquals(text("2026-12-01T08:00:00Z"), set[FieldState.CREATED_AT])
        assertEquals(text(DEVICE_B), set[FieldState.CREATED_BY])
        assertFalse(created.deleted)
        assertEquals(Samples.swimming, EntityCodec.decode(EntityKind.EVENT, id, created.fields))
    }

    @Test
    fun newerFieldWinsAndOlderIsIgnored() {
        val state = created
            .apply(op(10, DEVICE_A, "title" to text("Swimming (pool B)")))
            .apply(op(5, DEVICE_B, "title" to text("Swim"), "location" to text("Pool B")))
        assertEquals(text("Swimming (pool B)"), state.fields["title"])
        assertEquals(text("Pool B"), state.fields["location"])
        assertEquals(Hlc(10, 0, DEVICE_A), state.versions["title"])
        assertEquals(Hlc(5, 0, DEVICE_B), state.versions["location"])
    }

    @Test
    fun applyingTwiceChangesNothing() {
        val edit = op(10, DEVICE_B, "notes" to text("Bring goggles"))
        val once = created.apply(edit)
        assertSame(once, once.apply(edit))
    }

    @Test
    fun clearedFieldBecomesNull() {
        val state = created.apply(op(10, DEVICE_B, "location" to JsonNull))
        assertEquals(null, EntityCodec.decode(EntityKind.EVENT, id, state.fields).location)
    }

    @Test
    fun deleteStaysAgainstConcurrentEdit() {
        val delete = Op(Hlc(10, 0, DEVICE_A), EntityType.EVENT, id, FieldState.DELETE_SET)
        val edit = op(11, DEVICE_B, "notes" to text("Edited after the delete"))
        assertTrue(created.apply(delete).apply(edit).deleted)
        assertTrue(created.apply(edit).apply(delete).deleted)
    }

    @Test
    fun opsCannotChangeTheId() {
        val state = created.apply(op(10, DEVICE_B, "id" to text("other")))
        assertSame(created, state)
    }

    @Test
    fun unknownKeysAreKept() {
        val state = created.apply(op(10, DEVICE_B, "color" to JsonPrimitive(3)))
        assertEquals(JsonPrimitive(3), state.fields["color"])
        assertEquals(Samples.swimming, EntityCodec.decode(EntityKind.EVENT, id, state.fields))
    }

    @Test
    fun changesToListsOnlyChangedEditableFields() {
        val edited = Samples.swimming.copy(title = "Swimming", deleted = true, createdBy = DEVICE_B)
        val set = created.changesTo(EntityCodec.fieldsOf(edited))
        assertEquals(JsonObject(mapOf("title" to text("Swimming"))), set)
        assertTrue(created.changesTo(EntityCodec.fieldsOf(Samples.swimming)).isEmpty())
    }

    @Test
    fun anyOrderGivesTheSameState() {
        val keys = listOf("title", "location", "notes", "when", "deleted")
        val devices = listOf(DEVICE_A, DEVICE_B, "CCCCCCCCCCCCCCCCCCCCCCCCCC")
        repeat(200) { round ->
            val random = Random(round)
            val ops = List(30) { n ->
                val set = keys.shuffled(random).take(random.nextInt(1, 4)).associateWith { key ->
                    if (key == "deleted") JsonPrimitive(random.nextBoolean()) else JsonPrimitive("$key-$n")
                }
                val hlc = Hlc(random.nextLong(1, 20), random.nextInt(0, 3), devices[n % devices.size])
                Op(hlc, EntityType.EVENT, id, JsonObject(set))
            }.distinctBy { it.hlc }
            val expected = ops.fold(FieldState.EMPTY, FieldState::apply)
            repeat(5) {
                val replayed = (ops + ops.take(random.nextInt(ops.size))).shuffled(random)
                assertEquals("round $round", expected, replayed.fold(FieldState.EMPTY, FieldState::apply))
            }
        }
    }
}
