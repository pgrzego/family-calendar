package pl.pandadev.calendar.ui.lists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.ChecklistItem
import pl.pandadev.calendar.core.model.Limits
import pl.pandadev.calendar.ui.containerViewModel

private enum class ListDialog { RENAME, DELETE_DONE, DELETE_LIST }

/**
 * One list: open items in their order, a field to add more, then the done items. Ticking an item
 * moves it to Done; unticking puts it back in its old place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(listId: String, onBack: () -> Unit) {
    val viewModel = containerViewModel { ListViewModel(it.localStore, it.ids, listId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var dialog by rememberSaveable { mutableStateOf<ListDialog?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val current = state
    val list = current?.list

    // Deleted here or on another phone: nothing left to show.
    val gone = current != null && list == null
    LaunchedEffect(gone) { if (gone) onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.list_back))
                    }
                },
                title = {
                    Text(list?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    if (current != null && list != null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(painterResource(R.drawable.ic_more), stringResource(R.string.list_more))
                            }
                            ListMenu(
                                expanded = menuOpen,
                                hasDone = current.done.isNotEmpty(),
                                onDismiss = { menuOpen = false },
                                onRename = { dialog = ListDialog.RENAME },
                                onUncheckAll = viewModel::uncheckAll,
                                onDeleteDone = { dialog = ListDialog.DELETE_DONE },
                                onDeleteList = { dialog = ListDialog.DELETE_LIST },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (current != null && list != null) {
            ItemsColumn(
                state = current,
                viewModel = viewModel,
                onEdit = { editingId = it.id },
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            )
        }
    }

    if (current == null || list == null) return
    val editing = editingId?.let { id -> (current.open + current.done).firstOrNull { it.id == id } }
    if (editing != null) {
        TextDialog(
            title = stringResource(R.string.list_edit_item),
            initial = editing.text,
            label = stringResource(R.string.list_item),
            confirmLabel = stringResource(R.string.editor_save),
            maxLength = Limits.LIST_ITEM_MAX,
            onConfirm = { text ->
                editingId = null
                viewModel.edit(editing, text)
            },
            onDismiss = { editingId = null },
            onDelete = {
                editingId = null
                viewModel.delete(editing)
            },
        )
    }
    when (dialog) {
        ListDialog.RENAME -> TextDialog(
            title = stringResource(R.string.list_rename_title),
            initial = list.name,
            label = stringResource(R.string.lists_name),
            confirmLabel = stringResource(R.string.editor_save),
            maxLength = Limits.LIST_NAME_MAX,
            onConfirm = { name ->
                dialog = null
                viewModel.rename(name)
            },
            onDismiss = { dialog = null },
        )
        ListDialog.DELETE_DONE -> ConfirmDialog(
            title = pluralStringResource(R.plurals.list_delete_done_question, current.done.size, current.done.size),
            confirmLabel = stringResource(R.string.editor_delete),
            onConfirm = {
                dialog = null
                viewModel.deleteDone()
            },
            onDismiss = { dialog = null },
        )
        ListDialog.DELETE_LIST -> ConfirmDialog(
            title = stringResource(R.string.list_delete_question, list.name),
            confirmLabel = stringResource(R.string.editor_delete),
            onConfirm = {
                dialog = null
                viewModel.deleteList()
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun ListMenu(
    expanded: Boolean,
    hasDone: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onUncheckAll: () -> Unit,
    onDeleteDone: () -> Unit,
    onDeleteList: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        val entry: @Composable (Int, Boolean, () -> Unit) -> Unit = { label, enabled, action ->
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                enabled = enabled,
                onClick = {
                    onDismiss()
                    action()
                },
            )
        }
        entry(R.string.list_rename, true, onRename)
        entry(R.string.list_uncheck_all, hasDone, onUncheckAll)
        entry(R.string.list_delete_done, hasDone, onDeleteDone)
        entry(R.string.list_delete, true, onDeleteList)
    }
}

@Composable
private fun ItemsColumn(
    state: ListUiState,
    viewModel: ListViewModel,
    onEdit: (ChecklistItem) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    val keys = state.open.map { it.id }
    val reorder = rememberReorderState(listState, keys)
    val byId = state.open.associateBy { it.id }
    val shown = reorder.shown(keys).mapNotNull { byId[it] }
    var doneOpen by rememberSaveable { mutableStateOf(true) }
    val lifted = MaterialTheme.colorScheme.surfaceContainerHigh

    LazyColumn(state = listState, modifier = modifier, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(shown, key = { it.id }) { item ->
            ItemRow(
                item = item,
                onChecked = { viewModel.setChecked(item, it) },
                onEdit = { onEdit(item) },
                moveActions = moveActions(keys.indexOf(item.id), keys.size, viewModel::moveOpen),
                handle = Modifier.dragHandle(reorder, item.id, keys) { _, from, to -> viewModel.moveOpen(from, to) },
                modifier = reorderRow(item.id, reorder, lifted),
            )
        }
        item(key = "add") {
            if (state.canAdd) {
                AddItemField(state.open.size + state.done.size, viewModel::add, Modifier.animateItem())
            } else {
                Text(
                    text = stringResource(R.string.list_full, Limits.LIST_ITEMS_MAX),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.animateItem().padding(16.dp),
                )
            }
        }
        if (state.done.isNotEmpty()) {
            doneSection(state.done, doneOpen, { doneOpen = !doneOpen }, viewModel, onEdit)
        }
    }
}

private fun LazyListScope.doneSection(
    done: List<ChecklistItem>,
    open: Boolean,
    onToggle: () -> Unit,
    viewModel: ListViewModel,
    onEdit: (ChecklistItem) -> Unit,
) {
    item(key = "done") {
        val label = stringResource(if (open) R.string.list_hide_done else R.string.list_show_done)
        Row(
            modifier = Modifier
                .animateItem()
                .fillMaxWidth()
                .clickable(onClickLabel = label, onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.rotate(if (open) 90f else 0f),
            )
            Text(
                text = stringResource(R.string.list_done, done.size),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
    if (open) {
        items(done, key = { it.id }) { item ->
            ItemRow(
                item = item,
                onChecked = { viewModel.setChecked(item, it) },
                onEdit = { onEdit(item) },
                moveActions = emptyList(),
                handle = null,
                modifier = Modifier.animateItem(),
            )
        }
    }
}

/** An item: its tick box, its text (tap to edit) and, while open, the grip to move it. */
@Composable
private fun ItemRow(
    item: ChecklistItem,
    onChecked: (Boolean) -> Unit,
    onEdit: () -> Unit,
    moveActions: List<CustomAccessibilityAction>,
    handle: Modifier?,
    modifier: Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = if (handle == null) 16.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = item.checked,
            onCheckedChange = onChecked,
            modifier = Modifier.semantics { contentDescription = item.text },
        )
        Text(
            text = item.text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (item.checked) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
            textDecoration = if (item.checked) TextDecoration.LineThrough else null,
            modifier = Modifier
                .weight(1f)
                .clickable(onClickLabel = stringResource(R.string.list_edit), onClick = onEdit)
                .semantics { customActions = moveActions }
                .padding(vertical = 12.dp),
        )
        if (handle != null) DragHandle(handle)
    }
}

/**
 * Where new items are typed. Done adds the item and keeps the keyboard open for the next one;
 * pasting several lines adds one item per line. While typing, the field stays in view as the
 * items above it grow.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AddItemField(itemCount: Int, onAdd: (String) -> Unit, modifier: Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(itemCount) {
        if (focused) {
            withFrameNanos { }
            requester.bringIntoView()
        }
    }
    val submit = {
        if (text.isNotBlank()) onAdd(text)
        text = ""
    }
    TextField(
        value = text,
        onValueChange = { value ->
            if (value.contains('\n')) {
                onAdd(value)
                text = ""
            } else {
                text = ListViewModel.clip(value, Limits.LIST_ITEM_MAX)
            }
        },
        placeholder = { Text(stringResource(R.string.list_add_item)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
        trailingIcon = {
            if (text.isNotBlank()) {
                IconButton(onClick = submit) {
                    Icon(painterResource(R.drawable.ic_check), stringResource(R.string.list_add_item))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
            .onFocusChanged { focused = it.isFocused },
    )
}
