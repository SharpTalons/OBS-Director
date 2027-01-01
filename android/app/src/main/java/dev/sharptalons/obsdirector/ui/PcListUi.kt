package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.QueueOrder
import dev.sharptalons.obsdirector.core.Reorder
import dev.sharptalons.obsdirector.core.Task
import dev.sharptalons.obsdirector.core.VideoJob

/*
 * The PC's videos on the Queue page: in the order the PC takes them, and moved by a finger, a menu or TalkBack.
 */

/** The PC's jobs and whether their order can be changed from here; [note]: why not, quietly. */
internal class PcList(val jobs: List<VideoJob>, val reorder: Reorder, val movable: Boolean, val note: String?)

internal fun pcKey(t: Task) = "pc-${t.job}"

/** The rows of the PC's list as they stand, and the finger on one of them. */
@Stable
internal class PcRows(private val list: LazyListState) {
    var rows: List<Task> = emptyList()
    private var pc: PcList? = null
    /** the rows as they were when the finger came down: what arrives meanwhile waits */
    private var frozen: List<Task> = emptyList()
    var dragged by mutableStateOf<String?>(null)
        private set
    private var top = 0f
    private var height = 0
    private var moved by mutableFloatStateOf(0f)

    /** The rows to show for [live], the PC's videos that wait. */
    fun arrange(pc: PcList?, live: List<Task>, held: Reorder.Held): List<Task> {
        this.pc = pc
        if (pc == null || !pc.movable) return live.also { rows = it }
        val ids = pc.reorder.shown(QueueOrder.waiting(pc.jobs), held)
        val place = ids.withIndex().associate { it.value to it.index }
        return (if (held.dragging) frozen else live).sortedBy { place[it.job] ?: Int.MAX_VALUE }.also { rows = it }
    }

    /** Whether row [t] can be moved: the PC has listed it. */
    fun moves(t: Task): Boolean = pc?.let { it.movable && t.job in QueueOrder.waiting(it.jobs) } == true

    private fun movable() = rows.filter(::moves)

    /** Move up, Move down, Make this next: what row [t] can do. */
    fun actions(t: Task): List<Pair<String, () -> Unit>> {
        val order = pc?.reorder ?: return emptyList()
        val ids = movable().map { it.job }
        val at = ids.indexOf(t.job)
        if (at < 0) return emptyList()
        return buildList {
            if (at > 0) add("Move up" to { order.move(t.job, ids[at - 1], false) })
            if (at < ids.lastIndex) add("Move down" to { order.move(t.job, ids[at + 1], true) })
            if (at > 0) add("Make this next" to { order.move(t.job, ids[0], false) })
        }
    }

    private fun item(job: String) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "pc-$job" }

    fun grab(job: String) {
        val it = item(job) ?: return
        val order = pc?.reorder ?: return
        frozen = rows
        order.grab()
        top = it.offset.toFloat()
        height = it.size
        moved = 0f
        dragged = job
    }

    fun drag(by: Float) {
        moved += by
        pass()
    }

    /** The row the finger holds has gone past the middle of another: they change places. */
    private fun pass() {
        val job = dragged ?: return
        val order = pc?.reorder ?: return
        val ids = movable().map { it.job }
        val middle = top + moved + height / 2
        val over = list.layoutInfo.visibleItemsInfo.firstOrNull { i ->
            i.key != "pc-$job" && (i.key as? String)?.startsWith("pc-") == true && middle >= i.offset && middle <= i.offset + i.size
        } ?: return
        val other = (over.key as String).removePrefix("pc-")
        val below = ids.indexOf(other) > ids.indexOf(job)
        if (other !in ids || if (below) middle <= over.offset + over.size / 2 else middle >= over.offset + over.size / 2) return
        // the list keeps its place while its rows change theirs
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        if (order.drag(job, other, below)) {
            rows = rows.sortedBy { order.held.value.ids?.indexOf(it.job) ?: 0 }
            Feedback.mark()
        }
    }

    fun drop() {
        if (dragged == null) return
        dragged = null
        pc?.reorder?.drop()
    }

    fun cancel() {
        if (dragged == null) return
        dragged = null
        pc?.reorder?.cancel()
    }

    /** How far the dragged row stands from where the list has it. */
    fun lift(job: String): Float = if (dragged != job) 0f else item(job)?.let { top + moved - it.offset } ?: 0f

    /** The list moves while the row is held near an edge; true while there is somewhere left to go. */
    suspend fun scroll(edge: Float, step: Float) {
        val job = dragged ?: return
        val ids = movable().map { it.job }
        val middle = top + moved + height / 2
        val info = list.layoutInfo
        val by = when {
            middle < info.viewportStartOffset + edge && ids.indexOf(job) > 0 -> -step
            middle > info.viewportEndOffset - edge && ids.indexOf(job) < ids.lastIndex -> step
            else -> return
        }
        if (list.scrollBy(by) != 0f) pass()
    }
}

@Composable
internal fun rememberPcRows(list: LazyListState): PcRows {
    val rows = remember(list) { PcRows(list) }
    val density = LocalDensity.current
    // (frames are asked for only while a finger holds a row)
    LaunchedEffect(rows.dragged) {
        while (rows.dragged != null) {
            withFrameNanos { }
            rows.scroll(with(density) { 72.dp.toPx() }, with(density) { 10.dp.toPx() })
        }
    }
    DisposableEffect(rows) { onDispose { rows.cancel() } }
    return rows
}

/** The held row rides over the others, outlined. */
@Composable
internal fun Modifier.held(rows: PcRows, job: String): Modifier =
    if (rows.dragged != job) this else zIndex(1f).graphicsLayer { translationY = rows.lift(job) }.border(2.dp, T.primary, RoundedCornerShape(20.dp))

/** The drag handle and, under it, the row's menu. */
@Composable
internal fun PcHandle(rows: PcRows, t: Task, place: Int, of: Int) {
    val now by rememberUpdatedState(rows)
    var open by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).pointerInput(t.job) {
            detectDragGestures(onDragStart = { now.grab(t.job) }, onDrag = { change, by -> change.consume(); now.drag(by.y) },
                onDragEnd = { now.drop() }, onDragCancel = { now.cancel() })
        }.semantics { contentDescription = "Move ${t.name}, place $place of $of" }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.DragHandle, null, tint = T.text2)
        }
        Box {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { open = true }
                .semantics { contentDescription = "Order of ${t.name}" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.MoreVert, null, tint = T.text2)
            }
            DropdownMenu(open, { open = false }, containerColor = T.surfaceHigh) {
                rows.actions(t).forEach { (words, go) -> DropdownMenuItem(text = { Text(words, style = Type.body) }, onClick = { open = false; go() }) }
            }
        }
    }
}
