package pl.pandadev.calendar.core.sync

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.Samples
import pl.pandadev.calendar.core.time.Hlc

class SyncFilesTest {
    private val now = Instant.parse("2026-12-03T16:31:07Z")

    private fun op(n: Int) = Op(
        Hlc(1_796_311_867_123L + n, 0, Samples.DEVICE_A),
        EntityType.EVENT,
        Samples.uuid(n),
        JsonObject(mapOf("title" to JsonPrimitive("Swimming lesson $n"))),
    )

    @Test
    fun bundleRoundTripsCompressed() {
        val ops = List(200) { op(it) }
        val bundle = Bundle(family = Samples.family.id, device = Samples.DEVICE_A, seq = 42, createdAt = now, ops = ops)
        val bytes = SyncFormat.encodeBundle(bundle)
        assertEquals(bundle, SyncFormat.decodeBundle(bytes))
        val json = EntityCodec.json.encodeToString(Bundle.serializer(), bundle)
        assertTrue(bytes.size < json.length / 2)
    }

    @Test
    fun bundleFromANewerSchemaIsReportedAsSuch() {
        // A future op type this app doesn't know must not look like a broken file.
        val newer = """{"format":1,"schema":3,"family":"${Samples.family.id}",""" +
            """"device":"${Samples.DEVICE_A}","seq":1,"createdAt":"2027-01-01T00:00:00Z",""" +
            """"ops":[{"hlc":"x","type":"meal","id":"m","set":{}}]}"""
        val bytes = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(newer.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        val error = assertThrows(SyncFileException::class.java) { SyncFormat.decodeBundle(bytes) }
        assertEquals(SyncFileException.Reason.NEWER_SCHEMA, error.reason)
    }

    @Test
    fun stateAndMarkerRoundTrip() {
        val state = DeviceState(
            device = Samples.DEVICE_A,
            appVersion = "0.1.0",
            updatedAt = now,
            lastSeq = 42,
            applied = mapOf(Samples.DEVICE_B to 17L),
        )
        assertEquals(state, SyncFormat.decodeState(SyncFormat.encodeState(state)))
        val marker = FamilyMarker(family = Samples.family.id, keyEpoch = 1, createdAt = now)
        assertEquals(marker, SyncFormat.decodeMarker(SyncFormat.encodeMarker(marker)))
    }

    @Test
    fun unreadableContentIsMalformed() {
        val reason = assertThrows(SyncFileException::class.java) {
            SyncFormat.decodeBundle("not gzip".toByteArray())
        }.reason
        assertEquals(SyncFileException.Reason.MALFORMED, reason)
        val json = assertThrows(SyncFileException::class.java) { SyncFormat.decodeState("{}".toByteArray()) }.reason
        assertEquals(SyncFileException.Reason.MALFORMED, json)
    }

    @Test
    fun decompressionBombIsRejected() {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip -> repeat(17) { gzip.write(ByteArray(1024 * 1024)) } }
        val reason = assertThrows(SyncFileException::class.java) { SyncFormat.decodeBundle(out.toByteArray()) }.reason
        assertEquals(SyncFileException.Reason.TOO_LARGE, reason)
    }

    @Test
    fun objectKeysSortBySeqAndParseBack() {
        val keys = listOf(9L, 10L, 100L).map { MailboxKeys.bundle(Samples.DEVICE_A, it) }
        assertEquals("b_${Samples.DEVICE_A}_0000000009.bin", keys[0])
        assertEquals(keys, keys.sorted())
        assertEquals(BundleKey(Samples.DEVICE_A, 100), MailboxKeys.parseBundle(keys[2]))
        assertEquals(Samples.DEVICE_B, MailboxKeys.parseState(MailboxKeys.state(Samples.DEVICE_B)))
        assertNull(MailboxKeys.parseBundle("b_${Samples.DEVICE_A}_42.bin"))
        assertNull(MailboxKeys.parseState("s_../x.bin"))
    }
}
