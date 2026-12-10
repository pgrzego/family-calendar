@file:UseSerializers(InstantSerializer::class)

package pl.pandadev.calendar.core.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pl.pandadev.calendar.core.model.InstantSerializer

/** A batch of one device's ops (doc/sync.md, Bundle content). */
@Serializable
public data class Bundle(
    val format: Int = SyncFormat.FORMAT,
    val schema: Int = SyncFormat.SCHEMA,
    val family: String,
    val device: String,
    val seq: Long,
    val createdAt: Instant,
    val ops: List<Op>,
)

/** Just enough of a bundle to tell whether this app can read the rest. */
@Serializable
internal data class BundleHeader(val format: Int, val schema: Int)

/** What a device has uploaded and applied (doc/sync.md, Device state content). */
@Serializable
public data class DeviceState(
    val format: Int = SyncFormat.FORMAT,
    val schema: Int = SyncFormat.SCHEMA,
    val device: String,
    val appVersion: String,
    val updatedAt: Instant,
    val lastSeq: Long,
    val applied: Map<String, Long>,
)

/** Content of `family.bin`. Decrypting it proves a phone has the family's key. */
@Serializable
public data class FamilyMarker(
    val format: Int = SyncFormat.FORMAT,
    val schema: Int = SyncFormat.SCHEMA,
    val family: String,
    val keyEpoch: Int,
    val createdAt: Instant,
)

/** Encoding of the files inside the encryption. Bundles are gzip-compressed JSON. */
public object SyncFormat {
    public const val FORMAT: Int = 1

    /**
     * Bumped for any change other than adding optional fields (doc/coding-rules.md, Sync format).
     * 2: lists and list items.
     */
    public const val SCHEMA: Int = 2
    public const val MAX_BUNDLE_OPS: Int = 500
    public const val MAX_BUNDLE_BYTES: Int = 1_000_000

    /**
     * The largest sealed bundle a phone downloads (SEC-NET-6): the content plus room for the
     * header, nonce and tag.
     */
    public const val MAX_BUNDLE_FILE_BYTES: Int = MAX_BUNDLE_BYTES + 1024

    /** The largest sealed family marker or device state file a phone downloads (SEC-NET-6). */
    public const val MAX_SMALL_FILE_BYTES: Int = 64 * 1024

    /** Guards against decompression bombs. */
    private const val MAX_INFLATED_BYTES = 16 * 1024 * 1024
    private const val BUFFER_BYTES = 8 * 1024

    public fun encodeBundle(bundle: Bundle): ByteArray = gzip(encode(Bundle.serializer(), bundle))

    /**
     * Reads the schema first: ops of a newer schema can use types this app doesn't know, and are
     * reported as [SyncFileException.Reason.NEWER_SCHEMA] rather than as a broken file.
     */
    public fun decodeBundle(bytes: ByteArray): Bundle {
        val json = gunzip(bytes)
        val header = decode(BundleHeader.serializer(), json)
        if (header.schema > SCHEMA) {
            throw SyncFileException(SyncFileException.Reason.NEWER_SCHEMA, "schema ${header.schema}")
        }
        return decode(Bundle.serializer(), json)
    }

    public fun encodeState(state: DeviceState): ByteArray = encode(DeviceState.serializer(), state)

    public fun decodeState(bytes: ByteArray): DeviceState = decode(DeviceState.serializer(), bytes)

    public fun encodeMarker(marker: FamilyMarker): ByteArray = encode(FamilyMarker.serializer(), marker)

    public fun decodeMarker(bytes: ByteArray): FamilyMarker = decode(FamilyMarker.serializer(), bytes)

    private fun <T> encode(serializer: KSerializer<T>, value: T): ByteArray =
        EntityCodec.json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8)

    private fun <T> decode(serializer: KSerializer<T>, bytes: ByteArray): T =
        try {
            EntityCodec.json.decodeFromString(serializer, bytes.toString(Charsets.UTF_8))
        } catch (e: IllegalArgumentException) { // includes SerializationException
            throw SyncFileException(SyncFileException.Reason.MALFORMED, "unreadable content", e)
        }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun gunzip(bytes: ByteArray): ByteArray =
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(BUFFER_BYTES)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_INFLATED_BYTES) {
                        throw SyncFileException(SyncFileException.Reason.TOO_LARGE, "inflated content too large")
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (e: IOException) {
            throw SyncFileException(SyncFileException.Reason.MALFORMED, "not gzip", e)
        }
}
