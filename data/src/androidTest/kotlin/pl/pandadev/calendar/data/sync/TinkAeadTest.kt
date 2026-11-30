package pl.pandadev.calendar.data.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.GeneralSecurityException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TinkAeadTest {
    private val aead = TinkAead(ByteArray(32) { it.toByte() })
    private val plaintext = "family calendar".toByteArray()
    private val aad = "b/family/device/1".toByteArray()

    @Test
    fun roundTripWithNonceAndTag() {
        val ciphertext = aead.encrypt(plaintext, aad)
        assertEquals(12 + plaintext.size + 16, ciphertext.size)
        assertArrayEquals(plaintext, aead.decrypt(ciphertext, aad))
    }

    @Test
    fun wrongAssociatedDataOrKeyFails() {
        val ciphertext = aead.encrypt(plaintext, aad)
        assertThrows(GeneralSecurityException::class.java) { aead.decrypt(ciphertext, "other".toByteArray()) }
        val other = TinkAead(ByteArray(32))
        assertThrows(GeneralSecurityException::class.java) { other.decrypt(ciphertext, aad) }
    }
}
