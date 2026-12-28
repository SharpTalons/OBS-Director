package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import dev.sharptalons.obsdirector.core.SubjectTrack.Motion
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * What subject tracking reads from the small picture itself, besides what the detector finds: what someone looks like,
 * how the whole picture moved, and where a patch of it went. No Android in here.
 */

/** A small picture, [w] x [h] ARGB pixels. */
class Picture(val w: Int, val h: Int, val argb: IntArray)

/**
 * What a person looks like: the colours of their head (hat, hair), upper and lower body, a histogram each. Stored as the square roots of
 * the shares (0..255), so that how alike two are is a sum of products.
 */
class Signature(val v: ByteArray) {
    override fun equals(other: Any?) = other is Signature && v.contentEquals(other.v)
    override fun hashCode() = v.contentHashCode()

    /** How alike, 0..1. */
    fun like(o: Signature): Double {
        var sum = 0.0
        for (i in v.indices) sum += (v[i].toInt() and 255) * (o.v[i].toInt() and 255) * SHARE[i / BINS]
        return min(1.0, sum / (255 * 255))
    }

    /** This one, [share] of the way to [o]: how the followed person's own is learnt. */
    fun mix(o: Signature, share: Double) = Signature(ByteArray(v.size) { i ->
        val a = (v[i].toInt() and 255) / 255.0
        val b = (o.v[i].toInt() and 255) / 255.0
        (sqrt(a * a * (1 - share) + b * b * share) * 255).roundToInt().coerceAtMost(255).toByte()
    })

    override fun toString() = v.joinToString("") { "%02x".format(it.toInt() and 255) }

    companion object {
        private const val GREYS = 4
        private const val HUES = 8
        private const val BINS = HUES + GREYS
        /** how much the head, the upper and the lower body count, and where each is, down the box */
        private val SHARE = doubleArrayOf(0.1, 0.55, 0.35)
        private val DOWN = arrayOf(0.0 to 0.16, 0.18 to 0.48, 0.52 to 0.85)

        fun parse(s: String): Signature? = if (s.length != 6 * BINS) null
        else runCatching { Signature(ByteArray(3 * BINS) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }) }.getOrNull()

        /**
         * One pixel into the histogram at [from]: as much as it has colour, to the two hues next to it; the rest, to the two
         * greys next to its lightness. Shared out so that another camera's light doesn't throw it into another bin.
         */
        private fun count(p: Int, into: DoubleArray, from: Int) {
            val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            val hi = max(r, max(g, b)); val lo = min(r, min(g, b))
            val d = (hi - lo).toDouble()
            val colour = if (hi == 0) 0.0 else ((d / hi - 0.1) / 0.25).coerceIn(0.0, 1.0) * ((hi - 25) / 35.0).coerceIn(0.0, 1.0)
            if (colour > 0) {
                val hue = when (hi) {
                    r -> ((g - b) / d + 6) % 6
                    g -> (b - r) / d + 2
                    else -> (r - g) / d + 4
                } / 6
                val at = hue * HUES - 0.5
                val i = floor(at).toInt()
                val f = at - i
                into[from + (i + HUES) % HUES] += colour * (1 - f)
                into[from + (i + 1 + HUES) % HUES] += colour * f
            }
            val light = (hi / 256.0 * GREYS - 0.5).coerceIn(0.0, GREYS - 1.0)
            val i = light.toInt()
            val f = light - i
            into[from + HUES + i] += (1 - colour) * (1 - f)
            into[from + HUES + min(i + 1, GREYS - 1)] += (1 - colour) * f
        }

        /** [box] in pixels of [p]. Null when too little of them is in the picture to tell. */
        fun of(p: Picture, box: Box): Signature? {
            val out = ByteArray(3 * BINS)
            val middle = box.head?.let { it - box.cx } ?: 0.0
            for (part in 0..2) {
                val x0 = box.x + 0.28 * box.w + middle; val x1 = box.x + 0.72 * box.w + middle
                val y0 = box.y + DOWN[part].first * box.h
                val y1 = box.y + DOWN[part].second * box.h
                val counts = DoubleArray(BINS)
                var n = 0
                for (j in 0 until 16) for (i in 0 until 12) {
                    val x = (x0 + (x1 - x0) * (i + 0.5) / 12).toInt()
                    val y = (y0 + (y1 - y0) * (j + 0.5) / 16).toInt()
                    if (x < 0 || y < 0 || x >= p.w || y >= p.h) continue
                    count(p.argb[y * p.w + x], counts, 0)
                    n++
                }
                if (n < 20) return null
                for (k in 0 until BINS) out[part * BINS + k] = (sqrt(counts[k] / n) * 255).roundToInt().coerceAtMost(255).toByte()
            }
            return Signature(out)
        }
    }
}

/**
 * A look as a line of the file it is kept in: "t;x,y,w,h,score[,signature[,t or -[,head]]];…", and where something is known of the
 * picture, "@cut,dx,dy,s[,faded]" as the first field.
 */
object LookLines {
    private fun short(v: Double) = ((v * 100000).roundToInt() / 100000.0).toString()

    fun write(l: Look): String = buildString {
        append(l.t)
        if (l.cut != null) {
            append(";@").append(if (l.cut) 1 else 0)
            l.motion?.let { append(',').append(short(it.dx)).append(',').append(short(it.dy)).append(',').append(short(it.s)) }
            if (l.motion != null) l.faded?.let { append(',').append(it) }
        }
        for (b in l.boxes) {
            append(';').append(short(b.x)).append(',').append(short(b.y)).append(',').append(short(b.w)).append(',').append(short(b.h)).append(',').append(short(b.score))
            if (b.sig != null || b.tracked || b.head != null) append(',').append(b.sig?.toString().orEmpty())
            if (b.tracked || b.head != null) append(',').append(if (b.tracked) "t" else "-")
            b.head?.let { append(',').append(short(it)) }
        }
    }

    /** Null for a line that can't be read. */
    fun read(line: String): Look? = runCatching {
        val parts = line.split(';')
        var cut: Boolean? = null
        var motion: Motion? = null
        var faded: Long? = null
        val boxes = ArrayList<Box>()
        for (p in parts.drop(1)) {
            val f = p.split(',')
            if (p.startsWith("@")) {
                cut = f[0] == "@1"
                faded = f.getOrNull(4)?.toLong()
                if (f.size >= 4) motion = Motion(f[1].toDouble(), f[2].toDouble(), f[3].toDouble())
            } else boxes += Box(f[0].toDouble(), f[1].toDouble(), f[2].toDouble(), f[3].toDouble(), f[4].toDouble(),
                f.getOrNull(5)?.let(Signature::parse), f.getOrNull(6) == "t", f.getOrNull(7)?.toDouble())
        }
        Look(parts[0].toLong(), boxes, cut, motion, faded)
    }.getOrNull()
}

/**
 * Tells a cross-fade, which changes too little from look to look to be a cut: a second and a half on, the picture is a
 * different one (alike brightness and contrast or not), and every picture in between was a mix of the two, more of the new
 * one each time. Movement, a pan, a zoom or a change of light is no such mix. Fed the small grey picture of every look.
 */
class FadeWatch {
    private val kept = ArrayList<Pair<Long, IntArray>>()
    private var quietUntil = 0L

    fun forget() { kept.clear(); quietUntil = 0L }

    /** A hard cut at [t]: nothing before it is part of a fade. */
    fun cut(t: Long) { kept.clear(); quietUntil = t }

    /** When the picture changed, once a fade is seen to have happened; else null. */
    fun look(t: Long, thumb: IntArray): Long? {
        kept += t to thumb
        while (kept.size > 1 && kept[1].first <= t - SPAN_MS) kept.removeAt(0)
        val (t0, from) = kept.first()
        if (t - t0 !in SPAN_MS..SPAN_MS + 300 || t < quietUntil || from.size != thumb.size) return null
        val change = DoubleArray(thumb.size) { (thumb[it] - from[it]).toDouble() }
        val length = change.sumOf { it * it }
        if (change.sumOf { kotlin.math.abs(it) } / change.size <= LEAST || alike(from, thumb) >= DIFFERENT) return null
        var last = -0.1
        var first: Double? = null
        for (quarter in 1..3) {
            val mid = kept.minByOrNull { kotlin.math.abs(it.first - (t0 + (t - t0) * quarter / 4)) }!!.second
            var dot = 0.0
            for (i in mid.indices) dot += (mid[i] - from[i]) * change[i]
            val share = dot / length // of the new picture in this one
            var left = 0.0
            for (i in mid.indices) (mid[i] - from[i] - share * change[i]).let { left += it * it }
            if (sqrt(left / length) > OFF_MIX || share < last || share > 1.1) return null
            last = share
            if (first == null) first = share
        }
        if (last - first!! <= 0.25) return null
        // the middle of it: from here on there is more of the new picture than of the old
        val middle = kept.first { (_, p) -> p.indices.sumOf { (p[it] - from[it]) * change[it] } >= length / 2 }.first
        quietUntil = t + SPAN_MS
        return middle
    }

    /** The correlation of two pictures. */
    private fun alike(a: IntArray, b: IntArray): Double {
        val ma = a.average(); val mb = b.average()
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { val x = a[i] - ma; val y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y }
        return if (aa * bb < 1) 1.0 else ab / sqrt(aa * bb)
    }

    private companion object {
        const val SPAN_MS = 1600L
        /** grey values: less change than this on average is no new picture */
        const val LEAST = 18
        /** pictures less alike than this are different ones */
        const val DIFFERENT = 0.6
        /** how far a picture in between may be from a mix of the two, of the whole change */
        const val OFF_MIX = 0.3
    }
}

/** How the whole picture moved from one look to the next (the camera's pan and zoom), and whether it cut. */
class PictureMotion {
    private var before: IntArray? = null
    private var bw = 0
    private var bh = 0

    class Moved(val motion: Motion, /** how unlike the two pictures still are, grey values */ val left: Int)

    private fun grey(p: Picture): IntArray {
        val gw = 96
        val gh = (gw * p.h / p.w).coerceIn(24, 192)
        bw = gw; bh = gh
        return IntArray(gw * gh) { i ->
            val x0 = (i % gw) * p.w / gw; val y0 = (i / gw) * p.h / gh
            val x1 = max(x0 + 1, (i % gw + 1) * p.w / gw); val y1 = max(y0 + 1, (i / gw + 1) * p.h / gh)
            var sum = 0; var n = 0
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val c = p.argb[y * p.w + x]
                    sum += ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
                    n++
                    x += 2
                }
                y += 2
            }
            sum / n
        }
    }

    /** Blocks of the last picture are looked for in this one; the middle of their ways is the camera's. */
    fun step(p: Picture): Moved {
        val was = before
        val w0 = bw; val h0 = bh
        val now = grey(p)
        before = now
        if (was == null || w0 != bw || h0 != bh) return Moved(Motion(0.0, 0.0, 1.0), 0)
        val found = ArrayList<DoubleArray>() // middle x, middle y, moved x, moved y
        var left = 0
        var blocks = 0
        for (by in 0 until 4) for (bx in 0 until 6) {
            val x = REACH + bx * (bw - 2 * REACH - BLOCK) / 5
            val y = REACH + by * (bh - 2 * REACH - BLOCK) / 3
            if (y < 0 || y + BLOCK > bh) continue
            fun off(dx: Int, dy: Int): Int {
                var s = 0
                for (j in 0 until BLOCK) for (i in 0 until BLOCK) s += abs(was[(y + j) * bw + x + i] - now[(y + dy + j) * bw + x + dx + i])
                return s
            }
            var best = off(0, 0)
            var mx = 0; var my = 0
            for (dy in -REACH..REACH) if (y + dy >= 0 && y + dy + BLOCK <= bh) for (dx in -REACH..REACH) {
                val s = off(dx, dy)
                // a little in favour of standing still, so that a flat wall doesn't wander
                if (s + BLOCK * BLOCK < best) { best = s; mx = dx; my = dy }
            }
            left += best / (BLOCK * BLOCK)
            blocks++
            var mean = 0
            for (j in 0 until BLOCK) for (i in 0 until BLOCK) mean += was[(y + j) * bw + x + i]
            mean /= BLOCK * BLOCK
            var spread = 0
            for (j in 0 until BLOCK) for (i in 0 until BLOCK) spread += abs(was[(y + j) * bw + x + i] - mean)
            if (spread / (BLOCK * BLOCK) >= 5) found += doubleArrayOf(x + BLOCK / 2.0, y + BLOCK / 2.0, mx.toDouble(), my.toDouble())
        }
        val rest = if (blocks == 0) 0 else left / blocks
        if (found.size < 6) return Moved(Motion(0.0, 0.0, 1.0), rest)
        fun median(v: List<Double>) = v.sorted()[v.size / 2]
        val dx = median(found.map { it[2] })
        val dy = median(found.map { it[3] })
        // zoomed: blocks further out move further
        val slopes = found.mapNotNull { if (abs(it[0] - bw / 2.0) < bw / 6.0) null else (it[2] - dx) / (it[0] - bw / 2.0) }
        val s = if (slopes.size < 4) 1.0 else (1 + median(slopes)).coerceIn(0.85, 1.18)
        return Moved(Motion(dx / bw, dy / bh, s), rest)
    }

    private companion object {
        const val BLOCK = 12
        const val REACH = 8
    }
}

/**
 * Follows the followed person in the picture itself between the detector's finds: a template of their head and body,
 * looked for round where they were. It only answers when one place clearly fits best, and only learns when the detector
 * has said where they are.
 */
class PatchTracker {
    private var template: FloatArray? = null

    fun forget() { template = null }

    /** The detector has them at [box] (pixels). */
    fun learn(p: Picture, box: Box) {
        val t = patch(p, box.x + 0.15 * box.w, box.y, 0.7 * box.w / N, 0.55 * box.h / N, N)
        normalise(t)
        val old = template
        template = if (old == null) t else FloatArray(t.size) { 0.5f * old[it] + 0.5f * t[it] }.also(::normalise)
    }

    /** Where the one last seen at [box] is in [p]: the box moved (and a little resized), and how well it fits. Null when unsure. */
    fun find(p: Picture, box: Box): Pair<Box, Double>? {
        val t = template ?: return null
        var best = -1.0
        var bestX = 0.0; var bestY = 0.0; var bestScale = 1.0
        var rival = -1.0
        for (scale in SCALES) {
            val sx = 0.7 * box.w * scale / N
            val sy = 0.55 * box.h * scale / N
            val cx = box.x + 0.5 * box.w
            val top = box.y + 0.275 * box.h * (1 - scale)
            val wide = N + 2 * R
            val area = patch(p, cx - 0.5 * wide * sx, top - R * sy, sx, sy, wide)
            val scores = DoubleArray((2 * R + 1) * (2 * R + 1))
            var here = -1.0
            var hx = 0; var hy = 0
            for (dy in 0..2 * R) for (dx in 0..2 * R) {
                val v = fit(t, area, wide, dx, dy)
                scores[dy * (2 * R + 1) + dx] = v
                if (v > here) { here = v; hx = dx; hy = dy }
            }
            var other = -1.0
            for (dy in 0..2 * R) for (dx in 0..2 * R) if (abs(dx - hx) > R / 2 || abs(dy - hy) > R / 2) other = max(other, scores[dy * (2 * R + 1) + dx])
            // (a change of size must fit clearly better than none)
            if (here > best + if (scale == 1.0) 0.0 else 0.01) {
                best = here; rival = other; bestScale = scale
                bestX = (hx - R) * sx; bestY = (hy - R) * sy
            }
        }
        if (best < SURE || best - rival < SHARP) return null
        val w = box.w * bestScale
        val h = box.h * bestScale
        return Box(box.x + box.w / 2 + bestX - w / 2, box.y + 0.275 * box.h * (1 - bestScale) + bestY, w, h, best) to best
    }

    /** A [side] x [side] grid of brightness and two colour differences, a step of ([sx], [sy]) pixels from ([x], [y]). */
    private fun patch(p: Picture, x: Double, y: Double, sx: Double, sy: Double, side: Int): FloatArray {
        val out = FloatArray(3 * side * side)
        for (j in 0 until side) {
            val row = (y + (j + 0.5) * sy).toInt().coerceIn(0, p.h - 1)
            for (i in 0 until side) {
                val col = (x + (i + 0.5) * sx).toInt().coerceIn(0, p.w - 1)
                val c = p.argb[row * p.w + col]
                val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
                val luma = (r * 3 + g * 6 + b) / 10
                out[j * side + i] = luma.toFloat()
                out[side * side + j * side + i] = (b - luma).toFloat()
                out[2 * side * side + j * side + i] = (r - luma).toFloat()
            }
        }
        return out
    }

    /** Each channel about its own middle, the whole of length one. */
    private fun normalise(t: FloatArray) {
        val n = t.size / 3
        var all = 0.0
        for (c in 0..2) {
            var sum = 0f
            for (i in c * n until (c + 1) * n) sum += t[i]
            val mean = sum / n
            for (i in c * n until (c + 1) * n) { t[i] -= mean; all += t[i] * t[i] }
        }
        val len = sqrt(all).toFloat()
        if (len > 0f) for (i in t.indices) t[i] /= len
    }

    /** The normalised correlation of [t] with the part of [area] ([wide] across) at ([dx], [dy]). */
    private fun fit(t: FloatArray, area: FloatArray, wide: Int, dx: Int, dy: Int): Double {
        var dot = 0.0
        var spread = 0.0
        for (c in 0..2) {
            var sum = 0f
            var square = 0f
            var cross = 0f
            for (j in 0 until N) {
                var a = c * wide * wide + (j + dy) * wide + dx
                var b = c * N * N + j * N
                for (i in 0 until N) {
                    val v = area[a++]
                    sum += v
                    square += v * v
                    cross += v * t[b++]
                }
            }
            dot += cross
            spread += square - sum.toDouble() * sum / (N * N)
        }
        return if (spread < 1.0) -1.0 else dot / sqrt(spread)
    }

    private companion object {
        const val N = 20
        const val R = 7
        val SCALES = doubleArrayOf(1.0, 0.94, 1.06)
        const val SURE = 0.7
        const val SHARP = 0.08
    }
}
