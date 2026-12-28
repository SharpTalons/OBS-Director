package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What the detector is run on, look by look, over a [w] x [h] picture: no Android in here. A full look is the whole picture
 * and, for people far off, two square halves of it: in the first second, about once a second, and at a hard cut. In between,
 * while somebody is followed, the detector looks at a square round them a few times a second, and where it misses them the
 * picture itself says where they went. Once they are lost, every look searches one more part of the picture closely, until
 * they are found. They are known again by what they look like ([person]: who was chosen, when somebody was). [detect] gives
 * the people in one part (left, top, width, height), in pixels of that part; [face] the faces in one, asked only about
 * someone very near.
 */
class SubjectLooker(private val w: Int, private val h: Int, private val person: Signature? = null,
    private val face: ((IntArray) -> List<Box>)? = null, private val detect: (IntArray) -> List<Box>) {
    /** how often the detector has run */
    var runs = 0
        private set

    private var started = -1L
    private var fullAt = 0L
    private var windowAt = 0L
    private var lookedAt = 0L
    private var before: IntArray? = null
    private val camera = PictureMotion()
    private val fades = FadeWatch()
    private val patch = PatchTracker()
    private var swept = 0
    /** the person followed, in pixels; when the detector last had them, and when they were last placed at all */
    private var them: Box? = null
    private var seenAt = 0L
    private var heldAt = 0L
    /** what they look like, learnt slowly */
    private var model = person

    /**
     * The look at [t] ms. [thumb] is the picture as a few grey values (0..255), to tell when it cuts; [picture] the small
     * picture itself, without which nobody is known by their looks and nothing is followed between finds.
     */
    fun look(t: Long, thumb: IntArray, picture: Picture? = null): Look {
        if (started < 0 || t < lookedAt) { started = t; them = null; model = person; patch.forget(); fades.forget() }
        val moved = picture?.let(camera::step)
        val change = before?.let { apart(it, thumb) } ?: 0
        // two cameras on the same stage are alike on the whole, and unlike block by block
        val cut = before != null && t > lookedAt && (change > CUT_CHANGE || (moved != null && moved.left > CUT_LEFT && change > CUT_CHANGE / 3))
        before = thumb
        lookedAt = t
        if (cut) { them = null; patch.forget(); fades.cut(t) }
        val faded = fades.look(t, thumb)
        // gone too long to be where they were
        if (them != null && t - seenAt > SubjectTrack.LOST_MS) { them = null; patch.forget() }
        val motion = if (cut) null else moved?.motion
        if (motion != null) them = them?.let { at ->
            SubjectTrack.moved(Box(at.x / w, at.y / h, at.w / w, at.h / h), motion).let { at.copy(x = it.x * w, y = it.y * h, w = it.w * w, h = it.h * h) }
        }

        val was = them
        val lost = was == null || t - heldAt > LOST_AFTER_MS
        var found: List<Box> = emptyList()
        var looked = false
        var searched = false
        if (cut || t - started <= SubjectTrack.START_MS || t - fullAt >= FULL_EVERY_MS) {
            found = full(t); looked = true; searched = true
        } else if (lost) {
            found = sweep(); looked = true
        } else if (t - windowAt >= WINDOW_EVERY_MS) {
            found = one(was!!); windowAt = t; looked = true
        }
        found = faced(signed(found, picture))
        var mine = if (looked) pick(found, t) else null

        var guessed: Box? = null
        val at = them
        if (mine == null && at != null && picture != null && t - seenAt <= HOLD_MS) {
            patch.find(picture, at)?.let { (box, _) ->
                them = box; heldAt = t
                guessed = box.copy(sig = Signature.of(picture, box), tracked = true, head = at.head?.let { box.cx + (it - at.cx) * box.w / at.w })
            }
        }
        // the close look missed them and the picture doesn't say: the whole of it, at once
        if (mine == null && guessed == null && looked && !searched && was != null && !lost) {
            found = faced(signed(full(t), picture))
            mine = pick(found, t)
        }
        if (mine != null) follow(mine, t, picture)
        else if (looked && (person == null)) begin(found, t, picture)

        return Look(t, (found + listOfNotNull(guessed)).map { b ->
            val x = (b.x / w).coerceIn(0.0, 1.0)
            val y = (b.y / h).coerceIn(0.0, 1.0)
            b.copy(x = x, y = y, w = (b.w / w).coerceIn(0.0, 1.0 - x), h = (b.h / h).coerceIn(0.0, 1.0 - y), head = b.head?.let { (it / w).coerceIn(0.0, 1.0) }, sig = b.sig.takeIf { b.tracked || b.score >= SIGNED })
        }, cut, motion, faded)
    }

    private fun apart(a: IntArray, b: IntArray) = if (a.size != b.size || a.isEmpty()) 0 else a.indices.sumOf { abs(a[it] - b[it]) } / a.size

    private fun signed(found: List<Box>, picture: Picture?) = if (picture == null) found else found.map { if (it.sig != null) it else it.copy(sig = Signature.of(picture, it)) }

    /** A box this near is wider than an upright crop, and its middle may be an arm: their face says where they are. */
    private fun faced(found: List<Box>) = if (face == null) found else found.map { b ->
        // near, or an arm held out: in both the middle of the box may not be them
        if (!(b.h >= NEAR_TALL * h && b.w >= NEAR_WIDE * w) && !(b.h >= ARM_TALL * h && b.w >= ARM_WIDE * b.h && b.score >= SubjectTrack.START_SCORE)) return@map b
        val part = intArrayOf(b.x.toInt().coerceIn(0, w - 2), b.y.toInt().coerceIn(0, h - 2), 0, 0)
        part[2] = b.w.toInt().coerceIn(2, w - part[0])
        part[3] = (b.h * 0.75).toInt().coerceIn(2, h - part[1])
        val there = face.invoke(part).maxByOrNull { it.score * it.w * it.h } ?: return@map b
        b.copy(head = part[0] + there.x + there.w / 2)
    }

    private fun follow(b: Box, t: Long, picture: Picture?) {
        them = b; seenAt = t; heldAt = t
        if (b.score < SubjectTrack.START_SCORE) return
        val s = b.sig
        val m = model
        if (s != null) {
            if (m == null) model = s
            else if (m.like(s) >= SubjectTrack.SOME_LIKE) model = m.mix(s, LEARN)
        }
        if (picture != null) patch.learn(picture, b)
    }

    /** Which of [found] is the one followed: near where they were and not unlike them, or, anywhere, clearly like them. */
    private fun pick(found: List<Box>, t: Long): Box? {
        val was = them
        val m = model
        fun alike(b: Box) = if (m == null || b.sig == null) null else m.like(b.sig)
        if (was != null) {
            val gate = SubjectTrack.GATE + SubjectTrack.GATE_PER_S * (t - seenAt) / 1000.0
            val near = found.mapNotNull { b ->
                if (max(b.h, was.h) / max(1.0, min(b.h, was.h)) > SubjectTrack.SIZE_GATE) return@mapNotNull null
                val d = hypot(b.cx - was.cx, b.cy - was.cy) / max(was.h, 0.1 * h)
                val a = alike(b)
                if (d > gate || (a != null && a < SubjectTrack.NEAR_LIKE)) null else b to d + (1 - (a ?: SubjectTrack.UNTOLD)) + 0.5 * (1 - b.score)
            }.minByOrNull { it.second }?.first
            if (near != null) return near
        }
        return found.filter { it.score >= SubjectTrack.START_SCORE }.mapNotNull { b -> alike(b)?.let { b to it } }
            .filter { it.second >= SubjectTrack.SAME_LIKE }.maxByOrNull { it.second }?.first
    }

    /** Nobody of theirs: the most prominent is followed, until the path is worked out over the whole. */
    private fun begin(found: List<Box>, t: Long, picture: Picture?) {
        if (them != null && t - started > SubjectTrack.START_MS) return
        val best = found.filter { it.score >= SubjectTrack.START_SCORE }
            .maxByOrNull { it.w * it.h * (1 - abs((it.x + it.w / 2) / w - 0.5)) } ?: return
        patch.forget()
        follow(best, t, picture)
    }

    private fun full(t: Long): List<Box> {
        fullAt = t
        windowAt = t
        val found = ArrayList(run(intArrayOf(0, 0, w, h)))
        // the followed one filling much of the frame needs no closer look; a small figure far off does
        val at = them
        val large = if (at != null) at.h >= 0.5 * h && found.any { it.h >= 0.5 * h && it.score >= 0.5 && hypot(it.cx - at.cx, it.cy - at.cy) < at.h / 2 }
            else found.any { it.h >= 0.5 * h && it.score >= 0.5 }
        if (!large) for (tile in tiles(w, h)) found += run(tile).filter { !cutByTile(it, tile, w, h) }
        return merge(found)
    }

    /** Lost: one part of the picture a look, round and round, each closer than the whole. */
    private fun sweep(): List<Box> {
        val parts = listOf(intArrayOf(0, 0, w, h)) + tiles(w, h) + close(w, h)
        val part = parts[swept++ % parts.size]
        return merge(run(part).filter { !cutByTile(it, part, w, h) })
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

    companion object {
        const val FULL_EVERY_MS = 1000L
        /** how often the square round the followed one is looked at; the picture fills in between */
        const val WINDOW_EVERY_MS = 200L
        private const val LOST_AFTER_MS = 500L
        /** how long the picture alone may carry them */
        private const val HOLD_MS = 1500L
        private const val LEARN = 0.08
        private const val NEAR_TALL = 0.6
        private const val NEAR_WIDE = 0.28
        private const val ARM_TALL = 0.4
        private const val ARM_WIDE = 0.55
        /** finds less sure than this are kept without a signature */
        private const val SIGNED = 0.2
        /** the grey values of the small picture that tells a cut: a change of this much on average is one */
        const val CUT_CHANGE = 28
        /** ... or this much left over in each block after the camera's movement, with some change of the whole */
        const val CUT_LEFT = 22
        /** a person, in their own heights, can move this far each way between two looks (about two heights a second) */
        const val REACH = 0.5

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

        /** Smaller squares over all of the picture, overlapping: someone tiny or half hidden is larger in them. */
        fun close(w: Int, h: Int): List<IntArray> {
            val side = min(w, h) * 2 / 3
            fun places(length: Int): List<Int> {
                val n = (length - side + side * 4 / 5 - 1) / (side * 4 / 5) + 1
                return if (n <= 1) listOf(0) else (0 until n).map { it * (length - side) / (n - 1) }
            }
            return places(h).flatMap { y -> places(w).map { x -> intArrayOf(x, y, side, side) } }
        }

        /** A box ending at a tile's inner edge is part of someone; the other looks have them whole. */
        fun cutByTile(b: Box, tile: IntArray, w: Int, h: Int): Boolean {
            val left = tile[0]; val top = tile[1]; val tw = tile[2]; val th = tile[3]
            return (left > 0 && b.x <= left + 2) || (left + tw < w && b.x + b.w >= left + tw - 2) ||
                (top > 0 && b.y <= top + 2) || (top + th < h && b.y + b.h >= top + th - 2)
        }

        /** One box a person, the surest first: a second box mostly inside one of about its height is a part of them. */
        fun merge(found: List<Box>): List<Box> {
            val out = ArrayList<Box>()
            for (b in found.sortedByDescending { it.score }) {
                val same = out.any { a ->
                    val iw = min(a.x + a.w, b.x + b.w) - max(a.x, b.x)
                    val ih = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
                    if (iw <= 0 || ih <= 0) false else {
                        val both = iw * ih
                        both / (a.w * a.h + b.w * b.h - both) > 0.5 ||
                            (both / min(a.w * a.h, b.w * b.h) > 0.65 && max(a.h, b.h) < 1.3 * min(a.h, b.h))
                    }
                }
                if (!same) out += b
            }
            return out
        }
    }
}
