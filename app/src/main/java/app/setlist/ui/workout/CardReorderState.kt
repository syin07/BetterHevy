package app.setlist.ui.workout

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.setlist.data.model.WorkoutExercise

/**
 * Drag-to-reorder for the exercise cards of a [androidx.compose.foundation.lazy.LazyColumn].
 *
 * While a card is dragged, and until the move has reached the database, [order] holds the
 * order to show, so cards do not jump back. A card can be dropped among the cards that were
 * on screen when the drag began; there is no auto-scroll (Move up and Move down in the card
 * menu go further).
 *
 * The cards' positions are worked out from the sizes measured when the drag began, so one
 * drag event that crosses several cards swaps them all at once, and the dragged card is drawn
 * at the finger relative to the slot its place in [order] gives it.
 *
 * Swap rule: when the card is drawn below its slot it swaps with the card after it once its
 * bottom edge passes that card's midpoint; when drawn above its slot, with the card before it
 * once its top edge passes that card's midpoint. After a swap the rule no longer holds in the
 * other direction, so cards of different heights never swap back and forth.
 */
@Stable
internal class CardReorderState(
    private val listState: LazyListState,
    /** Items before the first card in the list (the workout note): list index minus this is a card position. */
    private val headerItems: Int = 0,
) {
    /** Card ids in the order to show, or null to show the stored order. */
    var order by mutableStateOf<List<Long>?>(null)
        private set

    /** The card being dragged, if any. */
    var draggedId by mutableStateOf<Long?>(null)
        private set

    private var baseOrder: List<Long> = emptyList()
    private var sizes: Map<Long, Int> = emptyMap()
    private var gap = 0
    private var anchor = 0f
    private var firstPos = 0
    private var startOffset = 0f
    private var totalDrag by mutableFloatStateOf(0f)
    private var pendingSeq = -1L

    /** The order that was being shown (a move still being saved) when the drag began. */
    private var priorOrder: List<Long>? = null

    fun shown(stored: List<WorkoutExercise>): List<WorkoutExercise> {
        val wanted = order ?: return stored
        val byId = stored.associateBy { it.id }
        return wanted.mapNotNull { byId[it] } + stored.filter { it.id !in wanted }
    }

    /**
     * Starts dragging card [id]. Returns false, and changes nothing, when a drag is already in
     * progress (a second finger on another handle) or the card is not on screen.
     */
    fun start(id: Long, currentIds: List<Long>): Boolean {
        if (draggedId != null) return false
        val cards = listState.layoutInfo.visibleItemsInfo.filter { it.key is Long }
        val me = cards.firstOrNull { it.key == id } ?: return false
        priorOrder = order
        baseOrder = currentIds
        order = currentIds
        draggedId = id
        sizes = cards.associate { (it.key as Long) to it.size }
        gap = if (cards.size > 1) cards[1].offset - cards[0].offset - cards[0].size else 0
        anchor = cards[0].offset.toFloat()
        firstPos = currentIds.indexOf(cards[0].key as Long)
        startOffset = me.offset.toFloat()
        totalDrag = 0f
        return true
    }

    /** Moves the dragged card; ignored unless [id] owns the drag. */
    fun drag(id: Long, dy: Float) {
        if (draggedId != id) return
        totalDrag += dy
        settle()
    }

    /** Top of the slot at position [pos] of [cur], or null when a card there was not measured. */
    private fun slotTop(cur: List<Long>, pos: Int): Float? {
        if (pos < firstPos) return null
        var top = anchor
        for (j in firstPos until pos) {
            val size = cur.getOrNull(j)?.let { sizes[it] } ?: return null
            top += size + gap
        }
        return if (cur.getOrNull(pos)?.let { sizes[it] } != null) top else null
    }

    /** Swaps while the rule holds, so a fast drag ends where the card is drawn. */
    private fun settle() {
        val id = draggedId ?: return
        var cur = order ?: return
        val size = sizes[id] ?: return
        val drawnTop = startOffset + totalDrag
        val firstIndex = listState.firstVisibleItemIndex
        val first = firstIndex - headerItems
        var touchedFirst = false
        repeat(cur.size) {
            val pos = cur.indexOf(id)
            val slot = slotTop(cur, pos) ?: return@repeat
            val target = if (drawnTop > slot) {
                val next = pos + 1
                val nextTop = slotTop(cur, next)
                if (nextTop != null && drawnTop + size > nextTop + sizes.getValue(cur[next]) / 2f) next else null
            } else if (drawnTop < slot) {
                val prev = pos - 1
                val prevTop = slotTop(cur, prev)
                if (prevTop != null && drawnTop < prevTop + sizes.getValue(cur[prev]) / 2f) prev else null
            } else {
                null
            }
            if (target == null) return@repeat
            if (pos == first || target == first) touchedFirst = true
            cur = cur.toMutableList().apply { add(target, removeAt(pos)) }
        }
        if (cur != order) {
            // A reorder involving the first visible item would make the list scroll to follow
            // that item's key; pin the scroll position instead. The pin is applied by
            // [applyPendingPin] once the new order has been composed: requesting it here would
            // re-measure the list with the old order and re-record the old first key.
            if (touchedFirst && pin == null) pin = firstIndex to listState.firstVisibleItemScrollOffset
            order = cur
        }
    }

    private var pin: Pair<Int, Int>? = null

    /** Call from a SideEffect after reading [order]: pins the scroll position after a swap. */
    fun applyPendingPin() {
        val p = pin ?: return
        pin = null
        listState.requestScrollToItem(p.first, p.second)
    }

    /** The card's offset from where the list lays out its slot, so it is drawn at the finger. */
    fun translationOf(id: Long): Float {
        if (draggedId != id) return 0f
        val cur = order ?: return 0f
        val slot = slotTop(cur, cur.indexOf(id)) ?: return 0f
        return startOffset + totalDrag - slot
    }

    /**
     * Ends the drag of card [id]; ignored unless it owns the drag. Returns (from, to) when the
     * order changed; call [moveQueued] next. [presentIds] are the cards that still exist: one
     * removed during the drag is ignored. When nothing changed, the order that was pending
     * before the drag is shown again, so a tap never flashes the old order.
     */
    fun end(id: Long, presentIds: List<Long>): Pair<Int, Int>? {
        if (draggedId != id) return null
        settle() // any swap still owed
        draggedId = null
        totalDrag = 0f
        val base = baseOrder.filter { it in presentIds }
        val current = order?.filter { it in presentIds }
        val from = base.indexOf(id)
        val to = current?.indexOf(id) ?: -1
        if (current == null || from < 0 || to < 0 || from == to) {
            order = priorOrder
            priorOrder = null
            return null
        }
        priorOrder = null
        return from to to
    }

    /** The move was posted as write number [seq]; keep the local order until it lands. */
    fun moveQueued(seq: Long) {
        pendingSeq = seq
    }

    /**
     * The gesture of card [id] was cancelled or the card left the screen: forget the drag and
     * show the order that was pending before it. Ignored unless [id] owns the drag.
     */
    fun cancel(id: Long) {
        if (draggedId != id) return
        draggedId = null
        totalDrag = 0f
        order = priorOrder
        priorOrder = null
    }

    /** Called with each snapshot: drops the local order once the database has caught up. */
    fun onSnapshot(version: Long, storedIds: List<Long>) {
        val local = order ?: return
        if (draggedId == null && (version >= pendingSeq || storedIds == local)) order = null
    }
}
