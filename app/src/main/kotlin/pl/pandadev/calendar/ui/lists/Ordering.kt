package pl.pandadev.calendar.ui.lists

import pl.pandadev.calendar.core.model.OrderKey

/** Something with a place in a list: a list among the lists, or an item in its list. */
data class Placed(val id: String, val position: String)

/**
 * Ordering of lists and items (doc/data-model.md, Ordering). Pure, so it is unit-tested on the
 * computer.
 */
object Ordering {
    /** By position; equal positions (two phones inserting at the same spot) by id. */
    val ORDER: Comparator<Placed> = compareBy<Placed>({ it.position }, { it.id })

    /** The position for a new entry after all of [existing]. */
    fun last(existing: List<Placed>): String {
        val max = existing.map { it.position }.filter { OrderKey.isValid(it) }.maxOrNull()
        return OrderKey.between(max, null)
    }

    /**
     * New positions after moving the entry at [from] to [to] in [ordered] (sorted by [ORDER]).
     * Normally only the moved entry changes. If its new neighbours have the same position, or one
     * is broken, the whole list is numbered again so the order holds.
     */
    fun move(ordered: List<Placed>, from: Int, to: Int): Map<String, String> {
        if (from == to || from !in ordered.indices || to !in ordered.indices) return emptyMap()
        val moved = ordered[from]
        val rest = ordered.toMutableList().apply { removeAt(from) }
        val before = rest.getOrNull(to - 1)?.position
        val after = rest.getOrNull(to)?.position
        val roomBetween = (before == null || OrderKey.isValid(before)) &&
            (after == null || OrderKey.isValid(after)) &&
            (before == null || after == null || before < after)
        if (roomBetween) return mapOf(moved.id to OrderKey.between(before, after))
        rest.add(to, moved)
        var key: String? = null
        return rest.associate { entry ->
            val next = OrderKey.between(key, null)
            key = next
            entry.id to next
        }.filter { (id, position) -> ordered.first { it.id == id }.position != position }
    }
}
