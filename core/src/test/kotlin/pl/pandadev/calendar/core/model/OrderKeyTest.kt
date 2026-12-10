package pl.pandadev.calendar.core.model

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderKeyTest {
    private fun assertOrdered(keys: List<String>) {
        keys.zipWithNext().forEach { (a, b) -> assertTrue("$a < $b", a < b) }
        keys.forEach { assertTrue(it, OrderKey.isValid(it)) }
    }

    @Test
    fun firstKeyAndSimpleSteps() {
        assertEquals("V", OrderKey.between(null, null))
        assertEquals("W", OrderKey.between("V", null))
        assertEquals("U", OrderKey.between(null, "V"))
        assertEquals("VV", OrderKey.between("V", "W"))
        assertEquals("zV", OrderKey.between("z", null))
        assertEquals("0V", OrderKey.between(null, "1"))
    }

    @Test
    fun appendingAndPrependingAThousandStaysShort() {
        val appended = generateSequence("V") { OrderKey.between(it, null) }.take(1_000).toList()
        assertOrdered(appended)
        assertTrue(appended.last(), appended.last().length <= 40)
        val prepended = generateSequence("V") { OrderKey.between(null, it) }.take(1_000).toList().reversed()
        assertOrdered(prepended)
        assertTrue(prepended.first(), prepended.first().length <= 40)
    }

    @Test
    fun insertingBetweenNeighboursKeepsTheOrder() {
        val random = Random(7)
        val keys = mutableListOf("V")
        repeat(2_000) {
            val at = random.nextInt(keys.size + 1)
            keys.add(at, OrderKey.between(keys.getOrNull(at - 1), keys.getOrNull(at)))
        }
        assertOrdered(keys)
        assertTrue(keys.maxOf { it.length } <= OrderKey.MAX_LENGTH)
    }

    @Test
    fun keysEndingInZeroOrWithOtherCharactersAreInvalid() {
        assertFalse(OrderKey.isValid(""))
        assertFalse(OrderKey.isValid("a0"))
        assertFalse(OrderKey.isValid("a-b"))
        assertFalse(OrderKey.isValid("V".repeat(OrderKey.MAX_LENGTH + 1)))
    }
}
