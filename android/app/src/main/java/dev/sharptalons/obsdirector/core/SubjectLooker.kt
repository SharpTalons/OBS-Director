package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What the detector is run on, look by look, over a [w] x [h] picture: no Android in here. A full look is the whole picture and,
 * for people far off, two square halves of it. Once somebody is being followed, most looks are one run on a square round where
 * they were: a full look is made only in the first second, about once a second, at a hard cut of the picture, and at once when
 * the single run doesn't find them. [detect] gives the people in one part (left, top, width, height), in pixels of that part.
 */
class SubjectLooker(private val w: Int, private val h: Int, private val detect: (IntArray) -> List<Box>) {
    /** how often the detector has run */
    var runs = 0
        private set

    private var started = -1L
    private var fullAt = 0L
    private var lookedAt = 0L
    private var before: IntArray? = null
    /** the person followed, in pixels, and when they were last seen */
    private var them: Box? = null
    private var seenAt = 0L

    /** The look at [t] ms. [thumb] is the picture as a few grey values (0..255), to tell when it cuts. */
    fun look(t: Long, thumb: IntArray): Look {
        if (started < 0 || t < lookedAt) { started = t; them = null }
        val cut = before?.let { hardCut(it, thumb) } == true
        before = thumb
        lookedAt = t
        if (cut) them = null
        // gone too long to be where they were
        if (them != null && t - seenAt > SubjectTrack.LOST_MS) them = null
        val due = cut || t - started <= SubjectTrack.START_MS || t - fullAt >= FULL_EVERY_MS
        val was = them
        var found: List<Box>
        if (!due && was != null) {
            found = one(was)
            val again = nearest(found, was, t)
            if (again != null) follow(again, t) else found = full(t)
        } else if (!due) {
            // nobody to follow: the whole picture, once, until the next full look
            found = merge(run(intArrayOf(0, 0, w, h)))
        } else found = full(t)
        return Look(t, found.map { b ->
            val x = (b.x / w).coerceIn(0.0, 1.0)
            val y = (b.y / h).coerceIn(0.0, 1.0)
            Box(x, y, (b.w / w).coerceIn(0.0, 1.0 - x), (b.h / h).coerceIn(0.0, 1.0 - y), b.score)
        })
    }

    private fun follow(b: Box, t: Long) { them = b; seenAt = t }

    private fun full(t: Long): List<Box> {
        fullAt = t
        val found = ArrayList(run(intArrayOf(0, 0, w, h)))
        // someone filling much of the frame needs no closer look; a small figure far off does
        if (found.none { it.h >= 0.5 * h && it.score >= 0.5 }) for (tile in tiles(w, h)) found += run(tile).filter { !cutByTile(it, tile, w, h) }
        val all = merge(found)
        val was = them
        val again = was?.let { nearest(all, it, t) }
        // in the first second (and with nobody yet) the biggest, most central one, as the path picks them
        if (again != null && t - started > SubjectTrack.START_MS) follow(again, t)
        else if (was == null || t - started <= SubjectTrack.START_MS) all.maxByOrNull { it.w * it.h * (1 - abs((it.x + it.w / 2) / w - 0.5)) }?.let { follow(it, t) }
        return all
    }

    /** One run: a square round [them], large enough for how far they can have moved; the whole picture for someone large. */
    private fun one(them: Box): List<Box> {
        val part = window(them, w, h)
        return merge(run(part).filter { !cutByTile(it, part, w, h) })
    }

    private fun run(part: IntArray): List<Box> {
        runs++
        return detect(part).map { it.copy(x = it.x + part[0], y = it.y + part[1]) }
    }

    private fun nearest(found: List<Box>, was: Box, t: Long): Box? {
        val gate = SubjectTrack.GATE + SubjectTrack.GATE_PER_S * (t - seenAt) / 1000.0
        return found.filter { max(it.h, was.h) / max(1.0, min(it.h, was.h)) <= SubjectTrack.SIZE_GATE }
            .map { it to hypot(it.cx - was.cx, it.cy - was.cy) / max(was.h, 0.1 * h) }
            .filter { it.second <= gate }.minByOrNull { it.second }?.first
    }

    companion object {
        const val FULL_EVERY_MS = 1000L
        /** the grey values of the small picture that tells a cut: a change of this much on average is one */
        const val CUT_CHANGE = 28
        /** a person, in their own heights, can move this far each way between two looks (about two heights a second) */
        const val REACH = 0.5

        fun hardCut(a: IntArray, b: IntArray): Boolean = a.size == b.size && a.isNotEmpty() && a.indices.sumOf { abs(a[it] - b[it]) } / a.size > CUT_CHANGE

        /** The square (left, top, width, height) looked at for someone at [b]: all of them, and [REACH] round them. */
        fun window(b: Box, w: Int, h: Int): IntArray {
            val short = min(w, h)
            // large already: the whole picture is as close a look as they need
            if (b.h >= 0.5 * h) return intArrayOf(0, 0, w, h)
            val side = max(b.h * (1 + 2 * REACH), b.w + 2 * REACH * b.h).roundToInt().coerceIn(min(SMALLEST, short), short)
            val left = (b.cx - side / 2.0).roundToInt().coerceIn(0, w - side)
            val top = (b.cy - side / 2.0).roundToInt().coerceIn(0, h - side)
            return intArrayOf(left, top, side, side)
        }

        private const val SMALLEST = 160

        /** Two squares (left, top, width, height) at the ends of a long picture: a small person is twice as big in them. */
        fun tiles(w: Int, h: Int): List<IntArray> {
            val side = min(w, h)
            if (max(w, h) < side * 1.3) return emptyList()
            return if (w > h) listOf(intArrayOf(0, 0, side, side), intArrayOf(w - side, 0, side, side))
            else listOf(intArrayOf(0, 0, side, side), intArrayOf(0, h - side, side, side))
        }

        /** A box ending at a tile's inner edge is part of someone; the other looks have them whole. */
        fun cutByTile(b: Box, tile: IntArray, w: Int, h: Int): Boolean {
            val left = tile[0]; val top = tile[1]; val tw = tile[2]; val th = tile[3]
            return (left > 0 && b.x <= left + 2) || (left + tw < w && b.x + b.w >= left + tw - 2) ||
                (top > 0 && b.y <= top + 2) || (top + th < h && b.y + b.h >= top + th - 2)
        }

        /** One box a person, the surest first. */
        fun merge(found: List<Box>): List<Box> {
            val out = ArrayList<Box>()
            for (b in found.sortedByDescending { it.score }) {
                val same = out.any { a ->
                    val iw = min(a.x + a.w, b.x + b.w) - max(a.x, b.x)
                    val ih = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
                    if (iw <= 0 || ih <= 0) false else {
                        val both = iw * ih
                        both / (a.w * a.h + b.w * b.h - both) > 0.5 ||
                            (both / min(a.w * a.h, b.w * b.h) > 0.8 && max(a.h, b.h) < 1.3 * min(a.h, b.h))
                    }
                }
                if (!same) out += b
            }
            return out
        }
    }
}
