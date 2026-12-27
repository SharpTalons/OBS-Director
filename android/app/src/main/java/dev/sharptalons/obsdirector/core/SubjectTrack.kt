package dev.sharptalons.obsdirector.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/*
 * Subject tracking, the maths only: which of the people found is the one to follow, and where the
 * crop goes so that they stay in frame when the canvas is filled. No Android in here.
 *
 * The browser version (src/web/track.js) does the same sums with the same numbers: change both.
 */
object SubjectTrack {
    /** A person found, in fractions (0..1) of the picture, from its top left. */
    data class Box(val x: Double, val y: Double, val w: Double, val h: Double, val score: Double = 1.0) {
        val cx get() = x + w / 2
        val cy get() = y + h / 2
    }

    /** One look at the video: everyone found at [t] ms. */
    data class Look(val t: Long, val boxes: List<Box>)

    /** The person the user touched: at [t] ms, at ([x], [y]) of the picture. */
    data class Tap(val t: Long, val x: Double, val y: Double)

    /** A stretch of one shot (between two picture cuts) and where the subject was seen in it. */
    data class Shot(val fromMs: Long, val toMs: Long, val seen: List<Pair<Long, Box>>)

    // linking people from look to look
    const val LOST_MS = 2000L          // longer unseen than this is a loss
    const val GATE = 0.8               // how far (in their own heights) a person may be from where expected
    const val GATE_PER_S = 0.6         // ... and how much further for each second unseen
    const val SIZE_GATE = 2.0          // the same person's height changes less than this
    const val START_MS = 1000L         // the subject is picked over the first second
    // a picture cut: nothing is near anything that was there before
    const val CUT_NEAR = 0.7           // in heights
    const val CUT_NEAR_MIN = 0.15      // in picture heights
    const val CUT_SIZE = 1.8
    // the crop's path
    const val MARGIN = 0.08            // of the crop: room to spare round head and shoulders
    const val DEAD = 0.05              // of the crop: swaying this far doesn't move it
    const val STEP_MS = 50L            // the path's own samples
    const val STILL_MS = 1500L         // standing at least this long holds the crop dead still
    const val STILL_DRIFT = 0.6        // of DEAD: more drift than this between halves is walking
    const val SMOOTH_R = 10            // samples each side in the smoothing
    const val SMOOTH_PASSES = 2
    const val GLIDE_MS = 1000L         // the way over to where they come back takes at least this long
    const val GLIDE_SPEED = 0.5        // ... and longer, so that it is never quicker than this (picture widths or heights a second)

    // --- who ---

    private class Walker(var box: Box, var t: Long, val born: Long) {
        var vx = 0.0
        var vy = 0.0
    }

    private fun iou(a: Box, b: Box): Double {
        val w = min(a.x + a.w, b.x + b.w) - max(a.x, b.x)
        val h = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
        if (w <= 0 || h <= 0) return 0.0
        return w * h / (a.w * a.h + b.w * b.h - w * h)
    }

    /** Distance between two middles, in picture heights. */
    private fun apart(a: Box, b: Box, aspect: Double) = hypot((a.cx - b.cx) * aspect, a.cy - b.cy)

    private fun ratio(a: Box, b: Box) = max(a.h, b.h) / max(1e-6, min(a.h, b.h))

    private fun near(a: Box, b: Box, aspect: Double) =
        ratio(a, b) < CUT_SIZE && (iou(a, b) > 0.05 || apart(a, b, aspect) < max(CUT_NEAR * max(a.h, b.h), CUT_NEAR_MIN))

    /** The looks split where the picture cuts: all of this look and the next are away from all just before. */
    private fun shots(looks: List<Look>, aspect: Double): List<List<Look>> {
        val out = ArrayList<List<Look>>()
        var from = 0
        val before = ArrayList<Look>() // the last second's looks with someone in them
        for (i in looks.indices) {
            val l = looks[i]
            if (l.boxes.isEmpty()) continue
            before.removeAll { l.t - it.t > START_MS }
            val old = before.flatMap { it.boxes }
            fun jumped(x: Look) = x.boxes.none { b -> old.any { near(it, b, aspect) } }
            val next = looks.getOrNull(i + 1)
            if (old.isNotEmpty() && jumped(l) && (next == null || next.boxes.isEmpty() || jumped(next))) {
                out += looks.subList(from, i)
                from = i
                before.clear()
            }
            before += l
        }
        out += looks.subList(from, looks.size)
        return out
    }

    private fun prominence(b: Box) = b.w * b.h * (1 - abs(b.cx - 0.5))

    /**
     * Follows one person through [looks] (in either direction of time). Everyone is linked at once,
     * so someone crossing keeps their own track and doesn't take over the subject's.
     * [start] picks the subject in the first look; null picks the biggest, most central one.
     */
    private fun follow(looks: List<Look>, aspect: Double, start: Box?): List<Pair<Long, Box>> {
        val walkers = ArrayList<Walker>()
        // for each look, who was matched to what
        val matched = ArrayList<List<Pair<Walker, Box>>>(looks.size)
        for (l in looks) {
            walkers.removeAll { abs(l.t - it.t) > LOST_MS }
            val pairs = ArrayList<Triple<Double, Int, Int>>()
            for ((wi, p) in walkers.withIndex()) {
                val dt = abs(l.t - p.t) / 1000.0
                val ahead = min(dt, 1.0)
                val want = p.box.copy(x = p.box.x + p.vx * ahead, y = p.box.y + p.vy * ahead)
                for ((bi, b) in l.boxes.withIndex()) {
                    val d = apart(want, b, aspect) / max(p.box.h, 0.1)
                    if (d > GATE + GATE_PER_S * dt || ratio(p.box, b) > SIZE_GATE) continue
                    pairs += Triple(d + abs(ln(b.h / p.box.h)) + (1 - iou(want, b)), wi, bi)
                }
            }
            pairs.sortWith(compareBy({ it.first }, { it.second }, { it.third }))
            val usedW = HashSet<Int>()
            val usedB = HashSet<Int>()
            val now = ArrayList<Pair<Walker, Box>>()
            for ((_, wi, bi) in pairs) {
                if (wi in usedW || bi in usedB) continue
                usedW += wi
                usedB += bi
                val p = walkers[wi]
                val b = l.boxes[bi]
                val dt = abs(l.t - p.t) / 1000.0
                if (dt > 0) {
                    p.vx = 0.5 * p.vx + 0.5 * (b.cx - p.box.cx) / dt
                    p.vy = 0.5 * p.vy + 0.5 * (b.cy - p.box.cy) / dt
                }
                p.box = b
                p.t = l.t
                now += p to b
            }
            for ((bi, b) in l.boxes.withIndex()) if (bi !in usedB) {
                val p = Walker(b, l.t, l.t)
                walkers += p
                now += p to b
            }
            matched += now
        }

        val first = looks.indexOfFirst { it.boxes.isNotEmpty() }
        if (first < 0) return emptyList()
        var who: Walker = if (start != null) {
            matched[first].first { it.second === start }.first
        } else {
            val sum = LinkedHashMap<Walker, Double>()
            var i = first
            while (i < looks.size && abs(looks[i].t - looks[first].t) <= START_MS) {
                for ((p, b) in matched[i]) sum[p] = (sum[p] ?: 0.0) + prominence(b)
                i++
            }
            sum.entries.maxByOrNull { it.value }!!.key
        }

        // if the chosen one only appears a little later in that second, the track starts there
        val out = ArrayList<Pair<Long, Box>>()
        var last: Box? = null
        var lastT = 0L
        for (i in first until looks.size) {
            val t = looks[i].t
            var mine = matched[i].firstOrNull { it.first === who }?.second
            val had = last
            if (mine == null && had != null) {
                val gap = abs(t - lastT)
                val best = matched[i]
                    // within the loss, only someone who has just appeared can be the subject again
                    .filter { (p, b) ->
                        ratio(had, b) <= SIZE_GATE && (gap > LOST_MS ||
                            (abs(p.born - lastT) > 0 && abs(p.born - looks[first].t) > abs(lastT - looks[first].t) &&
                                apart(had, b, aspect) / max(had.h, 0.1) <= 1.5 + gap / 1000.0))
                    }
                    .minByOrNull { (_, b) -> apart(had, b, aspect) / max(had.h, 0.1) + abs(ln(b.h / had.h)) }
                if (best != null) {
                    who = best.first
                    mine = best.second
                }
            }
            if (mine != null) {
                out += t to mine
                last = mine
                lastT = t
            }
        }
        return out
    }

    /**
     * The subject in each shot of a video [durationMs] long whose picture is [aspect] (width/height).
     * With [tap], the person there is followed both ways within that shot.
     */
    fun subject(looks: List<Look>, aspect: Double, durationMs: Long, tap: Tap? = null): List<Shot> {
        val parts = shots(looks.sortedBy { it.t }, aspect)
        val starts = parts.mapIndexed { i, p -> if (i == 0) 0L else (parts[i - 1].last().t + p.first().t) / 2 }
        return parts.mapIndexed { i, part ->
            val from = starts[i]
            val to = if (i + 1 < parts.size) starts[i + 1] else max(durationMs, from)
            var seen: List<Pair<Long, Box>>? = null
            if (tap != null && tap.t >= from && (tap.t < to || i == parts.lastIndex)) {
                val at = part.indices.filter { part[it].boxes.isNotEmpty() }.minByOrNull { abs(part[it].t - tap.t) }
                if (at != null) {
                    val boxes = part[at].boxes
                    val inside = boxes.filter { tap.x >= it.x && tap.x <= it.x + it.w && tap.y >= it.y && tap.y <= it.y + it.h }
                    val chosen = inside.minByOrNull { it.w * it.h }
                        ?: boxes.minByOrNull { hypot((it.cx - tap.x) * aspect, it.cy - tap.y) }!!
                    val on = follow(part.subList(at, part.size), aspect, chosen)
                    val back = follow(part.subList(0, at + 1).asReversed(), aspect, chosen)
                    seen = back.asReversed().filter { it.first < part[at].t } + on
                }
            }
            Shot(from, to, seen ?: follow(part, aspect, null))
        }
    }

    // --- where ---

    /** The crop's middle over time. [cropW] and [cropH] are its size in fractions of the picture. */
    class Path(
        val cropW: Double,
        val cropH: Double,
        /** the stretches (ms) where nobody was found for more than [LOST_MS] */
        val lost: List<LongRange>,
        private val parts: List<Part>,
    ) {
        class Part(val fromMs: Long, val toMs: Long, val times: LongArray, val x: DoubleArray, val y: DoubleArray)

        /** When the path jumps: the picture cuts. */
        val cuts: List<Long> get() = parts.drop(1).map { it.fromMs }

        private fun part(t: Long): Part {
            var a = 0
            var b = parts.lastIndex
            while (a < b) {
                val m = (a + b + 1) / 2
                if (parts[m].fromMs <= t) a = m else b = m - 1
            }
            return parts[a]
        }

        private fun read(p: Part, v: DoubleArray, t: Long): Double {
            val times = p.times
            if (t <= times[0]) return v[0]
            if (t >= times.last()) return v.last()
            val i = ((t - p.fromMs) / STEP_MS).toInt().coerceAtMost(times.size - 2)
            val f = (t - times[i]).toDouble() / (times[i + 1] - times[i])
            return v[i] + (v[i + 1] - v[i]) * f
        }

        /** The crop's middle across the picture at [t] ms, 0..1. */
        fun x(t: Long): Double = part(t).let { read(it, it.x, t) }

        /** The crop's middle down the picture at [t] ms, 0..1. */
        fun y(t: Long): Double = part(t).let { read(it, it.y, t) }
    }

    /** The share of the picture's width and height that filling a [canvasAspect] canvas keeps. */
    fun cropSize(pictureW: Int, pictureH: Int, canvasAspect: Double): Pair<Double, Double> {
        val a = pictureW.toDouble() / pictureH
        return min(1.0, canvasAspect / a) to min(1.0, a / canvasAspect)
    }

    fun path(looks: List<Look>, pictureW: Int, pictureH: Int, canvasAspect: Double, durationMs: Long, tap: Tap? = null): Path =
        path(subject(looks, pictureW.toDouble() / pictureH, durationMs, tap), pictureW, pictureH, canvasAspect)

    fun path(shots: List<Shot>, pictureW: Int, pictureH: Int, canvasAspect: Double): Path {
        val (cw, ch) = cropSize(pictureW, pictureH, canvasAspect)
        val lost = ArrayList<LongRange>()
        fun lose(from: Long, to: Long) {
            if (to - from <= LOST_MS) return
            val last = lost.lastOrNull()
            if (last != null && last.last >= from) lost[lost.lastIndex] = last.first..to else lost += from..to
        }
        for (s in shots) {
            if (s.seen.isEmpty()) lose(s.fromMs, s.toMs) else {
                lose(s.fromMs, s.seen.first().first)
                for (i in 1 until s.seen.size) lose(s.seen[i - 1].first, s.seen[i].first)
                lose(s.seen.last().first, s.toMs)
            }
        }
        var lastX = 0.5
        var lastY = 0.5
        val parts = shots.map { s ->
            val n = ceil((s.toMs - s.fromMs).toDouble() / STEP_MS).toInt() + 1
            val times = LongArray(n) { min(s.fromMs + it * STEP_MS, s.toMs) }
            val x = axis(s, times, cw, lastX, across = true)
            val y = axis(s, times, ch, lastY, across = false)
            lastX = x.last()
            lastY = y.last()
            Path.Part(s.fromMs, s.toMs, times, x, y)
        }
        return Path(cw, ch, lost, parts)
    }

    /**
     * One direction of one shot's path. [size] is the crop's share of the picture that way. Where the person is lost, the crop
     * stays where they were and then goes over to where they come back, so that it is there when they are: each stretch they
     * are seen in is worked out on its own, and the way from one to the next is laid between.
     */
    private fun axis(s: Shot, times: LongArray, size: Double, before: Double, across: Boolean): DoubleArray {
        val n = times.size
        if (size >= 1.0 - 1e-9) return DoubleArray(n) { 0.5 }
        val low = size / 2
        val high = 1 - size / 2
        if (s.seen.isEmpty()) return DoubleArray(n) { before.coerceIn(low, high) }

        // the stretches without a loss between their sightings
        val runs = ArrayList<List<Pair<Long, Box>>>()
        var from = 0
        for (i in 1..s.seen.size) if (i == s.seen.size || s.seen[i].first - s.seen[i - 1].first > LOST_MS) {
            runs += s.seen.subList(from, i)
            from = i
        }
        val out = DoubleArray(n)
        var end = -1 // the last sample laid
        for ((k, run) in runs.withIndex()) {
            val first = run.first().first
            val last = run.last().first
            // the samples of this run: from the one at or before the first sighting to the one at or after the last
            var a = if (k == 0 && first - s.fromMs <= LOST_MS) 0 else ((first - s.fromMs) / STEP_MS).toInt().coerceIn(0, n - 1)
            val b = if (k == runs.lastIndex && s.toMs - last <= LOST_MS) n - 1
                else ceil((last - s.fromMs).toDouble() / STEP_MS).toInt().coerceIn(a, n - 1)
            a = a.coerceAtLeast(end + 1).coerceAtMost(b)
            val here = follow(run, times.copyOfRange(a, b + 1), size, across)
            if (end < 0) out.fill(here[0], 0, a) else glide(out, times, end, a, here[0])
            here.copyInto(out, a)
            end = b
        }
        out.fill(out[end], end + 1, n)
        return out
    }

    /** From the sample [from] to the sample [to], where the crop is at [value]: still, then over, easing in and out. */
    private fun glide(out: DoubleArray, times: LongArray, from: Int, to: Int, value: Double) {
        if (to <= from + 1) return
        val was = out[from]
        // (an eased way is 1.5 times as quick at its middle as on average)
        val takes = max(GLIDE_MS.toDouble(), 1500.0 * abs(value - was) / GLIDE_SPEED).coerceAtMost((times[to] - times[from]).toDouble())
        for (i in from + 1 until to) {
            val u = ((times[i] - (times[to] - takes)) / takes).coerceIn(0.0, 1.0)
            out[i] = was + (value - was) * u * u * (3 - 2 * u)
        }
    }

    /** The path through [times] while the person is seen ([seen], with no loss in it). */
    private fun follow(seen: List<Pair<Long, Box>>, times: LongArray, size: Double, across: Boolean): DoubleArray {
        val n = times.size
        val low = size / 2
        val high = 1 - size / 2

        // where the middle may be with this box in the picture: head and shoulders inside, with room
        fun bounds(b: Box, out: DoubleArray) {
            val from = if (across) b.x + 0.2 * b.w else b.y
            val to = if (across) b.x + 0.8 * b.w else b.y + b.h / 3
            var lo = to + MARGIN * size - size / 2
            var hi = from - MARGIN * size + size / 2
            if (lo > hi) {
                // too big for the crop: the middle across, the top of the head downwards
                val m = if (across) (from + to) / 2 else hi
                lo = m
                hi = m
            }
            out[0] = lo.coerceIn(low, high)
            out[1] = hi.coerceIn(low, high)
        }

        // the box at any moment: evenly between the looks; held where it was through a loss
        var at = 0
        fun boxAt(t: Long): Box {
            while (at + 1 < seen.size && seen[at + 1].first <= t) at++
            val (ta, a) = seen[at]
            if (t <= ta || at + 1 >= seen.size) return a
            val (tb, b) = seen[at + 1]
            val f = (t - ta).toDouble() / (tb - ta)
            return Box(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.w + (b.w - a.w) * f, a.h + (b.h - a.h) * f, a.score)
        }
        val hardLo = DoubleArray(n) { low }
        val hardHi = DoubleArray(n) { high }
        val softLo = DoubleArray(n)
        val softHi = DoubleArray(n)
        val aim = DoubleArray(n)
        val two = DoubleArray(2)
        var k = 0 // the next sighting not yet passed
        for (i in 0 until n) {
            val t = times[i]
            val b = boxAt(t)
            bounds(b, two)
            val lo = two[0]
            val hi = two[1]
            // this sample's limits also hold for the steps on each side of it
            hardLo[i] = max(hardLo[i], lo)
            hardHi[i] = min(hardHi[i], hi)
            if (i > 0) { hardLo[i - 1] = max(hardLo[i - 1], lo); hardHi[i - 1] = min(hardHi[i - 1], hi) }
            if (i + 1 < n) { hardLo[i + 1] = max(hardLo[i + 1], lo); hardHi[i + 1] = min(hardHi[i + 1], hi) }
            // a sighting between two samples limits both
            while (k < seen.size && seen[k].first <= t) {
                if (i > 0 && seen[k].first > times[i - 1]) {
                    bounds(seen[k].second, two)
                    for (j in i - 1..i) { hardLo[j] = max(hardLo[j], two[0]); hardHi[j] = min(hardHi[j], two[1]) }
                }
                k++
            }
            aim[i] = (if (across) b.cx else b.cy).coerceIn(low, high).coerceIn(lo, hi)
            softLo[i] = max(lo, aim[i] - DEAD * size)
            softHi[i] = min(hi, aim[i] + DEAD * size)
        }
        for (i in 0 until n) {
            if (hardLo[i] > hardHi[i]) {
                val m = (hardLo[i] + hardHi[i]) / 2
                hardLo[i] = m
                hardHi[i] = m
            }
            softLo[i] = softLo[i].coerceIn(hardLo[i], hardHi[i])
            softHi[i] = softHi[i].coerceIn(hardLo[i], hardHi[i])
        }

        holdStill(softLo, softHi, aim, DEAD * size)
        var path = taut(softLo, softHi)
        repeat(SMOOTH_PASSES) {
            path = smooth(smooth(path))
            for (i in 0 until n) path[i] = path[i].coerceIn(hardLo[i], hardHi[i])
        }
        return path
    }

    /** Where the person stands about for a while, narrows the way to one value: the crop doesn't stir. */
    private fun holdStill(lo: DoubleArray, hi: DoubleArray, aim: DoubleArray, dead: Double) {
        val n = lo.size
        var i = 0
        while (i < n) {
            var a = lo[i]
            var b = hi[i]
            var j = i + 1
            while (j < n && max(a, lo[j]) <= min(b, hi[j])) {
                a = max(a, lo[j])
                b = min(b, hi[j])
                j++
            }
            // a run as long as the whole shot is still however short
            if ((j - i) * STEP_MS >= STILL_MS || (i == 0 && j == n)) {
                val half = (j - i) / 2
                var first = 0.0
                var second = 0.0
                for (m in 0 until half) {
                    first += aim[i + m]
                    second += aim[j - half + m]
                }
                if (half == 0 || abs(second - first) / half <= STILL_DRIFT * dead) {
                    val sorted = aim.copyOfRange(i, j).also { it.sort() }
                    val v = sorted[sorted.size / 2].coerceIn(a, b)
                    for (m in i until j) { lo[m] = v; hi[m] = v }
                }
            }
            i = j
        }
    }

    /** The shortest way through the tube [lo]..[hi]: straight wherever it can be, turning only at its sides. */
    private fun taut(lo: DoubleArray, hi: DoubleArray): DoubleArray {
        val n = lo.size
        val out = DoubleArray(n)
        // the start: level for as long as one value fits
        var a = lo[0]
        var b = hi[0]
        var aAt = 0
        var bAt = 0
        var j = 1
        while (j < n && lo[j] <= b && hi[j] >= a) {
            if (lo[j] >= a) { a = lo[j]; aAt = j }
            if (hi[j] <= b) { b = hi[j]; bAt = j }
            j++
        }
        var i0: Int
        var y0: Double
        if (j == n) {
            out.fill((a + b) / 2)
            return out
        } else if (lo[j] > b) {
            i0 = bAt
            y0 = b
        } else {
            i0 = aAt
            y0 = a
        }
        out.fill(y0, 0, i0 + 1)
        fun line(to: Int, slope: Double) {
            for (m in i0 + 1..to) out[m] = y0 + slope * (m - i0)
        }
        while (i0 < n - 1) {
            var sMin = Double.NEGATIVE_INFINITY
            var sMax = Double.POSITIVE_INFINITY
            var minAt = i0
            var maxAt = i0
            var turned = false
            j = i0 + 1
            while (j < n) {
                val down = (lo[j] - y0) / (j - i0)
                val up = (hi[j] - y0) / (j - i0)
                if (down > sMax) { // must climb more than allowed so far: turn at the roof
                    line(maxAt, sMax)
                    i0 = maxAt
                    y0 = hi[maxAt]
                    turned = true
                    break
                }
                if (up < sMin) {
                    line(minAt, sMin)
                    i0 = minAt
                    y0 = lo[minAt]
                    turned = true
                    break
                }
                if (down >= sMin) { sMin = down; minAt = j }
                if (up <= sMax) { sMax = up; maxAt = j }
                j++
            }
            if (!turned) {
                line(n - 1, max(sMin, min(sMax, 0.0)))
                break
            }
        }
        return out
    }

    private fun smooth(v: DoubleArray): DoubleArray {
        val n = v.size
        return DoubleArray(n) { i ->
            val here = v[i]
            var sum = 0.0 // of differences, so that a level stretch stays exactly level
            for (j in i - SMOOTH_R..i + SMOOTH_R) sum += v[j.coerceIn(0, n - 1)] - here
            here + sum / (2 * SMOOTH_R + 1)
        }
    }

    /**
     * The frame's transform (in its own -1..1 units, up positive) that shows the crop of size
     * [cropW]x[cropH] with its middle at ([x], [y]): shift by the first two, then scale by the others.
     */
    fun frameTransform(cropW: Double, cropH: Double, x: Double, y: Double): DoubleArray =
        doubleArrayOf(1 - 2 * x, 2 * y - 1, 1 / cropW, 1 / cropH)
}
