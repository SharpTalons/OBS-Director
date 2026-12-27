package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.core.Skip
import kotlin.math.abs
import kotlin.math.roundToLong

/** What a finger on the sound has hold of. */
internal enum class Grab { Start, End, CutFrom, CutTo, Head }

/**
 * Edit audio's arithmetic, apart from the screen so it can be tested. A view is the stretch of the recording on screen, from its
 * first moment to its last, in ms.
 */
internal object EditView {
    /** the narrowest view */
    const val MIN_SPAN = 4000L
    /** the view while an end is being fine-tuned */
    const val FINE_SPAN = 20_000L
    /** the room left beside the clip, as a share of the view */
    private const val MARGIN = 0.09

    private fun span(v: LongRange) = v.last - v.first
    private fun of(from: Long, span: Long) = from..(from + span)

    /** The clip with a small margin each side, so both ends show: where the editor opens, and "Whole clip". */
    fun fit(start: Long, end: Long): LongRange {
        val s = maxOf(MIN_SPAN, ((end - start) / (1 - 2 * MARGIN)).toLong())
        return of((start + end) / 2 - s / 2, s)
    }

    /** "Whole recording": the widest view. */
    fun whole(duration: Long): LongRange = fit(0, duration)

    /**
     * A view of [span] ms from [from], kept by the recording: no more than the margin past either end of it. [was], the view on
     * screen, may show more empty ground than that ("Center playhead" near an end): it keeps that share of the view, half at
     * the most, so nothing jumps, and gives it up as the view moves back.
     */
    fun clamp(from: Long, span: Long, duration: Long, was: LongRange? = null): LongRange {
        if (duration <= 0) return of(maxOf(from, 0), maxOf(span, MIN_SPAN))
        val s = span.coerceIn(MIN_SPAN, span(whole(duration)))
        val margin = (s * MARGIN).toLong()
        fun room(past: Long) = if (was == null) margin else (past * s.toDouble() / span(was).coerceAtLeast(1)).roundToLong().coerceIn(margin, maxOf(margin, (s + 1) / 2))
        val before = room(-(was?.first ?: 0))
        val after = room((was?.last ?: 0) - duration)
        val first = -before
        val last = duration + after - s
        // too wide to scroll at all: the recording sits in the middle
        if (last < first && before == margin && after == margin) return of(duration / 2 - s / 2, s)
        return of(from.coerceIn(minOf(first, last), maxOf(first, last)), s)
    }

    /** A view [span] wide with [middle] in its middle. */
    private fun around(middle: Long, span: Long, duration: Long) = clamp(middle - span / 2, span, duration)

    /** [v] made [factor] times as wide with [anchor] staying where it is on screen; out of sight, it is brought to the middle. */
    fun zoom(v: LongRange, factor: Double, anchor: Long, duration: Long): LongRange {
        val s = (span(v) * factor).toLong()
        if (anchor !in v) return around(anchor, s, duration)
        val at = (anchor - v.first).toDouble() / span(v).coerceAtLeast(1)
        val wide = span(clamp(v.first, s, duration, v))
        return clamp(anchor - (at * wide).toLong(), wide, duration, v)
    }

    fun fine(edge: Long, duration: Long): LongRange = around(edge, FINE_SPAN, duration)

    /** The cut-out [k] about half as wide as the view. */
    fun cut(k: Skip, duration: Long): LongRange = around((k.fromMs + k.toMs) / 2, 2 * (k.toMs - k.fromMs), duration)

    /** [v], or moved so that [ms] shows. */
    fun show(v: LongRange, ms: Long, duration: Long): LongRange = if (ms in v) v else around(ms, span(v), duration)

    /** [v] with [head] in its exact middle, as wide as before, with empty ground past an end of the recording if need be. */
    fun centre(v: LongRange, head: Long): LongRange = of(head - span(v) / 2, span(v))

    /** [v] with the playhead 15% from its left: room to play into. */
    private fun ahead(v: LongRange, head: Long, duration: Long) = clamp(head - span(v) * 15 / 100, span(v), duration, v)

    /** The view as sound starts at [ms]: [v] when that shows, else moved there. */
    fun reveal(v: LongRange, ms: Long, duration: Long): LongRange = if (ms in v) v else ahead(v, ms, duration)

    /**
     * Where the view goes as the playhead is at [head]: a page on when it nears the right side or is out of sight, null to stay.
     * Only while the sound is heard ([sounding]), and never under a finger ([held]): paused, a view scrolled away stays away.
     */
    fun follow(v: LongRange, head: Long, duration: Long, sounding: Boolean, held: Boolean): LongRange? {
        if (!sounding || held) return null
        if (head in v.first..(v.first + span(v) * 85 / 100)) return null
        return ahead(v, head, duration).takeIf { it != v }
    }

    /**
     * How far the view scrolls in [dtMs] with a dragging finger at [x] of [width] px: nothing until it is within [zone] of a side,
     * then faster the closer it gets, up to the view's whole width in a second and a half.
     */
    fun edgeShift(x: Float, width: Float, zone: Float, span: Long, dtMs: Long): Long {
        val deep = when {
            x < zone -> -(zone - x) / zone
            x > width - zone -> (x - (width - zone)) / zone
            else -> return 0
        }.coerceIn(-1f, 1f)
        return (deep * span * dtMs / 1500).toLong()
    }

    /**
     * A new cut-out at the playhead: from there, a tenth of what is shown but 1 to 20 s, kept inside the clip. Null when the
     * playhead is outside it.
     */
    fun newCut(head: Long, span: Long, start: Long, end: Long): Skip? {
        if (head < start || head >= end) return null
        val length = (span / 10).coerceIn(1000, 20_000)
        val to = minOf(end, head + length)
        return Skip(maxOf(start, to - length), to)
    }

    /**
     * [skips] with one side ([fromSide], else its end) of the cut-out shown as [shown] moved to [to], and how it then shows.
     * What the clip's ends have left behind of it is kept, to come back with them, unless that very side is moved; a move that
     * would show nothing new gives back [skips] itself.
     */
    fun moveCut(skips: List<Skip>, shown: Skip, fromSide: Boolean, to: Long, start: Long, end: Long): Pair<List<Skip>, Skip> {
        val moved = if (fromSide) to.coerceIn(start, maxOf(start, shown.toMs - Trim.CUT_MIN_MS)) else to.coerceIn(minOf(end, shown.fromMs + Trim.CUT_MIN_MS), end)
        if (moved == if (fromSide) shown.fromMs else shown.toMs) return skips to shown
        val (mine, others) = skips.partition { it.fromMs < shown.toMs && it.toMs > shown.fromMs }
        val from = if (fromSide) moved else minOf(shown.fromMs, mine.minOfOrNull { it.fromMs } ?: shown.fromMs)
        val until = if (!fromSide) moved else maxOf(shown.toMs, mine.maxOfOrNull { it.toMs } ?: shown.toMs)
        return (others + Skip(from, until)) to Skip(maxOf(from, start), minOf(until, end))
    }

    /**
     * The left sides of the two ends' labels, [aWidth] and [bWidth] px wide, over handles at [a] and [b] (null: off screen): each
     * centred over its handle, inside the screen, and at least [gap] apart.
     */
    fun labelPlaces(a: Float?, aWidth: Float, b: Float?, bWidth: Float, width: Float, gap: Float): Pair<Float?, Float?> {
        fun inside(x: Float, w: Float) = x.coerceIn(0f, maxOf(0f, width - w))
        var left = a?.let { inside(it - aWidth / 2, aWidth) }
        var right = b?.let { inside(it - bWidth / 2, bWidth) }
        if (left != null && right != null && right - (left + aWidth) < gap) {
            val middle = (left + aWidth + right) / 2
            left = inside(middle - gap / 2 - aWidth, aWidth)
            right = inside(left + aWidth + gap, bWidth)
            left = inside(right - gap - aWidth, aWidth)
        }
        return left to right
    }

    /**
     * What is at [x] px of the sound, between its labels and the playhead's time: an edge of the chosen cut-out ([pick]) or an
     * end of the clip when its line is within [grab], the nearer of two; else the playhead. On one of the cut-outs ([blocks])
     * only the grip itself, [reach] wide either side, takes an end: the rest of the block is the cut-out's.
     */
    fun under(x: Float, start: Float, end: Float, pick: Pair<Float, Float>?, blocks: List<Pair<Float, Float>>, grab: Float, reach: Float): Grab {
        fun nearer(a: Float, b: Float, first: Grab, second: Grab) = if (abs(x - a) < abs(x - b) || (abs(x - a) == abs(x - b) && x < a)) first else second
        if (pick != null && minOf(abs(x - pick.first), abs(x - pick.second)) <= grab) return nearer(pick.first, pick.second, Grab.CutFrom, Grab.CutTo)
        val off = minOf(abs(x - start), abs(x - end))
        if (off > grab || (off > reach && blocks.any { x > it.first && x < it.second })) return Grab.Head
        return nearer(start, end, Grab.Start, Grab.End)
    }

    /**
     * The middle of a label [label] px wide written on the stretch from [a] to [b] of a view [width] px wide: the middle of the
     * part that shows, null when it doesn't fit there.
     */
    fun labelMiddle(a: Float, b: Float, width: Float, label: Float): Float? {
        val from = maxOf(a, 0f); val to = minOf(b, width)
        return if (to - from >= label) (from + to) / 2 else null
    }
}
