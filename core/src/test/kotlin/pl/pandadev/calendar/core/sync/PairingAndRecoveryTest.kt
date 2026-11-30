package pl.pandadev.calendar.core.sync

import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.pandadev.calendar.core.model.Samples

class PairingAndRecoveryTest {
    private val secret = ByteArray(FamilyKeys.SECRET_BYTES) { (it * 7).toByte() }

    private fun payload(bucket: String = "famcal-x7q2", secretKey: String = "a/b+c=d") =
        PairingPayload(Samples.family.id, 1, secret, bucket, "AKIA1234", secretKey)

    @Test
    fun pairingCodeRoundTrips() {
        val text = payload().encode()
        assertTrue(text.startsWith("famcal:1:${Samples.family.id}:1:"))
        val parsed = requireNotNull(PairingPayload.parse(text))
        assertEquals(Samples.family.id, parsed.familyId)
        assertArrayEquals(secret, parsed.secretCopy())
        assertEquals("famcal-x7q2", parsed.bucket)
        assertEquals("AKIA1234", parsed.accessKeyId)
        assertEquals("a/b+c=d", parsed.secretAccessKey)
        assertFalse(parsed.toString().contains("a/b+c=d"))
    }

    @Test
    fun malformedPairingCodesAreRejected() {
        val good = payload().encode().split(':')
        fun replaced(index: Int, value: String) = good.toMutableList().also { it[index] = value }.joinToString(":")
        val bad = listOf(
            "",
            "hello",
            replaced(0, "other"),
            replaced(1, "2"),
            replaced(2, "not-a-uuid"),
            replaced(3, "0"),
            replaced(4, "c2hvcnQ"),
            replaced(5, "Upper.Case"),
            replaced(6, "key-with-dash"),
            replaced(7, "!!"),
        )
        for (text in bad) assertNull(text, PairingPayload.parse(text))
    }

    @Test
    fun recoveryCodeRoundTripsInGroupsOfFour() {
        val random = Random(1)
        repeat(50) {
            val value = random.nextBytes(FamilyKeys.SECRET_BYTES)
            val code = RecoveryCode.encode(value)
            assertTrue(code, Regex("([0-9A-HJKMNP-TV-Z]{4}-){13}[0-9A-HJKMNP-TV-Z]{4}").matches(code))
            assertArrayEquals(value, RecoveryCode.decode(code))
        }
    }

    @Test
    fun recoveryCodeForgivesFormattingButNotTypos() {
        val code = RecoveryCode.encode(secret)
        val relaxed = code.lowercase().replace("-", " ").replace('0', 'o').replace('1', 'l')
        assertArrayEquals(secret, RecoveryCode.decode(relaxed))
        val first = code.first()
        val typo = (if (first == 'A') 'B' else 'A') + code.drop(1)
        assertNull(RecoveryCode.decode(typo))
        assertNull(RecoveryCode.decode(code.dropLast(1)))
    }
}
