package pl.pandadev.calendar.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.pandadev.calendar.core.model.Checklist
import pl.pandadev.calendar.core.model.ChecklistItem
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.IdGenerator
import pl.pandadev.calendar.core.model.Limits
import pl.pandadev.calendar.core.model.OrderKey
import pl.pandadev.calendar.data.local.LocalStore

data class ListUiState(
    /** Null once the list is deleted, here or on another phone. */
    val list: Checklist?,
    /** Open items, in their order. */
    val open: List<ChecklistItem>,
    /** Ticked items, in their order. */
    val done: List<ChecklistItem>,
) {
    val canAdd: Boolean get() = open.size + done.size < Limits.LIST_ITEMS_MAX
}

/** One list and its items (doc/data-model.md, List item). */
class ListViewModel(
    private val store: LocalStore,
    private val ids: IdGenerator,
    private val listId: String,
) : ViewModel() {
    val state: StateFlow<ListUiState?> =
        combine(
            store.observeAll(EntityKind.LIST).map { lists -> lists.firstOrNull { it.id == listId } },
            store.observeListItems(listId),
        ) { list, items ->
            val sorted = items.sortedWith(compareBy<ChecklistItem>({ it.position }, { it.id }))
            ListUiState(list, open = sorted.filterNot { it.checked }, done = sorted.filter { it.checked })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** The last position given to a new item, in case it isn't in [state] yet. */
    private var lastAdded: Placed? = null

    /**
     * Adds an item after all others, so it shows at the end of the open items. Pasted text with
     * several lines adds one item per line, up to the limit.
     */
    fun add(text: String) {
        val current = state.value ?: return
        if (current.list == null) return
        val room = Limits.LIST_ITEMS_MAX - current.open.size - current.done.size
        val lines = text.lines().map { cleanText(it) }.filter { it.isNotEmpty() }.take(room.coerceAtLeast(0))
        if (lines.isEmpty()) return
        val existing = (current.open + current.done).map { it.placed() } + listOfNotNull(lastAdded)
        val positions = generateSequence(Ordering.last(existing)) { OrderKey.between(it, null) }.take(lines.size)
        val items = lines.zip(positions.toList()) { line, position ->
            ChecklistItem(ids.newId(), listId, line, checked = false, position = position)
        }
        lastAdded = items.last().placed()
        launch { store.saveAll(items) }
    }

    fun setChecked(item: ChecklistItem, checked: Boolean) {
        launch { store.save(item.copy(checked = checked)) }
    }

    fun edit(item: ChecklistItem, text: String) {
        val clean = cleanText(text)
        if (clean.isEmpty()) return
        launch { store.save(item.copy(text = clean)) }
    }

    fun delete(item: ChecklistItem) {
        launch { store.delete(EntityType.LIST_ITEM, item.id) }
    }

    /** Unticks every item, to reuse the list. */
    fun uncheckAll() {
        val done = state.value?.done.orEmpty()
        if (done.isNotEmpty()) launch { store.saveAll(done.map { it.copy(checked = false) }) }
    }

    fun deleteDone() {
        val done = state.value?.done.orEmpty()
        if (done.isNotEmpty()) launch { store.deleteAll(EntityType.LIST_ITEM, done.map { it.id }) }
    }

    fun rename(name: String) {
        val list = state.value?.list ?: return
        val clean = clip(name.trim(), Limits.LIST_NAME_MAX)
        if (clean.isNotEmpty()) launch { store.save(list.copy(name = clean)) }
    }

    /** Deletes the list and its items, on every phone. */
    fun deleteList() {
        launch { store.delete(EntityType.LIST, listId) }
    }

    /** The open item at [from] moved to [to], both indices among the open items. */
    fun moveOpen(from: Int, to: Int) {
        val open = state.value?.open ?: return
        val positions = Ordering.move(open.map { it.placed() }, from, to)
        if (positions.isEmpty()) return
        launch { store.saveAll(open.mapNotNull { item -> positions[item.id]?.let { item.copy(position = it) } }) }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private fun ChecklistItem.placed() = Placed(id, position)

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** One line, trimmed, at most [Limits.LIST_ITEM_MAX] characters. */
        fun cleanText(text: String): String = clip(text.replace(Regex("\\s+"), " ").trim(), Limits.LIST_ITEM_MAX)

        /** At most [max] characters, without cutting an emoji or other two-part character in half. */
        fun clip(text: String, max: Int): String {
            val clipped = text.take(max)
            return if (clipped.length < text.length && clipped.lastOrNull()?.isHighSurrogate() == true) {
                clipped.dropLast(1)
            } else {
                clipped
            }
        }
    }
}
