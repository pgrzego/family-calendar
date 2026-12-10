package pl.pandadev.calendar.ui.lists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.Limits
import pl.pandadev.calendar.ui.containerViewModel

/** The family's lists: shopping, to-dos, packing (doc/architecture.md, D12). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(onOpenList: (String) -> Unit, bottomBar: @Composable () -> Unit) {
    val viewModel = containerViewModel { ListsViewModel(it.localStore, it.ids) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_lists)) }) },
        bottomBar = bottomBar,
        floatingActionButton = {
            if (state?.canAdd == true) {
                ExtendedFloatingActionButton(
                    onClick = { creating = true },
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text(stringResource(R.string.lists_new)) },
                )
            }
        },
    ) { padding ->
        val current = state
        when {
            current == null -> Unit
            current.lists.isEmpty() -> NoLists(Modifier.fillMaxSize().padding(padding))
            else -> ListsColumn(current, onOpenList, viewModel::move, Modifier.fillMaxSize().padding(padding))
        }
    }

    if (creating) {
        TextDialog(
            title = stringResource(R.string.lists_new),
            initial = "",
            label = stringResource(R.string.lists_name),
            confirmLabel = stringResource(R.string.lists_create),
            maxLength = Limits.LIST_NAME_MAX,
            onConfirm = { name ->
                creating = false
                viewModel.create(name, onOpenList)
            },
            onDismiss = { creating = false },
        )
    }
}

@Composable
private fun NoLists(modifier: Modifier) {
    Box(modifier.padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.lists_empty),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.lists_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ListsColumn(
    state: ListsUiState,
    onOpenList: (String) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    val keys = state.lists.map { it.list.id }
    val reorder = rememberReorderState(listState, keys)
    val byId = state.lists.associateBy { it.list.id }
    val shown = reorder.shown(keys).mapNotNull { byId[it] }
    LazyColumn(state = listState, modifier = modifier, contentPadding = PaddingValues(bottom = 96.dp)) {
        items(shown, key = { it.list.id }) { summary ->
            val id = summary.list.id
            val index = keys.indexOf(id)
            Column(reorderRow(id, reorder, MaterialTheme.colorScheme.surfaceContainerHigh)) {
                ListRow(
                    summary = summary,
                    onOpen = { onOpenList(id) },
                    moveActions = moveActions(index, keys.size, onMove),
                    handle = Modifier.dragHandle(reorder, id, keys) { _, from, to -> onMove(from, to) },
                )
                HorizontalDivider()
            }
        }
        if (!state.canAdd) {
            item(key = "full") {
                Text(
                    text = stringResource(R.string.lists_full, Limits.LISTS_MAX),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ListRow(
    summary: ListSummary,
    onOpen: () -> Unit,
    moveActions: List<CustomAccessibilityAction>,
    handle: Modifier,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .semantics { customActions = moveActions }
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = summary.list.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when {
                    summary.open > 0 -> pluralStringResource(R.plurals.lists_items_left, summary.open, summary.open)
                    summary.done > 0 -> stringResource(R.string.lists_all_done)
                    else -> stringResource(R.string.lists_no_items)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DragHandle(handle)
    }
}

/** The grip to drag a row by; TalkBack users get Move up / Move down instead. */
@Composable
fun DragHandle(modifier: Modifier) {
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_drag),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Move up / Move down for the row at [index] of [count], for TalkBack. */
@Composable
fun moveActions(index: Int, count: Int, onMove: (from: Int, to: Int) -> Unit): List<CustomAccessibilityAction> {
    val up = stringResource(R.string.list_move_up)
    val down = stringResource(R.string.list_move_down)
    return buildList {
        if (index > 0) {
            add(
                CustomAccessibilityAction(up) {
                    onMove(index, index - 1)
                    true
                },
            )
        }
        if (index in 0 until count - 1) {
            add(
                CustomAccessibilityAction(down) {
                    onMove(index, index + 1)
                    true
                },
            )
        }
    }
}
