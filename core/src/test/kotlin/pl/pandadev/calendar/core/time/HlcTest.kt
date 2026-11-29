package pl.pandadev.calendar.core.time

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.sign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HlcTest {
    private val deviceA = "A".repeat(26)
    private val deviceB = "B".repeat(26)

    @Test
    fun encodedOrderMatchesComparison() {
        val values = listOf(
            Hlc(5, 0, deviceA),
            Hlc(5, 0, deviceB),
            Hlc(5, 1, deviceA),
            Hlc(10, 0, deviceA),
            Hlc(1_796_311_867_123, 9, deviceB),
        )
        for (a in values) {
            for (b in values) {
                assertEquals(a.compareTo(b).sign, a.encode().compareTo(b.encode()).sign)
            }
        }
    }

    @Test
    fun parseReturnsWhatWasEncoded() {
        val hlc = Hlc(1_796_311_867_123, 7, deviceA)
        assertEquals(hlc, Hlc.parse(hlc.encode()))
    }

    @Test
    fun parseRejectsMalformedText() {
        assertThrows(IllegalArgumentException::class.java) { Hlc.parse("123-0000-$deviceA") }
        assertThrows(IllegalArgumentException::class.java) { Hlc.parse("0000000000000123-0000-short") }
    }

    @Test
    fun nowKeepsGrowingWhenTheWallClockStopsOrGoesBack() {
        val clock = MutableClock(1_000)
        val hlc = HlcClock(deviceA, clock)
        val first = hlc.now()
        val second = hlc.now()
        clock.millis = 500
        val third = hlc.now()
        assertTrue(first < second)
        assertTrue(second < third)
    }

    @Test
    fun localTimestampsSortAfterReceivedOnes() {
        val hlc = HlcClock(deviceA, MutableClock(1_000))
        val remote = Hlc(5_000, 3, deviceB)
        hlc.receive(remote)
        assertTrue(hlc.now() > remote)
    }

    private class MutableClock(var millis: Long) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = Instant.ofEpochMilli(millis)
    }
}
