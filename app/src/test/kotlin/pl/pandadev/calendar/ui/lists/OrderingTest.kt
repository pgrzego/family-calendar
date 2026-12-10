package pl.pandadev.calendar.ui.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.pandadev.calendar.core.model.OrderKey

class OrderingTest {
    private fun placed(vararg positions: String) = positions.mapIndexed { i, p -> Placed("id$i", p) }

    /** The ids in their order after applying [changes] to [entries]. */
    private fun orderAfter(entries: List<Placed>, changes: Map<String, String>): List<String> =
        entries.map { Placed(it.id, changes[it.id] ?: it.position) }.sortedWith(Ordering.ORDER).map { it.id }

    @Test
    fun firstEntryGetsTheMiddleAndNextOnesComeAfter() {
        val first = Ordering.last(emptyList())
        assertEquals("V", first)
        val second = Ordering.last(listOf(Placed("a", first)))
        assertTrue(second > first)
    }

    @Test
    fun lastIgnoresBrokenPositions() {
        val position = Ordering.last(listOf(Placed("a", "V"), Placed("b", "not valid!")))
        assertTrue(position > "V")
        assertTrue(OrderKey.isValid(position))
    }

    @Test
    fun equalPositionsAreOrderedById() {
        val entries = listOf(Placed("b", "V"), Placed("a", "V"), Placed("c", "U"))
        assertEquals(listOf("c", "a", "b"), entries.sortedWith(Ordering.ORDER).map { it.id })
    }

    @Test
    fun movingDownChangesOnlyTheMovedEntry() {
        val entries = placed("A", "B", "C", "D")
        val changes = Ordering.move(entries, from = 0, to = 2)
        assertEquals(setOf("id0"), changes.keys)
        assertEquals(listOf("id1", "id2", "id0", "id3"), orderAfter(entries, changes))
    }

    @Test
    fun movingUpChangesOnlyTheMovedEntry() {
        val entries = placed("A", "B", "C", "D")
        val changes = Ordering.move(entries, from = 3, to = 1)
        assertEquals(setOf("id3"), changes.keys)
        assertEquals(listOf("id0", "id3", "id1", "id2"), orderAfter(entries, changes))
    }

    @Test
    fun movingToTheEndsWorks() {
        val entries = placed("A", "B", "C")
        assertEquals(listOf("id2", "id0", "id1"), orderAfter(entries, Ordering.move(entries, 2, 0)))
        assertEquals(listOf("id1", "id2", "id0"), orderAfter(entries, Ordering.move(entries, 0, 2)))
    }

    @Test
    fun equalNeighboursAreNumberedAgain() {
        // Two phones added B and C at the same spot.
        val entries = listOf(Placed("a", "A"), Placed("b", "B"), Placed("c", "B"), Placed("d", "C"))
        val changes = Ordering.move(entries, from = 3, to = 2)
        assertEquals(listOf("a", "b", "d", "c"), orderAfter(entries, changes))
        assertTrue(changes.values.all { OrderKey.isValid(it) })
    }

    @Test
    fun brokenNeighbourIsNumberedAgain() {
        val entries = listOf(Placed("a", "A"), Placed("b", "B"), Placed("c", "?"))
        val changes = Ordering.move(entries, from = 0, to = 1)
        assertEquals(listOf("b", "a", "c"), orderAfter(entries, changes))
        assertTrue(changes.values.all { OrderKey.isValid(it) })
    }

    @Test
    fun nothingChangesForAMoveInPlaceOrOutOfRange() {
        val entries = placed("A", "B")
        assertEquals(emptyMap<String, String>(), Ordering.move(entries, 1, 1))
        assertEquals(emptyMap<String, String>(), Ordering.move(entries, 0, 5))
        assertEquals(emptyMap<String, String>(), Ordering.move(entries, -1, 0))
    }

    @Test
    fun manyMovesIntoTheSameGapKeepKeysValid() {
        // Always moving the last entry to the second place halves the same gap again and again.
        var entries = placed("A", "B", "C", "D", "E")
        repeat(100) {
            val sorted = entries.sortedWith(Ordering.ORDER)
            val changes = Ordering.move(sorted, sorted.lastIndex, 1)
            entries = sorted.map { Placed(it.id, changes[it.id] ?: it.position) }
        }
        assertTrue(entries.all { OrderKey.isValid(it.position) })
    }
}
