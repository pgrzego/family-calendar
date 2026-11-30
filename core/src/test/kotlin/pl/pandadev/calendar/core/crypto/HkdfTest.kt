package pl.pandadev.calendar.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Test

/** Test vectors from RFC 5869, appendix A. */
class HkdfTest {
    private fun hex(text: String): ByteArray = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun testCase1() {
        val okm = Hkdf.sha256(
            ikm = hex("0b".repeat(22)),
            salt = hex("000102030405060708090a0b0c"),
            info = hex("f0f1f2f3f4f5f6f7f8f9"),
            length = 42,
        )
        val expected = "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        assertEquals(expected, okm.toHex())
    }

    @Test
    fun testCase3WithEmptySaltAndInfo() {
        val okm = Hkdf.sha256(ikm = hex("0b".repeat(22)), salt = ByteArray(0), info = ByteArray(0), length = 42)
        val expected = "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"
        assertEquals(expected, okm.toHex())
    }
}
