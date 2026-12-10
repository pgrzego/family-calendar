package pl.pandadev.calendar.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.pandadev.calendar.core.model.Checklist
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.IdGenerator
import pl.pandadev.calendar.core.model.Limits
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.local.SaveResult

/** A list with how many of its items are open and done. */
data class ListSummary(val list: Checklist, val open: Int, val done: Int)

data class ListsUiState(val lists: List<ListSummary>) {
    val canAdd: Boolean get() = lists.size < Limits.LISTS_MAX
}

/** The family's lists, in their order (doc/data-model.md, List). */
class ListsViewModel(private val store: LocalStore, private val ids: IdGenerator) : ViewModel() {
    val state: StateFlow<ListsUiState?> =
        combine(store.observeAll(EntityKind.LIST), store.observeAll(EntityKind.LIST_ITEM)) { lists, items ->
            val byList = items.groupBy { it.listId }
            val sorted = lists.sortedWith(compareBy<Checklist>({ it.position }, { it.id }))
            ListsUiState(
                sorted.map { list ->
                    val own = byList[list.id].orEmpty()
                    ListSummary(list, open = own.count { !it.checked }, done = own.count { it.checked })
                },
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** Adds a list after the others; [onCreated] gets its id, to open it. */
    fun create(name: String, onCreated: (String) -> Unit) {
        val current = state.value ?: return
        val clean = ListViewModel.clip(name.trim(), Limits.LIST_NAME_MAX)
        if (clean.isEmpty() || !current.canAdd) return
        val list = Checklist(ids.newId(), clean, position = Ordering.last(current.lists.map { it.list.placed() }))
        viewModelScope.launch {
            if (store.save(list) == SaveResult.Saved) onCreated(list.id)
        }
    }

    /** The list at [from] moved to [to], both indices in the current order. */
    fun move(from: Int, to: Int) {
        val lists = state.value?.lists?.map { it.list } ?: return
        val positions = Ordering.move(lists.map { it.placed() }, from, to)
        if (positions.isEmpty()) return
        viewModelScope.launch {
            store.saveAll(lists.mapNotNull { list -> positions[list.id]?.let { list.copy(position = it) } })
        }
    }

    private fun Checklist.placed() = Placed(id, position)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
