package app.setlist.ui.workout

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.setlist.data.model.WorkoutExercise
import kotlinx.coroutines.delay

/**
 * Drag-to-reorder for the exercise cards of a [androidx.compose.foundation.lazy.LazyColumn].
 *
 * While a card is dragged, and until the move has reached the database, [order] holds the
 * order to show, so cards do not jump back. The dragged card keeps following the finger by
 * a translation computed from where it started plus the total drag.
 *
 * A swap is decided by direction: moving down, the dragged card swaps with the card below
 * once its bottom edge passes that card's midpoint; moving up, the mirror with its top edge.
 * Cards of different heights therefore never swap back and forth.
 */
@Stable
internal class CardReorderState(private val listState: LazyListState) {
    /** Card ids in the order to show, or null to show the stored order. */
    var order by mutableStateOf<List<Long>?>(null)
        private set

    /** The card being dragged, if any. */
    var draggedId by mutableStateOf<Long?>(null)
        private set

    private var baseOrder: List<Long> = emptyList()
    private var startOffset = 0f
    private var totalDrag by mutableFloatStateOf(0f)
    private var direction = 0
    private var pendingSeq = -1L

    fun shown(stored: List<WorkoutExercise>): List<WorkoutExercise> {
        val wanted = order ?: return stored
        val byId = stored.associateBy { it.id }
        return wanted.mapNotNull { byId[it] } + stored.filter { it.id !in wanted }
    }

    fun start(id: Long, currentIds: List<Long>) {
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        baseOrder = currentIds
        order = currentIds
        draggedId = id
        startOffset = info.offset.toFloat()
        totalDrag = 0f
        direction = 0
    }

    fun drag(dy: Float) {
        if (draggedId == null) return
        totalDrag += dy
        if (dy != 0f) direction = if (dy > 0f) 1 else -1
        maybeSwap()
    }

    private fun maybeSwap() {
        val id = draggedId ?: return
        if (direction == 0) return
        val current = order ?: return
        val cards = listState.layoutInfo.visibleItemsInfo.filter { it.key is Long }
        // Wait until the layout shows the last swap, or the same swap would be decided twice.
        val laidOut = cards.map { it.key as Long }
        if (laidOut != current.filter { it in laidOut }) return
        val myIndex = cards.indexOfFirst { it.key == id }
        if (myIndex < 0) return
        val me = cards[myIndex]
        val top = startOffset + totalDrag
        val bottom = top + me.size
        val neighbour = if (direction > 0) cards.getOrNull(myIndex + 1) else cards.getOrNull(myIndex - 1)
        if (neighbour == null) return
        val mid = neighbour.offset + neighbour.size / 2f
        val passed = if (direction > 0) bottom > mid else top < mid
        if (!passed) return
        // A reorder involving the first visible item would make the list scroll to follow
        // that item's key; pin the scroll position instead.
        val first = listState.firstVisibleItemIndex
        if (me.index == first || neighbour.index == first) {
            listState.requestScrollToItem(first, listState.firstVisibleItemScrollOffset)
        }
        val moved = current.toMutableList()
        moved.add(current.indexOf(neighbour.key as Long), moved.removeAt(current.indexOf(id)))
        order = moved
    }

    /**
     * While a card is held within [edgePx] of the top or bottom of the list, scrolls the list.
     * Runs for as long as it is called; cancel it when the drag ends.
     */
    suspend fun autoScroll(edgePx: Float, stepPx: Float) {
        while (true) {
            delay(16)
            val id = draggedId ?: continue
            val layout = listState.layoutInfo
            val me = layout.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val top = startOffset + totalDrag
            val bottom = top + me.size
            val delta = when {
                bottom > layout.viewportEndOffset - edgePx && listState.canScrollForward -> stepPx
                top < layout.viewportStartOffset + edgePx && listState.canScrollBackward -> -stepPx
                else -> 0f
            }
            if (delta != 0f) {
                listState.scrollBy(delta)
                maybeSwap()
            }
        }
    }

    /** The card's offset from where the list lays it out, so it follows the finger. */
    fun translationOf(id: Long): Float {
        if (draggedId != id) return 0f
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return 0f
        return startOffset + totalDrag - info.offset
    }

    /**
     * Ends the drag. Returns (from, to) when the order changed; call [moveQueued] next.
     * [presentIds] are the cards that still exist: one removed during the drag is ignored.
     */
    fun end(presentIds: List<Long>): Pair<Int, Int>? {
        val id = draggedId ?: return null
        draggedId = null
        totalDrag = 0f
        val base = baseOrder.filter { it in presentIds }
        val current = order?.filter { it in presentIds }
        val from = base.indexOf(id)
        val to = current?.indexOf(id) ?: -1
        if (current == null || from < 0 || to < 0 || from == to) {
            order = null
            return null
        }
        return from to to
    }

    /** The move was posted as write number [seq]; keep the local order until it lands. */
    fun moveQueued(seq: Long) {
        pendingSeq = seq
    }

    fun cancel() {
        draggedId = null
        totalDrag = 0f
        order = null
    }

    /** Called with each snapshot: drops the local order once the database has caught up. */
    fun onSnapshot(version: Long, storedIds: List<Long>) {
        val local = order ?: return
        if (draggedId == null && (version >= pendingSeq || storedIds == local)) order = null
    }
}
