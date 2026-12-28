package dev.sharptalons.obsdirector.core

import java.io.File
import kotlin.math.abs
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Lining the OBS copy up moves a clip's times in the recording by some milliseconds. That is not a change to the clip: a
 * sent list, a booth entry, a video or a project made before must not look out of date, and the PC isn't asked to cut
 * again. Here the cut ([VideoQueue.cut]) as it was before and as it is now are kept, for moves of at most [MOST_MS].
 * What is asked for from then on uses the new times.
 */
object Moved {
    const val MOST_MS = 500L

    @Serializable
    data class Move(val was: String, val now: String)

    private val serializer = MapSerializer(String.serializer(), ListSerializer(Move.serializer()))
    private val moves = java.util.concurrent.ConcurrentHashMap<String, List<Move>>()
    private var file: File? = null

    /** Reads what is kept in [dir]; false when nothing was ever kept there. */
    fun init(dir: File): Boolean {
        val f = File(dir, "moved-cuts.json")
        file = f
        moves.clear()
        if (!f.exists()) return false
        runCatching { Json.decodeFromString(serializer, f.readText()) }.onSuccess { moves.putAll(it) }.onFailure { SafeWrite.setAside(f) }
        return true
    }

    /** Whether two cuts differ by no more than lining up moves them: as many times, each within [MOST_MS]. */
    fun near(a: String, b: String): Boolean {
        val x = times(a) ?: return false
        val y = times(b) ?: return false
        return x.size == y.size && x.indices.all { abs(x[it] - y[it]) <= MOST_MS }
    }

    private fun times(cut: String): List<Long>? = runCatching { cut.split(',', '-').filter { it.isNotEmpty() }.map { it.toLong() } }.getOrNull()

    /** Clip [clipId] in recording [file] was cut [was] and is cut [now]; kept only when that is lining up's doing. */
    fun record(file: String, clipId: String, was: String, now: String) {
        if (was == now || !near(was, now)) return
        val key = "$file|$clipId"
        val old = moves[key].orEmpty()
        // one that moved before moves on: what it was then still means the same clip
        moves[key] = (old.map { if (it.now == was) it.copy(now = now) else it } + Move(was, now)).distinct().filter { it.was != it.now }.takeLast(4)
    }

    fun save() {
        val to = file ?: return
        val kept = moves.toMap()
        SafeWrite.later(to.path) { SafeWrite.text(to, Json.encodeToString(serializer, kept)) }
    }

    /** What clip [clipId]'s cut in [file] was before it moved. */
    fun of(file: String, clipId: String): List<Move> = moves["$file|$clipId"].orEmpty()

    /** Whether cuts [a] and [b] of clip [clipId] (in any recording) are the same clip, only moved by lining up. */
    fun same(clipId: String, a: String, b: String): Boolean = a == b || moves.entries.any { (key, list) ->
        key.endsWith("|$clipId") && list.any { it.was == a && it.now == b || it.was == b && it.now == a }
    }

    internal fun clear() { moves.clear(); file = null }
}
