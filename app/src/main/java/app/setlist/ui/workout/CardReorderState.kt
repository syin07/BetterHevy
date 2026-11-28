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
 * order to show, so cards do not jump back. The dragged card keeps following the finger by
 * a translation computed from where it started plus the total drag.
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
    }

    fun drag(dy: Float) {
        val id = draggedId ?: return
        totalDrag += dy
        val current = order ?: return
        val cards = listState.layoutInfo.visibleItemsInfo.filter { it.key is Long }
        // Wait until the layout shows the last swap, or the same swap would be undone.
        val laidOut = cards.map { it.key as Long }
        if (laidOut != current.filter { it in laidOut }) return
        val me = cards.firstOrNull { it.key == id } ?: return
        val center = startOffset + totalDrag + me.size / 2f
        val target = cards.firstOrNull {
            it.key != id && center >= it.offset && center < it.offset + it.size
        } ?: return
        val moved = current.toMutableList()
        moved.add(current.indexOf(target.key as Long), moved.removeAt(current.indexOf(id)))
        order = moved
    }

    /** The card's offset from where the list lays it out, so it follows the finger. */
    fun translationOf(id: Long): Float {
        if (draggedId != id) return 0f
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return 0f
        return startOffset + totalDrag - info.offset
    }

    /** Ends the drag. Returns (from, to) when the order changed; call [moveQueued] next. */
    fun end(): Pair<Int, Int>? {
        val id = draggedId ?: return null
        draggedId = null
        totalDrag = 0f
        val current = order
        val from = baseOrder.indexOf(id)
        val to = current?.indexOf(id) ?: -1
        if (current == null || from < 0 || from == to) {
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
