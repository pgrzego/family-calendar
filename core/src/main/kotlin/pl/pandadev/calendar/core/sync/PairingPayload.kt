package pl.pandadev.calendar.core.sync

import java.util.Base64
import pl.pandadev.calendar.core.model.Ids

/**
 * What the QR code carries from a paired phone to a new one (doc/security.md, Pairing):
 * `famcal:1:<familyId>:<keyEpoch>:<secret>:<bucket>:<accessKeyId>:<secretAccessKey>`, the two
 * secrets base64url-encoded. [toString] never shows the secrets.
 */
public class PairingPayload(
    public val familyId: String,
    public val keyEpoch: Int,
    secret: ByteArray,
    public val bucket: String,
    public val accessKeyId: String,
    public val secretAccessKey: String,
) {
    private val secretBytes: ByteArray = secret.copyOf()

    /** A copy of the family secret; wipe it after use. */
    public fun secretCopy(): ByteArray = secretBytes.copyOf()

    public fun encode(): String = listOf(
        PREFIX,
        VERSION,
        familyId,
        keyEpoch.toString(),
        ENCODER.encodeToString(secretBytes),
        bucket,
        accessKeyId,
        ENCODER.encodeToString(secretAccessKey.toByteArray(Charsets.UTF_8)),
    ).joinToString(":")

    /** Overwrites the copy of the secret held by this object. */
    public fun wipe() {
        secretBytes.fill(0)
    }

    override fun toString(): String = "PairingPayload(familyId=$familyId, bucket=$bucket, accessKeyId=$accessKeyId)"

    public companion object {
        private const val PREFIX = "famcal"
        private const val VERSION = "1"
        private const val PARTS = 8
        private const val MAX_KEY_EPOCH = 0xFFFF
        private const val MAX_SECRET_KEY_LENGTH = 256
        private val ENCODER = Base64.getUrlEncoder().withoutPadding()
        private val DECODER = Base64.getUrlDecoder()

        /** S3 bucket names: 3 to 63 lowercase letters, digits, dots and hyphens. */
        public val BUCKET_NAME: Regex = Regex("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")
        public val ACCESS_KEY_ID: Regex = Regex("[A-Za-z0-9]{1,128}")

        /** Null for anything that isn't a well-formed pairing code. */
        public fun parse(text: String): PairingPayload? {
            val parts = text.trim().split(':')
            if (parts.size != PARTS || parts[0] != PREFIX || parts[1] != VERSION) return null
            val keyEpoch = parts[3].toIntOrNull()?.takeIf { it in 1..MAX_KEY_EPOCH } ?: return null
            val secret = decode(parts[4])?.takeIf { it.size == FamilyKeys.SECRET_BYTES } ?: return null
            val secretAccessKey = decode(parts[7])?.toString(Charsets.UTF_8)
                ?.takeIf { it.isNotBlank() && it.length <= MAX_SECRET_KEY_LENGTH } ?: return null
            val valid = Ids.isUuid(parts[2]) && BUCKET_NAME.matches(parts[5]) && ACCESS_KEY_ID.matches(parts[6])
            val payload = if (valid) {
                PairingPayload(parts[2], keyEpoch, secret, parts[5], parts[6], secretAccessKey)
            } else {
                null
            }
            secret.fill(0)
            return payload
        }

        private fun decode(text: String): ByteArray? =
            try {
                DECODER.decode(text)
            } catch (e: IllegalArgumentException) {
                null
            }
    }
}
