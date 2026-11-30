package pl.pandadev.calendar.core.sync

import java.security.MessageDigest

/**
 * The family secret written for people (doc/security.md, Recovery code): 52 Crockford base32
 * characters plus a 4-character checksum, in groups of 4 (`K7QF-2M9D-…`). Reading accepts lower
 * case, spaces, and the look-alikes O for 0 and I or L for 1.
 */
public object RecoveryCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val BITS_PER_CHAR = 5
    private const val SECRET_CHARS = 52
    private const val CHECKSUM_CHARS = 4
    private const val GROUP = 4

    public fun encode(secret: ByteArray): String {
        require(secret.size == FamilyKeys.SECRET_BYTES) { "family secret must be ${FamilyKeys.SECRET_BYTES} bytes" }
        val text = toBase32(secret, SECRET_CHARS) + toBase32(checksum(secret), CHECKSUM_CHARS)
        return text.chunked(GROUP).joinToString("-")
    }

    /** The secret, or null if the code is incomplete or mistyped. Wipe the result after use. */
    public fun decode(code: String): ByteArray? {
        val text = code.uppercase()
            .filterNot { it == '-' || it.isWhitespace() }
            .map { char ->
                when (char) {
                    'O' -> '0'
                    'I', 'L' -> '1'
                    else -> char
                }
            }
            .joinToString("")
        if (text.length != SECRET_CHARS + CHECKSUM_CHARS || text.any { it !in ALPHABET }) return null
        val secret = fromBase32(text.substring(0, SECRET_CHARS), FamilyKeys.SECRET_BYTES) ?: return null
        val expected = toBase32(checksum(secret), CHECKSUM_CHARS)
        if (expected != text.substring(SECRET_CHARS)) {
            secret.fill(0)
            return null
        }
        return secret
    }

    /** The first 20 bits of SHA-256, enough to catch typos. */
    private fun checksum(secret: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(secret)

    /** The first [chars] × 5 bits of [bytes], most significant first, padded with zero bits. */
    private fun toBase32(bytes: ByteArray, chars: Int): String = buildString {
        for (index in 0 until chars) {
            var value = 0
            for (bit in 0 until BITS_PER_CHAR) {
                val position = index * BITS_PER_CHAR + bit
                val set = position < bytes.size * Byte.SIZE_BITS && bitAt(bytes, position)
                value = (value shl 1) or (if (set) 1 else 0)
            }
            append(ALPHABET[value])
        }
    }

    private fun bitAt(bytes: ByteArray, position: Int): Boolean {
        val byte = bytes[position / Byte.SIZE_BITS].toInt()
        return ((byte shr (Byte.SIZE_BITS - 1 - position % Byte.SIZE_BITS)) and 1) == 1
    }

    /** The inverse of [toBase32]; null if the padding bits aren't zero. */
    private fun fromBase32(text: String, size: Int): ByteArray? {
        val bytes = ByteArray(size)
        text.forEachIndexed { index, char ->
            val value = ALPHABET.indexOf(char)
            for (bit in 0 until BITS_PER_CHAR) {
                if (((value shr (BITS_PER_CHAR - 1 - bit)) and 1) == 1) {
                    val position = index * BITS_PER_CHAR + bit
                    if (position >= size * Byte.SIZE_BITS) return null
                    val byteIndex = position / Byte.SIZE_BITS
                    val mask = 1 shl (Byte.SIZE_BITS - 1 - position % Byte.SIZE_BITS)
                    bytes[byteIndex] = (bytes[byteIndex].toInt() or mask).toByte()
                }
            }
        }
        return bytes
    }
}
