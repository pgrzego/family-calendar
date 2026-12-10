package pl.pandadev.calendar.core.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.Samples
import pl.pandadev.calendar.core.model.type
import pl.pandadev.calendar.core.time.Hlc

class EntityCodecTest {
    private fun parse(text: String): JsonObject = EntityCodec.json.parseToJsonElement(text).jsonObject

    @Test
    fun eventFieldsUseTheSyncFormat() {
        val fields = EntityCodec.fieldsOf(Samples.swimming)
        assertFalse("id" in fields)
        assertEquals(
            parse(
                """{"allDay":false,"start":"2026-12-03T17:30","end":"2026-12-03T18:30","timeZone":"Europe/Warsaw"}""",
            ),
            fields["when"],
        )
        val memberIds = listOf(Samples.adult.id, Samples.kid.id).sorted().joinToString(",") { "\"$it\"" }
        assertEquals(parse("""{"everyone":false,"memberIds":[$memberIds]}"""), fields["audience"])
        assertEquals(
            parse("""{"rrule":"FREQ=WEEKLY;BYDAY=TH","exDates":["2026-12-24T17:30"]}"""),
            fields["recurrence"],
        )
        assertEquals(JsonPrimitive("2026-11-29T10:00:00Z"), fields["createdAt"])
    }

    @Test
    fun allDayEventHasNoTimeZone() {
        val fields = EntityCodec.fieldsOf(Samples.nutcracker)
        assertEquals(
            parse("""{"allDay":true,"start":"2026-12-05","end":"2026-12-06","timeZone":null}"""),
            fields["when"],
        )
    }

    @Test
    fun everyEntityRoundTrips() {
        for (entity in Samples.all) {
            val kind = EntityKind.of(entity.type)
            assertEquals(entity, EntityCodec.decode(kind, entity.id, EntityCodec.fieldsOf(entity)))
        }
    }

    @Test
    fun unknownKeysAreIgnoredAndMissingOptionalFieldsDefault() {
        val fields = EntityCodec.fieldsOf(Samples.swimming)
        val newer = JsonObject(fields + ("color" to JsonPrimitive(3)))
        assertEquals(Samples.swimming, EntityCodec.decode(EntityKind.EVENT, Samples.swimming.id, newer))
        val older = JsonObject(fields - "location" - "source")
        val decoded = EntityCodec.decode(EntityKind.EVENT, Samples.swimming.id, older)
        assertNull(decoded.location)
        assertEquals(Samples.swimming.copy(location = null), decoded)
    }

    @Test
    fun incompleteOrMalformedFieldsDecodeToNull() {
        val id = Samples.swimming.id
        val fields = EntityCodec.fieldsOf(Samples.swimming)
        assertNull(EntityCodec.decodeOrNull(EntityKind.EVENT, id, parse("""{"title":"Only a title"}""")))
        val badZone =
            parse("""{"allDay":false,"start":"2026-12-03T17:30","end":"2026-12-03T18:30","timeZone":"Mars/Base"}""")
        assertNull(EntityCodec.decodeOrNull(EntityKind.EVENT, id, JsonObject(fields + ("when" to badZone))))
        val badDate = parse("""{"allDay":true,"start":"2026-13-40","end":"2026-12-06","timeZone":null}""")
        assertNull(EntityCodec.decodeOrNull(EntityKind.EVENT, id, JsonObject(fields + ("when" to badDate))))
        val badAudience = JsonObject(fields + ("audience" to JsonPrimitive(1)))
        assertNull(EntityCodec.decodeOrNull(EntityKind.EVENT, id, badAudience))
    }

    @Test
    fun opsMatchTheBundleFormat() {
        val device = Samples.DEVICE_A
        val text = """{"hlc":"0001796311901456-0000-$device","type":"attachment","id":"a91c","set":{"deleted":true}}"""
        val op = EntityCodec.decodeOp(text)
        assertEquals(Op(Hlc(1_796_311_901_456, 0, device), EntityType.ATTACHMENT, "a91c", FieldState.DELETE_SET), op)
        assertEquals(text, EntityCodec.encodeOp(op))
    }

    @Test
    fun listOpsUseTheirWireNames() {
        val device = Samples.DEVICE_A
        val text = """{"hlc":"0001796311901456-0000-$device","type":"listItem","id":"b1","set":{"checked":true}}"""
        assertEquals(EntityType.LIST_ITEM, EntityCodec.decodeOp(text).type)
        val list = EntityCodec.decodeOp(text.replace("listItem", "list"))
        assertEquals(EntityType.LIST, list.type)
        assertEquals(JsonPrimitive(Samples.shopping.id), EntityCodec.fieldsOf(Samples.milk)["listId"])
    }

    @Test
    fun versionsRoundTrip() {
        val versions = mapOf("title" to Hlc(5, 1, Samples.DEVICE_A), "when" to Hlc(7, 0, Samples.DEVICE_B))
        assertEquals(versions, EntityCodec.decodeVersions(EntityCodec.encodeVersions(versions)))
    }
}
