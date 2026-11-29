package pl.pandadev.calendar.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.pandadev.calendar.core.time.Hlc

class IdsTest {
    @Test
    fun base32MatchesRfc4648Vectors() {
        val vectors = mapOf(
            "" to "",
            "f" to "MY",
            "fo" to "MZXQ",
            "foo" to "MZXW6",
            "foob" to "MZXW6YQ",
            "fooba" to "MZXW6YTB",
            "foobar" to "MZXW6YTBOI",
        )
        for ((input, expected) in vectors) {
            assertEquals(expected, DeviceIds.base32(input.toByteArray(Charsets.US_ASCII)))
        }
    }

    @Test
    fun deviceIdHas26CharsAndFitsTheHlc() {
        val zeros = DeviceIds.fromRandomBytes(ByteArray(16))
        val ones = DeviceIds.fromRandomBytes(ByteArray(16) { -1 })
        assertEquals("A".repeat(26), zeros)
        assertEquals("7".repeat(25) + "4", ones)
        assertTrue(DeviceIds.isValid(ones))
        assertEquals(ones, Hlc(0, 0, ones).deviceId)
        assertThrows(IllegalArgumentException::class.java) { DeviceIds.fromRandomBytes(ByteArray(15)) }
    }

    @Test
    fun uuids() {
        assertTrue(Ids.isUuid(RandomUuidGenerator.newId()))
        assertFalse(Ids.isUuid("6F1C2A0E-0000-4000-8000-000000000001"))
        assertFalse(Ids.isUuid("../etc"))
    }
}
