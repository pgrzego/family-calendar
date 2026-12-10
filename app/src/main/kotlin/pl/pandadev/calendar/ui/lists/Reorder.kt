package pl.pandadev.calendar.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

/**
 * Drag to reorder rows of a LazyColumn by their handle. While dragging, the rows are shown in
 * [order], and the dragged row follows the finger by [draggedOffset]. After the drag, its order
 * stays on screen until the saved order arrives, so the rows don't jump back for a moment.
 */
@Stable
class ReorderState(private val listState: LazyListState) {
    /** Key of the row being dragged, or null. */
    var draggedKey by mutableStateOf<String?>(null)
        private set

    /** The draggable rows' keys in their order during a drag; empty otherwise. */
    var order by mutableStateOf<List<String>>(emptyList())
        private set

    /** The last drag's order before and after, until the saved order arrives. */
    internal var settled by mutableStateOf<Pair<List<String>, List<String>>?>(null)
        private set

    private var draggedDelta by mutableFloatStateOf(0f)
    private var initialOffset by mutableIntStateOf(0)
    private var startOrder: List<String> = emptyList()

    private val draggedInfo: LazyListItemInfo?
        get() = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == draggedKey }

    /** How far the dragged row is drawn from its place in the layout. */
    val draggedOffset: Float
        get() = draggedInfo?.let { initialOffset + draggedDelta - it.offset } ?: 0f

    /** The order to show for the saved order [keys]. */
    fun shown(keys: List<String>): List<String> {
        val last = settled
        return when {
            order.isNotEmpty() -> order
            last != null && last.first == keys -> last.second
            else -> keys
        }
    }

    /**
     * Starts dragging the row [key], one of the draggable [keys] in their current order. Not while
     * the last drag is still being saved: its indices would be off.
     */
    fun start(key: String, keys: List<String>): Boolean {
        if (settled != null || key !in keys) return false
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        draggedKey = key
        order = keys
        startOrder = keys
        initialOffset = item.offset
        draggedDelta = 0f
        return true
    }

    /** Moves the dragged row by [dy]. */
    fun drag(dy: Float) {
        if (draggedKey == null) return
        draggedDelta += dy
        swap()
    }

    /** Ends the drag: the dragged key, where it started and where it ended; null if none. */
    fun end(): Triple<String, Int, Int>? {
        val key = draggedKey ?: return null
        val result = Triple(key, startOrder.indexOf(key), order.indexOf(key))
        if (result.second != result.third) settled = startOrder to order
        cancel()
        return result
    }

    fun cancel() {
        draggedKey = null
        order = emptyList()
        draggedDelta = 0f
    }

    /** The saved order changed (or never will): show it. */
    fun forget() {
        settled = null
    }

    /**
     * While a row is dragged within [edge] of the top or bottom, scrolls the list by up to [step]
     * a frame so the row can go further than the screen.
     */
    suspend fun scrollWhileDragging(edge: Float, step: Float) {
        while (draggedKey != null) {
            val dragged = draggedInfo
            if (dragged != null) {
                val top = initialOffset + draggedDelta
                val info = listState.layoutInfo
                val amount = when {
                    draggedDelta > 0 && top + dragged.size > info.viewportEndOffset - edge -> step
                    draggedDelta < 0 && top < info.viewportStartOffset + edge -> -step
                    else -> 0f
                }
                if (amount != 0f && listState.scrollBy(amount) != 0f) swap()
            }
            withFrameNanos { }
        }
    }

    /** The dragged row swaps places with the row its middle is over. */
    private fun swap() {
        val key = draggedKey ?: return
        val dragged = draggedInfo ?: return
        val middle = (dragged.offset + draggedOffset + dragged.size / 2f).toInt()
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            it.key != key && it.key in order && middle in it.offset..(it.offset + it.size)
        } ?: return
        val from = order.indexOf(key)
        val to = order.indexOf(target.key)
        order = order.toMutableList().apply { add(to, removeAt(from)) }
    }
}

/** A [ReorderState] for rows whose saved order is [keys]. */
@Composable
fun rememberReorderState(listState: LazyListState, keys: List<String>): ReorderState {
    val state = remember(listState) { ReorderState(listState) }
    val density = LocalDensity.current
    LaunchedEffect(state, keys) { state.forget() }
    LaunchedEffect(state, state.settled) {
        // If saving failed, the order on screen goes back after a moment.
        if (state.settled != null) {
            delay(SETTLE_TIMEOUT_MILLIS)
            state.forget()
        }
    }
    LaunchedEffect(state, state.draggedKey) {
        if (state.draggedKey != null) {
            state.scrollWhileDragging(edge = with(density) { 48.dp.toPx() }, step = with(density) { 8.dp.toPx() })
        }
    }
    return state
}

private const val SETTLE_TIMEOUT_MILLIS = 2_000L

/**
 * Makes this the drag handle of row [key]. [keys] are the draggable rows in their order; [onMove]
 * gets the moved key, its old and its new index in [keys].
 */
@Composable
fun Modifier.dragHandle(
    state: ReorderState,
    key: String,
    keys: List<String>,
    onMove: (key: String, from: Int, to: Int) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val currentKeys by rememberUpdatedState(keys)
    val currentOnMove by rememberUpdatedState(onMove)
    return pointerInput(state, key) {
        detectDragGestures(
            onDragStart = {
                if (state.start(key, currentKeys)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            },
            onDragEnd = {
                state.end()?.let { (moved, from, to) -> if (from != to) currentOnMove(moved, from, to) }
            },
            onDragCancel = { state.cancel() },
        ) { change, amount ->
            if (state.draggedKey == key) {
                change.consume()
                state.drag(amount.y)
            }
        }
    }
}

/** A row lifted above the others and following the finger while dragged; sliding into place otherwise. */
fun LazyItemScope.reorderRow(key: String, state: ReorderState, liftedColor: Color): Modifier =
    if (state.draggedKey == key) {
        Modifier
            .zIndex(1f)
            .graphicsLayer {
                translationY = state.draggedOffset
                shadowElevation = 6.dp.toPx()
            }
            .background(liftedColor)
    } else {
        Modifier.animateItem()
    }
