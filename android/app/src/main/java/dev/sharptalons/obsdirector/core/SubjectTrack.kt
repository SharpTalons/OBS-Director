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
 * The browser version (src/web/track.js) is behind this one: the phone links people by what they look like and by the
 * camera's movement, the browser does not yet. The crop's path is still the same sums with the same numbers.
 */
object SubjectTrack {
    /**
     * A person found, in fractions (0..1) of the picture, from its top left. [sig] is what they look like; [tracked]: not a
     * find of the detector's but where the picture itself says they went. [head]: across the picture where their face is,
     * known for someone so near that their box is wider than an upright crop.
     */
    data class Box(val x: Double, val y: Double, val w: Double, val h: Double, val score: Double = 1.0, val sig: Signature? = null, val tracked: Boolean = false, val head: Double? = null) {
        val cx get() = x + w / 2
        val cy get() = y + h / 2
    }

    /** The camera since the last look: a point p of the picture went to (p - ½) · [s] + ½ + ([dx], [dy]). */
    data class Motion(val dx: Double, val dy: Double, val s: Double)

    /**
     * One look at the video: everyone found at [t] ms. [cut]: the picture cut just before it; null in looks that say nothing
     * about the picture, and then a cut is told from the people. [faded]: this look is where a cross-fade was noticed to be
     * over, and the picture changed at that earlier time.
     */
    data class Look(val t: Long, val boxes: List<Box>, val cut: Boolean? = null, val motion: Motion? = null, val faded: Long? = null)

    /** The person the user touched: at [t] ms, at ([x], [y]) of the picture. */
    data class Tap(val t: Long, val x: Double, val y: Double)

    /** A stretch of one shot (between two picture cuts) and where the subject was seen in it. */
    data class Shot(val fromMs: Long, val toMs: Long, val seen: List<Pair<Long, Box>>)

    // linking people from look to look
    const val LOST_MS = 2000L          // longer unseen than this is a loss
    const val GATE = 0.8               // how far (in their own heights) a person may be from where expected
    const val GATE_PER_S = 0.6         // ... and how much further for each second unseen
    const val SIZE_GATE = 2.0          // the same person's height changes less than this
    const val STEP_GATE = 0.3          // between looks close in time: this far, in heights
    const val STEP_GATE_PER_S = 1.5    // ... and this much more for each second between them
    const val START_MS = 1000L         // whoever is there in the first second counts for more
    const val START_SCORE = 0.4        // a find this sure starts someone; a weaker one only goes on with them
    // looking alike (Signature.like)
    const val UNTOLD = 0.55            // one of the two can't be told
    const val UNLIKE = 0.5             // below this a find is not the one being followed, unless it covers them
    const val NEAR_LIKE = 0.6          // enough for going on where they left off
    const val SAME_LIKE = 0.8          // enough for the same person anywhere
    const val TAPPED_LIKE = 0.78       // ... when a tap chose them
    const val SOME_LIKE = 0.65         // enough in a new shot when nothing else is better
    const val MARGIN_LIKE = 0.03       // this much more like somebody else: it is somebody else
    const val PROMINENT = 0.03         // how much being large and central counts beside looking alike
    const val SHOT_LIKE = 0.78         // enough for coming back within the same shot
    const val WEAK_OVER = 0.5          // how much a weak find must cover where they are expected (intersection over union)
    const val WEAK_SIZE = 1.3          // ... and how like in height; also what "the same size" is
    const val FAR_MORE = 3.0           // this much more of the video (size and time together) is far more substantial
    const val ABOUT_LIKE = 0.1         // about as good a match
    const val SAME_PLACE = 0.3         // in heights
    const val NEXT_MS = 1200L          // about a second
    const val SHARED_MS = 300L         // one person can't be two for longer than this
    const val KEPT_LOOKS = 12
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

    /** [b] where the camera's movement takes it. */
    fun moved(b: Box, m: Motion): Box = b.copy(x = (b.cx - 0.5) * m.s + 0.5 + m.dx - b.w * m.s / 2, y = (b.cy - 0.5) * m.s + 0.5 + m.dy - b.h * m.s / 2, w = b.w * m.s, h = b.h * m.s,
        head = b.head?.let { (it - 0.5) * m.s + 0.5 + m.dx })

    /**
     * How alike two looks are. Looks that never had signatures (made without the picture) are all alike; one that can't be
     * told beside one that can is neither.
     */
    private fun like(a: Signature?, b: Signature?): Double = if (a == null) { if (b == null) 1.0 else UNTOLD } else if (b == null) UNTOLD else a.like(b)

    /**
     * The looks split where the picture cuts. Each look says whether it did; in looks that don't say, it is where all of this
     * look and the next are away from all just before.
     */
    private fun shots(looks: List<Look>, aspect: Double): List<List<Look>> {
        val out = ArrayList<List<Look>>()
        var from = 0
        val before = ArrayList<Look>() // the last second's looks with someone in them
        val fades = looks.mapNotNull { it.faded }.sorted()
        var fade = 0
        for (i in looks.indices) {
            val l = looks[i]
            var faded = false
            while (fade < fades.size && l.t >= fades[fade]) { fade++; faded = true }
            if ((l.cut == true || faded) && i > from) {
                out += looks.subList(from, i)
                from = i
                before.clear()
            }
            if (l.boxes.isEmpty() || l.cut != null) continue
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

    /** One person followed from look to look without a break, in one shot. */
    private class Piece(val shot: Int) {
        val seen = ArrayList<Pair<Long, Box>>()
        var finds = 0
        var weight = 0.0
        var look: Signature? = null
        private var told = 0
        val from get() = seen.first().first
        val to get() = seen.last().first

        fun add(t: Long, b: Box) {
            seen += t to b
            if (b.tracked) return
            finds++
            weight += prominence(b) * b.score
            val s = b.sig ?: return
            told++
            look = look?.mix(s, max(1.0 / told, 0.03)) ?: s
        }
    }

    private class Walker(var box: Box, var t: Long, val piece: Piece) {
        var vx = 0.0
        var vy = 0.0
    }

    /** Everyone of one shot linked from look to look, so someone crossing keeps their own track. */
    private fun pieces(looks: List<Look>, aspect: Double, shot: Int): List<Piece> {
        val walkers = ArrayList<Walker>()
        val out = ArrayList<Piece>()
        for (l in looks) {
            walkers.removeAll { l.t - it.t > LOST_MS }
            l.motion?.let { m -> walkers.forEach { it.box = moved(it.box, m) } }
            val usedW = HashSet<Walker>()
            val usedB = HashSet<Int>()
            // the detector's finds are linked first; where the picture says someone went only fills in for them
            for (tracked in listOf(false, true)) {
                val pairs = ArrayList<Triple<Double, Int, Int>>()
                for ((wi, p) in walkers.withIndex()) {
                    if (p in usedW) continue
                    val dt = (l.t - p.t) / 1000.0
                    val ahead = min(dt, 1.0)
                    val want = p.box.copy(x = p.box.x + p.vx * ahead, y = p.box.y + p.vy * ahead)
                    for ((bi, b) in l.boxes.withIndex()) {
                        if (b.tracked != tracked || bi in usedB) continue
                        val d = apart(want, b, aspect) / max(p.box.h, 0.1)
                        // (from one look to the next, nobody gets as far as after a loss)
                        if (d > min(GATE + GATE_PER_S * dt, STEP_GATE + STEP_GATE_PER_S * dt) || ratio(p.box, b) > SIZE_GATE) continue
                        val alike = like(p.piece.look, b.sig)
                        val over = iou(want, b)
                        if (alike < UNLIKE && over < 0.5) continue
                        // a weak find only goes on with someone when it is truly where they are expected, and their size
                        if (!b.tracked && b.score < START_SCORE && (over < WEAK_OVER || ratio(p.box, b) > WEAK_SIZE)) continue
                        pairs += Triple(d + abs(ln(b.h / p.box.h)) + (1 - over) + 1.5 * (1 - alike) + 0.5 * (1 - b.score), wi, bi)
                    }
                }
                pairs.sortWith(compareBy({ it.first }, { it.second }, { it.third }))
                for ((_, wi, bi) in pairs) {
                    val p = walkers[wi]
                    if (p in usedW || bi in usedB) continue
                    usedW += p
                    usedB += bi
                    val b = l.boxes[bi]
                    val dt = (l.t - p.t) / 1000.0
                    if (dt > 0) {
                        p.vx = 0.5 * p.vx + 0.5 * (b.cx - p.box.cx) / dt
                        p.vy = 0.5 * p.vy + 0.5 * (b.cy - p.box.cy) / dt
                    }
                    p.box = b
                    // (only the detector keeps someone: the picture alone can't for longer than a loss)
                    if (!b.tracked) p.t = l.t
                    p.piece.add(l.t, b)
                }
            }
            for ((bi, b) in l.boxes.withIndex()) if (bi !in usedB && !b.tracked && b.score >= START_SCORE) {
                val piece = Piece(shot)
                piece.add(l.t, b)
                out += piece
                walkers += Walker(b, l.t, piece)
            }
        }
        return out
    }

    /** The pieces that are the one person, growing from a first one: by going on where one ends, and by looking alike. */
    private class Chosen(private val all: List<Piece>, private val byShot: Map<Int, List<Piece>>, private val aspect: Double) {
        val taken = java.util.TreeMap<Long, Piece>()
        private var seed: Piece? = null
        /** how alike each was when it was taken, and the look it added */
        private val took = HashMap<Piece, Pair<Double, Signature?>>()
        private val looks = ArrayList<Signature?>()
        /** what people seen beside them look like: certainly somebody else */
        private val others = ArrayList<Signature>()

        fun free(p: Piece): Boolean {
            val a = taken.floorEntry(p.from)?.value
            if (a != null && min(a.to, p.to) - p.from > SHARED_MS) return false
            var e = taken.higherEntry(p.from)
            while (e != null && e.key <= p.to) {
                if (min(e.value.to, p.to) - e.key > SHARED_MS) return false
                e = taken.higherEntry(e.key)
            }
            return taken[p.from] == null
        }

        /** How alike [p] looks to the person, as they have been seen so far. */
        fun alike(p: Piece): Double = if (looks.isEmpty()) like(null, p.look) else looks.maxOf { like(it, p.look) }

        /** Whether [p] is more like somebody else than like them. */
        fun another(p: Piece): Boolean {
            val s = p.look ?: return false
            return !goesOn(p) && others.isNotEmpty() && others.maxOf { it.like(s) } > alike(p) + MARGIN_LIKE
        }

        /**
         * Whether [p] starts where one of theirs ends (or ends where it starts): the same place and size, within a second, in
         * the same shot. With the camera moving the place wouldn't be the same, so this only holds while it is still.
         */
        private fun goesOn(p: Piece): Boolean {
            fun same(a: Pair<Long, Box>, b: Pair<Long, Box>) = b.first - a.first in -SHARED_MS..NEXT_MS &&
                ratio(a.second, b.second) < WEAK_SIZE && apart(a.second, b.second, aspect) < SAME_PLACE * a.second.h
            return taken.values.any { c -> c !== p && c.shot == p.shot && (p.from > c.from && same(c.seen.last(), p.seen.first()) || p.to < c.to && same(p.seen.last(), c.seen.first())) }
        }

        /**
         * Where [p] is kept out only by pieces that account for far less of the video, and matches about as well as they did,
         * they are let go for it.
         */
        private fun displaces(p: Piece, alike: Double) {
            val inTheWay = taken.values.filter { min(it.to, p.to) - max(it.from, p.from) > SHARED_MS || it.from == p.from }
            if (inTheWay.isEmpty() || inTheWay.any { it === seed } || p.weight < FAR_MORE * inTheWay.maxOf { it.weight }) return
            if (alike < inTheWay.maxOf { took.getValue(it).first } - ABOUT_LIKE) return
            for (c in inTheWay) {
                taken.remove(c.from)
                took.remove(c)?.second?.let { s -> looks.removeAll { it === s } }
            }
        }

        /** Whoever is beside [p] at the same moment, and apart from them. */
        private fun learnOthers(p: Piece) {
            for (q in byShot[p.shot].orEmpty()) {
                val s = q.look ?: continue
                if (q === p || q.finds < 3 || others.size >= KEPT_LOOKS || min(p.to, q.to) - max(p.from, q.from) <= SHARED_MS) continue
                // a scrap taken for them says nothing against somebody who is in far more of the video
                if (p !== seed && q.weight > FAR_MORE * p.weight) continue
                // somebody who looks just like them can't be told apart by looks
                if (p.look?.let { it.like(s) >= SAME_LIKE } == true) continue
                val mine = p.seen.associate { it }
                if (q.seen.count { (t, b) -> mine[t]?.let { iou(it, b) < 0.1 } == true } >= 3 && others.none { it.like(s) > 0.9 }) others += s
            }
        }

        fun take(first: Piece) {
            val queue = ArrayDeque<Piece>()
            fun put(p: Piece) {
                if (seed == null) seed = p
                val before = alike(p)
                var added: Signature? = null
                taken[p.from] = p
                learnOthers(p)
                // a few different looks of them are kept: from the front, the side, another camera
                val s = p.look
                if ((s != null && p.finds >= 3 || looks.isEmpty()) && looks.size < KEPT_LOOKS && looks.none { like(it, s) > 0.9 }) { looks += s; added = s }
                took[p] = before to added
                queue += p
            }
            put(first)
            while (queue.isNotEmpty()) {
                val c = queue.removeFirst()
                // who goes on where this one ends, and who came before it starts
                for (after in listOf(true, false)) {
                    val best = byShot[c.shot].orEmpty().mapNotNull { p ->
                        val gap = if (after) p.from - c.to else c.from - p.to
                        if (gap < -SHARED_MS || gap > LOST_MS || (if (after) p.from <= c.from else p.to >= c.to) || !free(p)) return@mapNotNull null
                        val here = if (after) c.seen.last().second else c.seen.first().second
                        val there = if (after) p.seen.first().second else p.seen.last().second
                        val d = apart(here, there, aspect) / max(here.h, 0.1)
                        val a = alike(p)
                        if (d > 1.5 + max(0L, gap) / 1000.0 || ratio(here, there) > SIZE_GATE || a < NEAR_LIKE || another(p)) null else p to d + 2 * (1 - a)
                    }.minByOrNull { it.second } ?: continue
                    put(best.first)
                }
            }
        }

        /** Takes in every piece that looks like the person, the most alike first. */
        fun gather(least: Double) {
            // among those about as alike, the one large and in the middle before a figure at the back
            val most = byShot.mapValues { (_, v) -> v.filter { it.finds >= 3 }.maxOfOrNull { it.weight / it.finds } ?: 0.0 }
            repeat(2) {
                for ((p, a) in all.filter { (it.finds >= 3 || it.look == null) && it !in took }.map { it to alike(it) }.sortedByDescending { it.second + PROMINENT * it.first.weight / it.first.finds / max(1e-9, most.getValue(it.first.shot)) }) {
                    if (a < least || p in took) continue
                    if (!free(p) && !another(p)) displaces(p, a)
                    if (free(p) && !another(p)) take(p)
                }
            }
        }

        fun of(shot: Int) = taken.values.filter { it.shot == shot }
    }

    /**
     * The subject in each shot of a video [durationMs] long whose picture is [aspect] (width/height). Who it is: the person
     * at [tap], else whoever is there the most and the largest. They are then found again by what they look like, in every
     * shot and after every loss. In a shot where nobody is like them it is the most prominent one, unless a tap chose.
     */
    fun subject(looks: List<Look>, aspect: Double, durationMs: Long, tap: Tap? = null): List<Shot> {
        val parts = shots(looks.sortedBy { it.t }, aspect)
        val starts = parts.mapIndexed { i, p -> if (i == 0) 0L else (parts[i - 1].last().t + p.first().t) / 2 }
        val byShot = parts.indices.associateWith { pieces(parts[it], aspect, it) }
        val all = byShot.values.flatten()
        val chosen = Chosen(all, byShot, aspect)

        var first: Piece? = null
        if (tap != null) {
            val shot = (parts.indices.lastOrNull { tap.t >= starts[it] } ?: 0)
            val part = parts[shot]
            val at = part.indices.filter { i -> part[i].boxes.any { !it.tracked } }.minByOrNull { abs(part[it].t - tap.t) }
            if (at != null) {
                val there = byShot.getValue(shot).mapNotNull { p -> p.seen.firstOrNull { it.first == part[at].t }?.let { p to it.second } }
                val inside = there.filter { (_, b) -> tap.x >= b.x && tap.x <= b.x + b.w && tap.y >= b.y && tap.y <= b.y + b.h }
                first = (inside.minByOrNull { it.second.w * it.second.h } ?: there.minByOrNull { hypot((it.second.cx - tap.x) * aspect, it.second.cy - tap.y) })?.first
            }
        } else first = mostSeen(all, looks.firstOrNull { it.boxes.isNotEmpty() }?.t ?: 0L)

        if (first != null) {
            chosen.take(first)
            chosen.gather(if (tap == null) SAME_LIKE else TAPPED_LIKE)
        }
        // shots with nobody of theirs yet, and stretches of a shot without them
        for (i in parts.indices) {
            val here = byShot.getValue(i)
            val most = here.filter { chosen.free(it) }.maxOfOrNull { it.weight } ?: continue
            val substantial = here.filter { it.weight >= 0.25 * most && it.finds >= 3 }
            // nobody else of any size is there while they are
            fun only(p: Piece) = substantial.none { q -> q !== p && q.weight >= 0.4 * p.weight && min(p.to, q.to) - max(p.from, q.from) > SHARED_MS }
            if (chosen.of(i).isEmpty()) {
                val alike = here.filter { chosen.free(it) && !chosen.another(it) }.map { it to chosen.alike(it) }.filter { it.second >= (if (tap == null) SOME_LIKE else TAPPED_LIKE) }.maxByOrNull { it.second }?.first
                val pick = alike ?: substantial.filter { chosen.free(it) && !chosen.another(it) && only(it) && chosen.alike(it) >= SOME_LIKE }.maxByOrNull { it.weight }
                    ?: if (tap == null) here.filter { chosen.free(it) }.maxByOrNull { it.weight } else null
                if (pick != null) chosen.take(pick)
            }
            // the same camera and light: what they looked like earlier in this shot, or nobody else being there, is enough
            for (p in here.sortedByDescending { it.weight }) {
                val theirs = chosen.of(i)
                if (theirs.isEmpty()) break
                if (p.finds < 3 || !chosen.free(p) || chosen.another(p)) continue
                val local = theirs.maxOf { like(it.look, p.look) }
                if (local >= SHOT_LIKE || (local >= SOME_LIKE && only(p))) chosen.take(p)
            }
        }

        return parts.indices.map { i ->
            val to = if (i + 1 < parts.size) starts[i + 1] else max(durationMs, starts[i])
            val seen = chosen.of(i).flatMap { it.seen }.sortedWith(compareBy({ it.first }, { it.second.tracked })).distinctBy { it.first }
            Shot(starts[i], to, headed(seen))
        }
    }

    /** Between looks that found the face, it is where it last sat in the box: turned away, or not looked for, they keep their place. */
    private fun headed(seen: List<Pair<Long, Box>>): List<Pair<Long, Box>> {
        val out = ArrayList(seen)
        for (order in listOf(out.indices.toList(), out.indices.reversed().toList())) {
            var at: Pair<Long, Double>? = null // when, and where in the box
            for (i in order) {
                val (t, b) = out[i]
                if (b.head != null) at = t to (b.head - b.cx) / b.w
                else at?.takeIf { abs(t - it.first) <= LOST_MS }?.let { out[i] = t to b.copy(head = b.cx + it.second * b.w) }
            }
        }
        return out
    }

    /** Where to begin without a tap: whoever, with all who look like them, is the most seen; more so when there at the start. */
    private fun mostSeen(all: List<Piece>, start: Long): Piece? {
        val best = all.sortedByDescending { it.weight }.take(40)
        return best.maxByOrNull { p ->
            val theirs = all.sumOf { q -> if (q !== p && (q.to <= p.from || q.from >= p.to) && like(p.look, q.look) >= SAME_LIKE && p.look != null) q.weight else 0.0 }
            (p.weight + theirs) * if (p.from - start <= START_MS) 1.5 else 1.0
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
            val head = b.head.takeIf { across }
            val from = if (head != null) head - 0.2 * b.w else if (across) b.x + 0.2 * b.w else b.y
            val to = if (head != null) head + 0.2 * b.w else if (across) b.x + 0.8 * b.w else b.y + b.h / 3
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
            val head = if (a.head == null && b.head == null) null else (a.head ?: a.cx).let { it + ((b.head ?: b.cx) - it) * f }
            return Box(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.w + (b.w - a.w) * f, a.h + (b.h - a.h) * f, a.score, head = head)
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
            aim[i] = (if (across) b.head ?: b.cx else b.cy).coerceIn(low, high).coerceIn(lo, hi)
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
