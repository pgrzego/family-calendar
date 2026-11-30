package pl.pandadev.calendar.core.sync

import java.nio.ByteBuffer
import java.util.UUID
import pl.pandadev.calendar.core.crypto.Hkdf

/** Keys derived from the family secret with HKDF-SHA256, salted with the `familyId` (doc/security.md, Keys). */
public object FamilyKeys {
    public const val SECRET_BYTES: Int = 32
    public const val KEY_BYTES: Int = 32
    public const val FAMILY_ID_BYTES: Int = 16
    private const val DATA_INFO = "famcal/v1/data"

    /** AES-256-GCM key for the family marker, bundles, device state files and snapshots. Wipe after use. */
    public fun dataKey(secret: ByteArray, familyId: String): ByteArray {
        require(secret.size == SECRET_BYTES) { "family secret must be $SECRET_BYTES bytes" }
        return Hkdf.sha256(secret, familyIdBytes(familyId), DATA_INFO.toByteArray(Charsets.UTF_8), KEY_BYTES)
    }

    /** The 16 bytes of a UUID `familyId`, big-endian. */
    public fun familyIdBytes(familyId: String): ByteArray {
        val uuid = UUID.fromString(familyId)
        return ByteBuffer.allocate(FAMILY_ID_BYTES)
            .putLong(uuid.mostSignificantBits)
            .putLong(uuid.leastSignificantBits)
            .array()
    }
}
