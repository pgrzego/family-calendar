package pl.pandadev.calendar.core.crypto

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** HKDF with HMAC-SHA256 (RFC 5869), used to derive the mailbox keys (doc/security.md, Keys). */
public object Hkdf {
    private const val ALGORITHM = "HmacSHA256"
    private const val HASH_BYTES = 32
    private const val MAX_BLOCKS = 255

    public fun sha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..MAX_BLOCKS * HASH_BYTES) { "length out of range" }
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(HASH_BYTES) else salt, ALGORITHM))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, ALGORITHM))
        val output = ByteArray(length)
        var block = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.update(block)
            mac.update(info)
            mac.update(counter.toByte())
            block.fill(0)
            block = mac.doFinal()
            val count = minOf(block.size, length - offset)
            block.copyInto(output, destinationOffset = offset, startIndex = 0, endIndex = count)
            offset += count
            counter++
        }
        prk.fill(0)
        block.fill(0)
        return output
    }
}
