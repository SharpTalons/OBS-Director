package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import dev.sharptalons.obsdirector.core.SubjectTrack.Shot
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

/** A person chosen by a tap: in the video [path], from [fromMs] of that file on (the start of the part), the one at ([x], [y]) at [atMs]. */
@Serializable
data class FollowTap(val path: String, val fromMs: Long, val atMs: Long, val x: Double, val y: Double)

/*
 * Subject tracking over a Clip Studio project: which stretches of which files to look through, the crop's path for each file
 * (the preview and the export use the same one), and what the picture and the timeline say about it. No Android in here.
 */
object SubjectPlan {
    /** What is known of one video file: its picture's size (upright), everyone seen, and the stretches looked through. */
    data class Known(val w: Int, val h: Int, val looks: List<Look>, val covered: List<LongRange>)

    /** One file's answer: the path, who is followed shot by shot, and where nobody is found (of what was looked through). */
    class Track(val path: SubjectTrack.Path, private val shots: List<Shot>, val lost: List<LongRange>, private val covered: List<LongRange>) {
        /** Who is followed at [t] ms of the file, in fractions of its picture; null when nobody is known to be there. */
        fun subject(t: Long): Box? {
            val seen = (shots.firstOrNull { t >= it.fromMs && t < it.toMs } ?: shots.lastOrNull())?.seen.orEmpty()
            if (seen.isEmpty()) return null
            var i = seen.binarySearchBy(t) { it.first }
            if (i >= 0) return seen[i].second
            i = -i - 1
            val a = seen.getOrNull(i - 1); val b = seen.getOrNull(i)
            if (a == null) return b!!.second.takeIf { b.first - t <= NEAR_MS }
            if (b == null) return a.second.takeIf { t - a.first <= NEAR_MS }
            if (b.first - a.first > SubjectTrack.LOST_MS) return if (t - a.first <= NEAR_MS) a.second else if (b.first - t <= NEAR_MS) b.second else null
            val f = (t - a.first).toDouble() / (b.first - a.first)
            fun mix(p: Double, q: Double) = p + (q - p) * f
            return Box(mix(a.second.x, b.second.x), mix(a.second.y, b.second.y), mix(a.second.w, b.second.w), mix(a.second.h, b.second.h))
        }

        fun looked(t: Long): Boolean = covered.any { t >= it.first && t <= it.last }
    }

    private const val NEAR_MS = 600L
    /** half the time the crop takes to go over to a person chosen by tap */
    private const val GLIDE_HALF = 500L
    private const val SPARE_MS = 500L
    /** a shape this close to the video's own leaves nothing to follow */
    private const val SAME = 0.999

    /** The canvas the crop fills, width over height; null when the whole picture shows (as filmed, Fit) or for a sound project. */
    fun canvas(p: StudioProject): Double? = p.shape?.takeIf { p.fill && p.kind == StudioProject.VIDEO }?.ratio?.toDouble()

    /** Whether there is anything to follow in a picture [w] x [h] filled into [canvas]. */
    fun cuts(w: Int, h: Int, canvas: Double): Boolean = SubjectTrack.cropSize(w, h, canvas).let { it.first < SAME || it.second < SAME }

    /**
     * The stretches of each file the project uses, a little more at each end. A still picture standing in where OBS wasn't
     * recording is left out: its crop stays in the middle, and nothing is said about it.
     */
    fun needs(parts: List<VideoPart>): Map<String, List<LongRange>> = parts.filter { it.path.isNotEmpty() && !it.still }.groupBy { it.path }
        .mapValues { (_, ps) -> SubjectFinder.joined(ps.map { (it.fromMs - SPARE_MS).coerceAtLeast(0)..(it.toMs + SPARE_MS) }) }

    /** Whether everything the parts need is in [known]. */
    fun ready(parts: List<VideoPart>, known: Map<String, Known>): Boolean =
        needs(parts).all { (path, need) -> known[path]?.let { SubjectFinder.missing(need, it.covered).isEmpty() } == true }

    /** Whether there is anybody at all in what the parts use. */
    fun anyone(parts: List<VideoPart>, known: Map<String, Known>): Boolean =
        needs(parts).isEmpty() || parts.filterNot { it.still }.any { p -> known[p.path]?.looks?.any { it.t >= p.fromMs - SPARE_MS && it.t <= p.toMs + SPARE_MS && it.boxes.isNotEmpty() } == true }

    fun track(k: Known, canvas: Double, follows: List<FollowTap>): Track {
        val aspect = k.w.toDouble() / k.h
        val length = max(k.covered.maxOfOrNull { it.last } ?: 0L, k.looks.maxOfOrNull { it.t } ?: 0L)
        var shots = SubjectTrack.subject(k.looks, aspect, length)
        for (f in follows.sortedBy { it.fromMs }) {
            // the chosen person, found again by what they look like through the whole file, from this part's start on
            val theirs = SubjectTrack.subject(k.looks, aspect, length, SubjectTrack.Tap(f.atMs, f.x, f.y))
            shots = shots.mapIndexed { n, shot ->
                val there = theirs.getOrNull(n)?.seen ?: return@mapIndexed shot
                if (f.fromMs >= shot.toMs && n != shots.lastIndex) return@mapIndexed shot
                // the person before is left a moment early and the new one taken a moment late: the crop goes over, it doesn't jump
                val half = if (f.fromMs - shot.fromMs < GLIDE_HALF) 0 else GLIDE_HALF
                shot.copy(seen = shot.seen.filter { it.first < f.fromMs - half } + there.filter { it.first >= f.fromMs + half })
            }
        }
        val path = SubjectTrack.path(shots, k.w, k.h, canvas)
        val lost = path.lost.flatMap { l -> k.covered.mapNotNull { c -> (max(l.first, c.first)..min(l.last, c.last)).takeIf { it.last - it.first > 200 } } }
        return Track(path, shots, lost, k.covered)
    }

    /** What the picture says at a moment: nobody found here, else where the person followed is, in the frame (0..1). */
    data class Mark(val lost: Boolean, val box: Box?)

    fun mark(track: Track?, fileMs: Long): Mark {
        if (track == null || !track.looked(fileMs)) return Mark(false, null)
        if (track.lost.any { fileMs > it.first && fileMs < it.last }) return Mark(true, null)
        val b = track.subject(fileMs) ?: return Mark(false, null)
        val p = track.path
        val left = p.x(fileMs) - p.cropW / 2; val top = p.y(fileMs) - p.cropH / 2
        val x = ((b.x - left) / p.cropW).coerceIn(0.0, 1.0); val y = ((b.y - top) / p.cropH).coerceIn(0.0, 1.0)
        val r = ((b.x + b.w - left) / p.cropW).coerceIn(0.0, 1.0); val bottom = ((b.y + b.h - top) / p.cropH).coerceIn(0.0, 1.0)
        return Mark(false, if (r - x > 0.01 && bottom - y > 0.01) Box(x, y, r - x, bottom - y) else null)
    }

    /** The stretches of the project's time where nobody is found. */
    fun lostSpans(parts: List<VideoPart>, tracks: (String) -> Track?): List<LongRange> {
        var at = 0L
        val out = ArrayList<LongRange>()
        for (p in parts) {
            if (!p.still) tracks(p.path)?.lost?.forEach { l ->
                val a = max(l.first, p.fromMs); val b = min(l.last, p.toMs)
                if (b > a) out += (at + a - p.fromMs)..(at + b - p.fromMs)
            }
            at += p.lengthMs
        }
        return out
    }

    /**
     * A tap at ([fx], [fy]) of the frame at [fileMs] of part [part]: the person there to follow from the part's start on, or
     * null when nobody but the one already followed is under the finger.
     */
    fun tapped(k: Known, track: Track, part: VideoPart, fileMs: Long, fx: Double, fy: Double): FollowTap? {
        val p = track.path
        val x = p.x(fileMs) - p.cropW / 2 + fx * p.cropW
        val y = p.y(fileMs) - p.cropH / 2 + fy * p.cropH
        fun inside(b: Box) = x >= b.x && x <= b.x + b.w && y >= b.y && y <= b.y + b.h
        val look = k.looks.filter { kotlin.math.abs(it.t - fileMs) <= 1000 && it.boxes.any(::inside) }.minByOrNull { kotlin.math.abs(it.t - fileMs) } ?: return null
        val who = look.boxes.filter(::inside).minByOrNull { it.w * it.h } ?: return null
        val now = track.subject(look.t)
        if (now != null && overlap(now, who) > 0.5) return null
        return FollowTap(part.path, part.fromMs, look.t, x, y)
    }

    private fun overlap(a: Box, b: Box): Double {
        val w = min(a.x + a.w, b.x + b.w) - max(a.x, b.x)
        val h = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
        return if (w <= 0 || h <= 0) 0.0 else w * h / (a.w * a.h + b.w * b.h - w * h)
    }

    /** [follows] with [f] added: what was chosen from there on in that file is replaced. */
    fun followed(follows: List<FollowTap>, f: FollowTap): List<FollowTap> = follows.filterNot { it.path == f.path && it.fromMs >= f.fromMs } + f
}
