package dev.sharptalons.obsdirector.core

/**
 * Where Clip Studio's words go on a frame and how they wrap: one place that works it out, used by the
 * preview, the finished video and hit-testing ([VideoEdit.drawWords], [VideoEdit.wordRects]). Pure, so
 * it is tested with made-up letter widths; the real text measuring comes in as [Metrics].
 *
 * A title is a band of text near the top, a lower third a band (and a lighter band for its second line)
 * at the lower left, a text a band in the middle. Text wraps to at most [MAX_SHARE] of the frame's
 * width and [MAX_LINES] lines, then gets smaller until it does; the whole block is held inside the frame.
 * [WordBlock.x], [WordBlock.y] put the block's middle on the frame (a share of its width and height; -1: the
 * kind's own place, for each of the two), [WordBlock.scale] sizes it. With -1, -1 and 1 a line that fits looks
 * as it always did.
 */
internal object WordsLayout {
    /** how wide a band may be, as a share of the frame */
    const val MAX_SHARE = 0.88f
    const val MAX_LINES = 3
    /** how tall a block may be, as a share of the frame */
    private const val MAX_HEIGHT = 0.9f
    private const val SHRINK = 0.93f
    private const val SMALLEST = 0.3f

    /** The width and height of text at [size] px (what a Paint says); [ascent] is above the baseline, so negative. */
    interface Metrics {
        fun width(text: String, size: Float, bold: Boolean): Float
        fun ascent(size: Float, bold: Boolean): Float
        fun descent(size: Float, bold: Boolean): Float
    }

    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        fun moved(dx: Float, dy: Float) = Box(left + dx, top + dy, right + dx, bottom + dy)
        fun union(o: Box) = Box(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))
    }

    /** One line of text: its left edge, baseline and size. */
    class Line(val text: String, val x: Float, val baseline: Float, val size: Float, val bold: Boolean)

    /** A band behind lines; [bg] 0 means none (then the lines get a shadow). Colours are ARGB. */
    class Band(val box: Box, val lines: List<Line>, val bg: Int, val ink: Int, val radius: Float, val pad: Float)

    class Laid(val box: Box, val bands: List<Band>)

    private const val BLUE = 0xFF004787.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val DARK = 0xFF141418.toInt()
    private const val LIGHT_BAND = 0xEBF0F0F0.toInt()

    /** What one run of text is like, at scale 1 and for a frame with unit [u]. */
    private class Spec(val text: String, val size: Float, val bold: Boolean, val pad: Float, val bg: Int, val ink: Int, val center: Boolean)

    /** [b] laid out on a [w]×[h] frame; null when it has nothing to show. */
    fun layout(b: WordBlock, w: Int, h: Int, m: Metrics): Laid? {
        val u = minOf(w, h) / 1080f
        val s = (if (b.scale.isNaN()) 1f else b.scale).coerceIn(0.5f, 2f)
        val (bg, ink) = when (b.look) { "white" -> WHITE to DARK; "plain" -> 0 to WHITE; else -> BLUE to WHITE }
        val specs = when (b.kind) {
            "lower" -> listOf(
                Spec(b.text, 46 * u, true, 18 * u, bg, ink, false),
                Spec(b.line2, 34 * u, false, 18 * u * 0.8f, if (b.look == "plain") 0 else LIGHT_BAND, if (b.look == "plain") WHITE else DARK, false),
            )
            "title" -> listOf(Spec(b.text, 64 * u, true, 22 * u, bg, ink, true))
            else -> listOf(Spec(b.text, 52 * u, true, 20 * u, bg, ink, true))
        }.filter { it.text.isNotBlank() }
        if (specs.isEmpty()) return null
        // the second line of a lower third sits 78 px (at 1080) under the name's baseline
        val gap = 78 * u
        var k = 1f
        var stacked: List<Band>
        while (true) {
            val (bands, fits) = stack(specs, s * k, gap, w * MAX_SHARE, 8 * u, m)
            stacked = bands
            if (fits && bounds(bands).height <= h * MAX_HEIGHT) break
            if (k <= SMALLEST) {
                // still too long at the smallest: what doesn't fit in the lines is cut off with "…"
                stacked = stack(specs, s * k, gap, w * MAX_SHARE, 8 * u, m, cut = true).first
                break
            }
            k = maxOf(SMALLEST, k * SHRINK)
        }
        val box0 = bounds(stacked)
        // place: the block's own place for a -1, else its middle where asked
        var dx: Float; var dy: Float
        val lower = b.kind == "lower"
        val last = stacked.last().lines.last()
        dx = when {
            b.x >= 0f -> b.x * w - (box0.left + box0.right) / 2
            lower -> 64 * u
            else -> w / 2f
        }
        dy = when {
            b.y >= 0f -> b.y * h - (box0.top + box0.bottom) / 2
            lower -> h - 90 * u + (if (b.line2.isNotBlank()) 8 * u else 0f) - last.baseline
            b.kind == "title" -> 150 * u
            else -> h / 2f + 20 * u + (m.ascent(52 * u, true) + m.descent(52 * u, true)) / 2 - (box0.top + box0.bottom) / 2
        }
        var box = box0.moved(dx, dy)
        // nothing outside the frame
        val fx = when { box.width >= w -> (w - box.width) / 2 - box.left; box.left < 0 -> -box.left; box.right > w -> w - box.right; else -> 0f }
        val fy = when { box.height >= h -> (h - box.height) / 2 - box.top; box.top < 0 -> -box.top; box.bottom > h -> h - box.bottom; else -> 0f }
        dx += fx; dy += fy
        box = box0.moved(dx, dy)
        return Laid(box, stacked.map { band -> shifted(band, dx, dy) })
    }

    private fun shifted(band: Band, dx: Float, dy: Float) =
        Band(band.box.moved(dx, dy), band.lines.map { Line(it.text, it.x + dx, it.baseline + dy, it.size, it.bold) }, band.bg, band.ink, band.radius, band.pad)

    private fun bounds(bands: List<Band>): Box = bands.map { it.box }.reduce { a, c -> a.union(c) }

    /**
     * [specs] one under another at [factor] times their size: the first line's baseline at y 0, left-aligned text
     * starting at x 0, centred text centred on x 0. Whether every run fits in [MAX_LINES] lines of [maxBand] wide.
     */
    private fun stack(specs: List<Spec>, factor: Float, gap: Float, maxBand: Float, radius: Float, m: Metrics, cut: Boolean = false): Pair<List<Band>, Boolean> {
        val bands = ArrayList<Band>()
        var fits = true
        var y = 0f
        for ((i, sp) in specs.withIndex()) {
            val size = sp.size * factor; val pad = sp.pad * factor
            var lines = wrap(sp.text, size, sp.bold, maxBand - 2 * pad, m)
            if (lines.size > MAX_LINES) {
                fits = false
                if (cut) lines = lines.take(MAX_LINES).toMutableList().also { it[MAX_LINES - 1] = ellipsize(it[MAX_LINES - 1], size, sp.bold, maxBand - 2 * pad, m) }
            }
            val asc = m.ascent(size, sp.bold); val desc = m.descent(size, sp.bold)
            val lh = desc - asc
            val widest = lines.maxOf { m.width(it, size, sp.bold) }
            val left = if (sp.center) -widest / 2 else 0f
            val out = lines.mapIndexed { n, t ->
                val lw = m.width(t, size, sp.bold)
                Line(t, if (sp.center) -lw / 2 else 0f, y + n * lh, size, sp.bold)
            }
            val lastBase = y + (lines.size - 1) * lh
            bands += Band(Box(left - pad, y + asc - pad * 0.6f, left + widest + pad, lastBase + desc + pad * 0.6f), out, sp.bg, sp.ink, radius, pad)
            if (i < specs.lastIndex) y = lastBase + gap * factor
        }
        return bands to fits
    }

    /** [text] cut to lines no wider than [maxW]: at spaces, and inside a word only when it alone is too wide. Lines of nothing at the end go. */
    fun wrap(text: String, size: Float, bold: Boolean, maxW: Float, m: Metrics): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            var cur = ""
            for (word in para.split(' ', '\t').filter { it.isNotEmpty() }) {
                var wd = word
                val joined = if (cur.isEmpty()) wd else "$cur $wd"
                if (m.width(joined, size, bold) <= maxW) { cur = joined; continue }
                if (cur.isNotEmpty()) { out += cur; cur = "" }
                // a word wider than a line is broken by letters
                while (wd.length > 1 && m.width(wd, size, bold) > maxW) {
                    var n = wd.length - 1
                    while (n > 1 && m.width(wd.take(n), size, bold) > maxW) n--
                    out += wd.take(n); wd = wd.drop(n)
                }
                cur = wd
            }
            out += cur
        }
        while (out.size > 1 && out.last().isEmpty()) out.removeAt(out.lastIndex)
        return out
    }

    private fun ellipsize(line: String, size: Float, bold: Boolean, maxW: Float, m: Metrics): String {
        var t = line.trimEnd()
        while (t.isNotEmpty() && m.width("$t…", size, bold) > maxW) t = t.dropLast(1)
        return "$t…"
    }
}
