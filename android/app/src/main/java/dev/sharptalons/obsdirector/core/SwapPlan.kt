package dev.sharptalons.obsdirector.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * What a session sounds like once OBS's sound is in it ([SessionSwap]), worked out without touching a file: the parts of
 * the new sound in order, where lost minutes are filled in, and where every old moment of the session is afterwards.
 * Pure, so every case can be tested.
 */
object SwapPlan {
    /** a jump in the recording's time bigger than this, between two stretches of one file, is time the session didn't count */
    const val SMALL_JUMP_MS = 250L
    /** two stretches this close in the recording's own time (and touching in the session) are one */
    private const val SAME_MS = 20L

    /** A stretch of a span (old session time) whose copy runs [alignMs] later than the recording's clock said. */
    data class Stretch(val fromMs: Long, val toMs: Long, val alignMs: Double)

    /** One part of the new sound, [fromMs]..[toMs] of the new session: [file]'s copy from [sourceMs], or ("") the phone's own from [sourceMs] of the old session. */
    data class Part(val fromMs: Long, val toMs: Long, val file: String, val sourceMs: Long) {
        val obs: Boolean get() = file.isNotEmpty()
        val lengthMs: Long get() = toMs - fromMs
    }

    /** Old session time [fromMs]..[toMs] (a moment, or next to nothing) becomes [lengthMs] of OBS's sound. */
    @kotlinx.serialization.Serializable
    data class Fill(val fromMs: Long, val toMs: Long, val lengthMs: Long, val file: String) {
        val added: Long get() = lengthMs - (toMs - fromMs)
    }

    data class Plan(
        val parts: List<Part>,
        val fills: List<Fill>,
        val durationMs: Long,
        /** the session's OBS stretches afterwards, in new time */
        val obs: List<ObsSpan>,
        val gaps: List<Gap>,
        /** the stretch of the new session that is written: silence let go at its ends stays gone */
        val fromMs: Long = 0,
        val toMs: Long = durationMs,
    ) {
        /** Whether anything of OBS's goes in that isn't there already. */
        val changes: Boolean get() = parts.any { it.obs }

        /** Where a stretch that begins at old moment [t] begins now. */
        fun start(t: Long): Long = at(t, start = true)
        /** Where a stretch that ends at old moment [t] ends now. */
        fun end(t: Long): Long = at(t, start = false)

        private fun at(t: Long, start: Boolean): Long {
            var out = t
            var before = 0L
            for (f in fills) {
                val after = if (start) t >= f.toMs else t > f.toMs
                if (after) before += f.added
                else {
                    if (t > f.fromMs) out = f.fromMs + min(t - f.fromMs, f.lengthMs)
                    break
                }
            }
            return out + before
        }

        /** Where the filled-in stretches are now. */
        fun filled(): List<Gap> {
            var before = 0L
            return fills.map { f -> Gap(f.fromMs + before, f.added).also { before += f.added } }.filter { abs(it.lengthMs) > SMALL_JUMP_MS }
        }

        /** New time [fromMs]..[toMs] that OBS's sound went into. */
        fun swappedWithin(fromMs: Long, toMs: Long) = parts.any { it.obs && it.fromMs < toMs && it.toMs > fromMs }
    }

    /**
     * [rec]'s new sound. [stretches]: each span (by its place in [Recording.obs]) lined up now; [lengths]: how long each
     * copy is. A span without stretches keeps the sound it has.
     */
    fun plan(rec: Recording, stretches: Map<Int, List<Stretch>>, lengths: Map<String, Long>): Plan {
        val length = maxOf(rec.durationMs, rec.segments.maxOfOrNull { it.endMs } ?: 0, rec.obs.maxOfOrNull { it.toMs } ?: 0)

        // where each new span has a copy behind it, in old time
        class Piece(val span: Int, val from: Long, val to: Long, val file: String, val fileAt: Long, val align: Double)
        val pieces = ArrayList<Piece>()
        for ((i, list) in stretches) {
            val s = rec.obs.getOrNull(i) ?: continue
            val long = lengths[s.file] ?: continue
            for (x in list) {
                var a = max(x.fromMs, s.fromMs); var b = minOf(x.toMs, s.toMs, length)
                // the copy's time for old moment t is t + shift
                val shift = s.fileStartMs - s.fromMs + Math.round(x.alignMs)
                a = max(a, -shift); b = min(b, long - shift)
                if (b > a) pieces += Piece(i, a, b, s.file, a + shift, x.alignMs)
            }
        }
        pieces.sortBy { it.from }

        // the minutes lost in a drop: two stretches of one file with the file's time well ahead
        fun timeAt(i: Int, t: Long): Long? {
            val s = rec.obs[i]
            val own = pieces.firstOrNull { it.span == i && t >= it.from && t <= it.to }
            if (own != null) return own.fileAt + (t - own.from)
            return if (s.swapped && i !in stretches) s.obsStartMs + (t - s.fromMs) else null
        }
        val order = rec.obs.indices.sortedBy { rec.obs[it].fromMs }
        val fills = ArrayList<Fill>()
        val fillAfter = HashMap<Int, Fill>()
        for ((i, j) in order.zipWithNext()) {
            val a = rec.obs[i]; val b = rec.obs[j]
            if (a.file != b.file || i !in stretches && j !in stretches) continue
            val jump = (b.fileStartMs - a.fileStartMs) - (b.fromMs - a.fromMs)
            // time away that the session's clock counted: no jump, only nothing of the phone's in between
            val away = jump > -SMALL_JUMP_MS && rec.away.any { it.atMs < b.fromMs && it.atMs + it.lengthMs > a.toMs }
            if (jump <= SMALL_JUMP_MS && !away || b.fromMs < a.toMs) continue
            val from = timeAt(i, a.toMs) ?: continue
            val to = timeAt(j, b.fromMs) ?: continue
            val long = lengths[a.file] ?: continue
            if (from < 0 || to > long || to <= from || !away && to - from - (b.fromMs - a.toMs) <= SMALL_JUMP_MS) continue
            val f = Fill(a.toMs, b.fromMs, to - from, a.file)
            fills += f
            fillAfter[i] = f
        }
        val moved = Plan(emptyList(), fills, 0, emptyList(), emptyList())

        // the parts, along the old session
        val parts = ArrayList<Part>()
        var old = 0L
        var new = 0L
        fun add(file: String, source: Long, len: Long) {
            if (len <= 0) return
            val last = parts.lastOrNull()
            if (last != null && last.file == file && abs(last.sourceMs + last.lengthMs - source) <= 1) parts[parts.lastIndex] = last.copy(toMs = new + len)
            else parts += Part(new, new + len, file, source)
            new += len
        }
        var p = 0
        var f = 0
        while (old < length || f < fills.size) {
            val piece = pieces.getOrNull(p)
            val fill = fills.getOrNull(f)
            when {
                piece != null && piece.to <= old -> p++
                fill != null && fill.fromMs <= old -> {
                    add(fill.file, timeAt(rec.obs.indexOfFirst { it.toMs == fill.fromMs && it.file == fill.file }, fill.fromMs)!!, fill.lengthMs)
                    old = max(old, fill.toMs)
                    f++
                }
                piece != null && piece.from <= old -> {
                    val to = minOf(piece.to, fill?.fromMs ?: length)
                    add(piece.file, piece.fileAt + (old - piece.from), to - old)
                    old = to
                }
                else -> {
                    val to = minOf(length, piece?.from ?: length, fill?.fromMs ?: length)
                    if (to <= old) break
                    add("", old, to - old)
                    old = to
                }
            }
        }

        // the OBS stretches afterwards
        val spans = ArrayList<ObsSpan>()
        for (i in order) {
            val s = rec.obs[i]
            val own = pieces.filter { it.span == i }
            val here = ArrayList<ObsSpan>()
            var at = s.fromMs
            fun rest(to: Long) {
                // what has no copy behind it stays as it was, where it now is
                if (to > at && (own.isEmpty() || to - at >= 100)) here += s.copy(fromMs = moved.start(at), toMs = moved.end(to), fileStartMs = s.fileStartMs + (at - s.fromMs))
                at = max(at, to)
            }
            for (x in own) {
                rest(x.from)
                here += ObsSpan(s.file, moved.start(x.from), moved.end(x.to), x.fileAt - Math.round(x.align), alignMs = x.align,
                    alignConfidence = s.alignConfidence, swapped = true)
                at = x.to
            }
            rest(s.toMs)
            fillAfter[i]?.let { if (here.isNotEmpty()) here[here.lastIndex] = here.last().copy(toMs = here.last().toMs + it.lengthMs, swapped = true) }
            spans += here
        }
        val joined = ArrayList<ObsSpan>()
        for (s in spans.sortedBy { it.fromMs }) {
            val last = joined.lastOrNull()
            if (last != null && last.file == s.file && last.swapped && s.swapped && abs(s.fromMs - last.toMs) <= 2 &&
                abs(last.obsStartMs + (s.fromMs - last.fromMs) - s.obsStartMs) <= SAME_MS) joined[joined.lastIndex] = last.copy(toMs = s.toMs)
            else joined += s
        }

        // the holes in the phone's sound that OBS's now covers are gone
        val gaps = rec.sessionGaps.flatMap { g ->
            var left = listOf(moved.start(g.atMs) to moved.end(g.atMs + g.lengthMs))
            for (x in parts) if (x.obs) left = left.flatMap { (a, b) ->
                if (x.toMs <= a || x.fromMs >= b) listOf(a to b) else listOf(a to x.fromMs, x.toMs to b).filter { it.second > it.first }
            }
            left.map { (a, b) -> Gap(a, b - a) }
        }
        return Plan(parts, fills, new, joined, gaps)
    }

    /**
     * [r] as it is now, moved onto the new sound of [plan]: every time in it through the map. [segment] is the new sound,
     * [envelope] its loudness. A clip whose own copy no longer holds what it should is marked to be cut again
     * ([Clip.ownToMs] at [Clip.ownFromMs]); repaired sound stays unless minutes were put into the middle of it.
     */
    fun apply(r: Recording, plan: Plan, segment: AudioSeg, envelope: List<Float>): Recording = r.copy(
        clips = r.clips.map { c -> clip(c, plan) },
        obs = plan.obs,
        sessionGaps = plan.gaps,
        segments = listOf(segment),
        envelope = envelope,
        durationMs = plan.durationMs,
        swapFills = r.swapFills.map { Gap(plan.start(it.atMs), it.lengthMs) } + plan.filled(),
        away = r.away.map { Gap(plan.start(it.atMs), plan.end(it.atMs + it.lengthMs) - plan.start(it.atMs)) },
        silence = r.silence?.let { it.copy(fromMs = plan.start(it.fromMs), toMs = if (it.toMs > 0) plan.end(it.toMs) else 0) },
    )

    fun clip(c: Clip, plan: Plan): Clip {
        var out = c.copy(startMs = plan.start(c.startMs), endMs = plan.end(c.endMs),
            skips = c.skips.map { Skip(plan.start(it.fromMs), plan.end(it.toMs)) })
        if (c.ownFile.isNotEmpty()) {
            val from = plan.start(c.ownFromMs); val to = plan.end(c.ownToMs)
            out = out.copy(ownFromMs = from, ownToMs = to)
            // a rescued copy is all there is of its clip: never cut again
            if (!c.rebuilt && !c.fromOwn && plan.swappedWithin(from, to)) out = out.copy(ownToMs = from)
        }
        if (c.repairedFile.isNotEmpty()) {
            out = if (plan.fills.any { it.fromMs > c.repairedFromMs && it.toMs < c.repairedToMs })
                out.copy(repairedFile = "", repairedFromMs = 0, repairedToMs = 0, repairedAt = 0, audioSource = "live", sourceChosen = false)
            else out.copy(repairedFromMs = plan.start(c.repairedFromMs), repairedToMs = plan.end(c.repairedToMs))
        }
        return out
    }

    /** The minutes filled into [have] that [older]'s list didn't have yet. */
    fun lacking(have: Recording, older: Recording): List<Gap> = have.swapFills.filter { f -> older.swapFills.none { it.lengthMs == f.lengthMs } }

    /**
     * A clip from a list written before minutes were filled in (a backup, say), moved to where those moments are now.
     * [fills] are the ones that list didn't have, as [Recording.swapFills] keeps them.
     */
    fun later(c: Clip, fills: List<Gap>): Clip {
        if (fills.isEmpty()) return c
        fun at(t: Long, start: Boolean): Long {
            var out = t
            for (f in fills.sortedBy { it.atMs }) if (out > f.atMs || start && out == f.atMs) out += f.lengthMs
            return out
        }
        val length = c.endMs - c.startMs
        val moved = c.copy(startMs = at(c.startMs, true), endMs = at(c.endMs, false), skips = c.skips.map { Skip(at(it.fromMs, true), at(it.toMs, false)) })
        // its own copy is the old sound, as long as it was: it goes with the clip's start
        val by = moved.startMs - c.startMs
        return if (c.ownFile.isEmpty() || length < 0) moved else moved.copy(ownFromMs = c.ownFromMs + by, ownToMs = c.ownToMs + by)
    }
}
