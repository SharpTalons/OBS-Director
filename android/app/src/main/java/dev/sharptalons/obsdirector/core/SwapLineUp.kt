package dev.sharptalons.obsdirector.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How much later the OBS copy runs than the recording's clock said, along one stretch of a session: measured at both ends
 * and, where they disagree, halved until the change is found. Pure; the measuring itself is given in.
 */
object SwapLineUp {
    const val WINDOW_MS = 20_000L
    private const val SEARCH_WINDOW_MS = 10_000L
    const val MARGIN_MS = 500
    private const val WIDE_MARGIN_MS = 2_000
    /** ends this close take one offset */
    private const val AGREE_MS = 20.0
    /** the shortest stretch that is measured */
    const val SHORTEST_MS = 5_000L
    private const val MOST_CHANGES = 12
    private const val TRIES = 12

    interface Sound {
        /** whether the phone's sound has a hole in [fromMs]..[toMs] */
        fun gapped(fromMs: Long, toMs: Long): Boolean
        /** the offset heard on [fromMs] for [lengthMs], searching ±[marginMs]; null: quiet, or it can't be told */
        fun measure(fromMs: Long, lengthMs: Long, marginMs: Int): Double?
        /** the quietest moment within a second of [ms] */
        fun quietest(ms: Long): Long
    }

    sealed interface Result {
        /** too short to measure: a neighbour's offset, or left as it is */
        data object TooShort : Result
        data object Failed : Result
        data class Lined(val stretches: List<SwapPlan.Stretch>) : Result
    }

    private class Point(val at: Long, val offset: Double)

    fun lineUp(fromMs: Long, toMs: Long, sound: Sound): Result {
        val length = toMs - fromMs
        if (length < SHORTEST_MS) return Result.TooShort
        val window = min(WINDOW_MS, length)
        val last = toMs - window
        fun at(t: Long, len: Long, margin: Int): Point? =
            if (sound.gapped(t, t + len)) null else sound.measure(t, len, margin)?.let { Point(t + len / 2, it) }
        /** windows tried from [first] on, [step] apart */
        fun near(first: Long, step: Long, margin: Int): Point? = (0 until TRIES).asSequence()
            .map { (first + it * step).coerceIn(fromMs, last) }.distinct().mapNotNull { at(it, window, margin) }.firstOrNull()

        var head = near(fromMs + min(1_000, length - window), 2_000, MARGIN_MS)
        val tailFirst = last - min(1_000, length - window)
        var tail = near(tailFirst, -2_000, MARGIN_MS) ?: near(tailFirst, -2_000, WIDE_MARGIN_MS)
        if (head == null && tail == null) head = near(fromMs + (length - window) / 2, 7_000, WIDE_MARGIN_MS)
        val a = head ?: tail ?: return Result.Failed
        val b = tail ?: a
        fun one(offset: Double) = Result.Lined(listOf(SwapPlan.Stretch(fromMs, toMs, offset)))
        if (abs(a.offset - b.offset) <= AGREE_MS) return one((a.offset + b.offset) / 2)

        // the moments it changes at, each with the offset from there on
        val changes = ArrayList<Pair<Long, Double>>()
        var tooMany = false
        fun change(p: Point, q: Point) {
            changes += sound.quietest((p.at + q.at) / 2).coerceIn(p.at, q.at) to q.offset
            if (changes.size > MOST_CHANGES) tooMany = true
        }
        fun halve(p: Point, q: Point) {
            if (tooMany || abs(p.offset - q.offset) <= AGREE_MS) return
            if (q.at - p.at <= SEARCH_WINDOW_MS) return change(p, q)
            val mid = (p.at + q.at) / 2
            val len = min(SEARCH_WINDOW_MS, window)
            val margin = max(MARGIN_MS, abs(p.offset - q.offset).toInt() + MARGIN_MS)
            val m = listOf(0L, -3_000L, 3_000L).firstNotNullOfOrNull { d ->
                val t = (mid + d - len / 2).coerceIn(fromMs, toMs - len)
                at(t, len, margin)?.takeIf { it.at > p.at && it.at < q.at }
            } ?: return change(p, q)
            halve(p, m)
            halve(m, q)
        }
        halve(a, b)
        if (tooMany) return Result.Failed
        val out = ArrayList<SwapPlan.Stretch>()
        var start = fromMs
        var offset = a.offset
        for ((t, next) in changes.sortedBy { it.first }) {
            if (t > start) out += SwapPlan.Stretch(start, t, offset)
            start = max(start, t); offset = next
        }
        if (toMs > start) out += SwapPlan.Stretch(start, toMs, offset)
        return Result.Lined(out)
    }
}
