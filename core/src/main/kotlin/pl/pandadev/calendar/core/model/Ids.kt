package pl.pandadev.calendar.core.model

import java.util.UUID

/** Creates entity IDs. Injected, so tests can use predictable IDs (doc/coding-rules.md, rule 6). */
public fun interface IdGenerator {
    public fun newId(): String
}

/** Random UUIDs (version 4), lowercase. */
public object RandomUuidGenerator : IdGenerator {
    override fun newId(): String = UUID.randomUUID().toString()
}

public object Ids {
    private val UUID_TEXT = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    /** True for a lowercase UUID in its usual 36-character form. */
    public fun isUuid(text: String): Boolean = UUID_TEXT.matches(text)
}

/** `deviceId`: 128 random bits in RFC 4648 base32, without padding (doc/data-model.md, Device). */
public object DeviceIds {
    public const val RANDOM_BYTES: Int = 16
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val DEVICE_ID = Regex("[A-Z2-7]{26}")

    /** [randomBytes] must come from `SecureRandom`. */
    public fun fromRandomBytes(randomBytes: ByteArray): String {
        require(randomBytes.size == RANDOM_BYTES) { "device id needs $RANDOM_BYTES bytes" }
        return base32(randomBytes)
    }

    public fun isValid(text: String): Boolean = DEVICE_ID.matches(text)

    internal fun base32(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bits = 0
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                out.append(ALPHABET[(buffer shr (bits - 5)) and 0x1F])
                bits -= 5
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (5 - bits)) and 0x1F])
        return out.toString()
    }
}
