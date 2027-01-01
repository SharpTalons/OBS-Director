package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The order the PC takes its videos in, as the person changes it from the phone. Pure, so it can be tested. */
object QueueOrder {
    /** The jobs that can be moved, by id, in the order the PC takes them: not the one being made, nor one it hasn't listed yet. */
    fun waiting(jobs: List<VideoJob>): List<String> =
        VideoQueue.inOrder(jobs).filter { !VideoQueue.running(it) && !it.id.startsWith("asked:") }.map { it.id }

    /** [ids] with [id] put just after [target] ([below]), or just before it. Asking twice changes nothing more. */
    fun move(ids: List<String>, id: String, target: String, below: Boolean): List<String> {
        if (id == target || id !in ids || target !in ids) return ids
        val rest = ids - id
        val at = rest.indexOf(target) + if (below) 1 else 0
        return rest.subList(0, at) + id + rest.subList(at, rest.size)
    }

    /** The order [held] here, with a list that [arrived] meanwhile: what has gone goes, what is new comes last. */
    fun merge(held: List<String>, arrived: List<String>): List<String> {
        val there = arrived.toHashSet()
        val had = held.toHashSet()
        return held.filter { it in there } + arrived.filter { it !in had }
    }

    const val ONLY_CONTROLLER = "Only the controller can change this order"
    const val OLD_PC = "Update OBS Director on the PC to change this order"

    /** Whether rows can be moved, and else the quiet line that says why (none while the PC is away: that is said already). */
    fun may(connected: Boolean, pcCan: Boolean, controller: Boolean): Pair<Boolean, String?> = when {
        !connected -> false to null
        !pcCan -> false to OLD_PC
        !controller -> false to ONLY_CONTROLLER
        else -> true to null
    }

    /** The PC's answer when it didn't take an order. */
    fun refused(code: String?): String = when (code) {
        "bad_order" -> "The PC didn't take that order. Try again."
        "busy" -> "The PC is busy. Try the order again."
        "write_failed" -> "The PC couldn't save the order. Check its disk."
        else -> Booth.words(code)
    }
}

/**
 * One finger on the PC's list. The row stays where it was put while the PC is told; what the PC answers is then shown.
 * [current]: the PC's order as last heard; [send]: null when the PC took it, else what to say; [say]: a message, with Undo.
 */
class Reorder(
    private val scope: CoroutineScope,
    private val current: () -> List<String>,
    private val send: suspend (List<String>) -> String?,
    private val say: (String, (() -> Unit)?) -> Unit,
) {
    data class Held(val ids: List<String>? = null, val dragging: Boolean = false)

    private val state = MutableStateFlow(Held())
    val held: StateFlow<Held> get() = state

    private var from = listOf<String>()
    /** on its way to the PC */
    private var pending: List<String>? = null
    @Volatile private var latest = 0
    private val one = Mutex()

    /** The order to show: the finger's own while it drags, else what was put here over what the PC says, else the PC's. */
    fun shown(pc: List<String>, h: Held = state.value): List<String> = when {
        h.ids == null -> pc
        h.dragging -> h.ids
        else -> QueueOrder.merge(h.ids, pc)
    }

    @Synchronized
    fun grab() {
        from = shown(current())
        state.value = Held(from, true)
    }

    /** The row [id] was taken past [target]; true when that changed the order. */
    @Synchronized
    fun drag(id: String, target: String, below: Boolean): Boolean {
        val had = state.value.takeIf { it.dragging }?.ids ?: return false
        val now = QueueOrder.move(had, id, target, below)
        state.value = Held(now, true)
        return now != had
    }

    /** The finger let go: the whole list goes to the PC. */
    @Synchronized
    fun drop() {
        val put = state.value.takeIf { it.dragging }?.ids ?: return
        state.value = Held(pending)
        if (put != from) tell(QueueOrder.merge(put, current()), from)
    }

    /** The drag was broken off: as it was. */
    @Synchronized
    fun cancel() { if (state.value.dragging) state.value = Held(pending) }

    /** Move up, Move down, Make this next. */
    @Synchronized
    fun move(id: String, target: String, below: Boolean) {
        grab()
        drag(id, target, below)
        drop()
    }

    @Synchronized
    private fun tell(ids: List<String>, before: List<String>, undoable: Boolean = true) {
        // the list emptied, or has one: nothing to put in order
        if (ids.size < 2) {
            if (!state.value.dragging) state.value = Held(pending)
            return
        }
        pending = ids
        // (an Undo tapped while a finger drags leaves the drag as it is: what it drops is the last word)
        if (!state.value.dragging) state.value = Held(ids)
        val mine = ++latest
        scope.launch {
            // one at a time, so the last one asked is the last the PC hears
            one.withLock {
                if (mine != latest) return@withLock
                val wrong = send(ids)
                if (mine != latest) return@withLock
                done()
                if (wrong != null) say(wrong, null)
                else if (undoable) say("Order changed") { synchronized(this@Reorder) { tell(QueueOrder.merge(before, current()), ids, undoable = false) } }
            }
        }
    }

    @Synchronized
    private fun done() {
        pending = null
        if (!state.value.dragging) state.value = Held()
    }
}
