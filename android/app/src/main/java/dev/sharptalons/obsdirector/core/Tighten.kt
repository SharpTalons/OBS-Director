package dev.sharptalons.obsdirector.core

/**
 * Tighten: cuts out the quiet parts of a clip, from the loudest sample (0..1) of every 10 ms of its own sound. It never
 * cuts into a word: what counts as quiet is taken from the clip's own quietest second, and where that can't be told apart
 * from the voice, nothing is cut.
 */
object Tighten {
    const val PEAK_MS = 10L
    /** kept before the next word, and after a word, at the clip's ends too */
    const val LEAD_MS = 250L
    const val TAIL_MS = 350L
    /** the shortest pause worth cutting */
    const val PAUSE_MS = 1_500L
    /** kept either side of a caption's word */
    const val WORD_MS = 60L
    /** a tick this short inside a pause doesn't end it */
    private const val TICK = 2

    /** Below this is a pause: a little above the quietest second. Null: it can't be told apart from the voice. */
    fun quietLevel(peaks: FloatArray): Float? {
        if (peaks.isEmpty()) return null
        // the quietest whole second is the room; a pause may be only a little above it
        val w = minOf(100, peaks.size)
        val one = FloatArray(w)
        var floor = Float.MAX_VALUE
        for (a in 0..peaks.size - w) {
            peaks.copyInto(one, 0, a, a + w)
            floor = minOf(floor, ninetieth(one))
        }
        val quiet = maxOf(floor * 1.5f, 0.0015f)
        return quiet.takeIf { it <= ninetieth(peaks.copyOf()) * 0.12f }
    }

    /** The 90th percentile, between the two values it falls between; [v] is sorted in place. */
    private fun ninetieth(v: FloatArray): Float {
        v.sort()
        val at = (v.size - 1) * 0.9
        val i = at.toInt()
        return if (i + 1 >= v.size) v[i] else v[i] + (v[i + 1] - v[i]) * (at - i).toFloat()
    }

    /**
     * A clip's sound: [peaks] from [startMs] on, and what counts as quiet in it (null: can't tell). What the phone has no
     * sound for is held as loud as can be, and says nothing about the room.
     */
    class Sound(val startMs: Long, val peaks: FloatArray,
                val quiet: Float? = quietLevel(if (peaks.none { it >= 1f }) peaks else peaks.filter { it < 1f }.toFloatArray())) {
        val endMs: Long get() = startMs + peaks.size * PEAK_MS

        private val still: BooleanArray = BooleanArray(peaks.size) { quiet != null && peaks[it] < quiet }.also { s ->
            var i = 0
            while (i < s.size) {
                if (s[i]) { i++; continue }
                var j = i
                while (j < s.size && !s[j]) j++
                if (j - i <= TICK) s.fill(true, i, j)
                i = j
            }
        }

        /** whether [ms] lies in a pause (past what was read: yes, there is nothing there) */
        fun still(ms: Long): Boolean = quiet != null && still.getOrElse(((ms - startMs) / PEAK_MS).toInt()) { true }
    }

    /** The quiet start and end of [from]..[to] trimmed to [LEAD_MS] and [TAIL_MS]; both as they were when under a second would be left. */
    fun ends(s: Sound, from: Long, to: Long): Pair<Long, Long> {
        var first = from
        while (first < to && s.still(first)) first += PEAK_MS
        if (first >= to) return from to to
        var last = to - PEAK_MS
        while (last > first && s.still(last)) last -= PEAK_MS
        val a = maxOf(from, first - LEAD_MS)
        val b = if (last + PEAK_MS >= to) to else minOf(to, last + PEAK_MS + TAIL_MS)
        return if (b - a < MIN_LEFT_MS) from to to else a to b
    }

    /** Pauses of at least [minMs] inside [from]..[to] (not at its very edges), with [TAIL_MS] and [LEAD_MS] left of them. */
    fun silences(s: Sound, from: Long, to: Long, skips: List<Skip>, minMs: Long = PAUSE_MS): List<Skip> {
        val found = ArrayList<Skip>()
        var run = -1L
        val a = maxOf(from, s.startMs)
        val b = minOf(to, s.endMs)
        var t = a
        while (t <= b) {
            val still = t < b && s.still(t) && skips.none { t >= it.fromMs && t < it.toMs }
            if (still && run < 0) run = t
            if (!still && run >= 0) {
                if (t - run >= minMs && run > from && t < to && t - LEAD_MS > run + TAIL_MS) found += Skip(run + TAIL_MS, t - LEAD_MS)
                run = -1
            }
            t += PEAK_MS
        }
        return found
    }

    /** [cut] less every stretch in [words]; slivers go. */
    private fun clearOf(cut: Skip, words: List<LongRange>): List<Skip> {
        var left = listOf(cut)
        for (w in words) left = left.flatMap { k ->
            if (w.last <= k.fromMs || w.first >= k.toMs) listOf(k)
            else listOf(Skip(k.fromMs, w.first), Skip(w.last, k.toMs))
        }
        return left.filter { it.toMs - it.fromMs >= 100 }
    }

    /**
     * What Tighten would make of [clip]: the clip [made], the stretches that newly go ([gone]), how much of that is at the
     * two ends, and how many pauses with how much in all. [unclear]: its pauses can't be told apart from the voice.
     */
    data class Plan(val made: Clip, val gone: List<Skip>, val endsMs: Long, val pauses: Int, val pausesMs: Long, val unclear: Boolean = false) {
        val nothing: Boolean get() = gone.isEmpty()
    }

    /** [words]: where the clip's captions have words; nothing there is ever cut. */
    fun plan(clip: Clip, s: Sound, atEnds: Boolean = true, inMiddle: Boolean = true, minMs: Long = PAUSE_MS,
             words: List<LongRange> = emptyList()): Plan {
        if (s.quiet == null) return Plan(clip, emptyList(), 0, 0, 0, unclear = true)
        val cuts = clip.cleanSkips()
        val spoken = words.map { it.first - WORD_MS..it.last + WORD_MS }.filter { it.last > clip.startMs && it.first < clip.endMs }
        var (from, to) = if (atEnds) ends(s, clip.startMs, clip.endMs) else clip.startMs to clip.endMs
        spoken.minOfOrNull { it.first }?.let { from = minOf(from, maxOf(clip.startMs, it)) }
        spoken.maxOfOrNull { it.last }?.let { to = maxOf(to, minOf(clip.endMs, it)) }
        val trimmed = clip.copy(startMs = from, endMs = to, skips = cuts).let { it.copy(skips = it.cleanSkips()) }
        val pauses = if (inMiddle) silences(s, from, to, trimmed.skips, minMs).flatMap { clearOf(it, spoken) } else emptyList()
        val made = trimmed.copy(skips = trimmed.skips + pauses).let { it.copy(skips = it.cleanSkips()) }
        // too little would be left to keep: nothing is cut
        if (made.keptMs < MIN_LEFT_MS) return Plan(clip, emptyList(), 0, 0, 0)
        val gone = listOfNotNull(Skip(clip.startMs, from).takeIf { from > clip.startMs }) + pauses +
            listOfNotNull(Skip(to, clip.endMs).takeIf { clip.endMs > to })
        return Plan(made, gone, clip.keptMs - trimmed.keptMs, pauses.size, trimmed.keptMs - made.keptMs)
    }

    private const val MIN_LEFT_MS = 1_000L

    /** [clip] tightened as [plan] says, remembering what it was. */
    fun apply(clip: Clip, plan: Plan): Clip = plan.made.copy(tight = Tightened(clip.startMs, clip.endMs, clip.skips,
        plan.made.startMs, plan.made.endMs, plan.made.skips, clip.unplaced, clip.timed, clip.ownOnly, clip.guessed))

    /**
     * What [c] remembers of being tightened, while it is still cut as Tighten left it. Lining up with OBS's sound may move a
     * whole clip, so it is its shape that counts.
     */
    fun of(c: Clip): Tightened? = c.tight?.takeIf { t ->
        val d = c.startMs - t.toStartMs
        fun near(a: Long, b: Long) = kotlin.math.abs(a - b) <= 100
        val now = c.cleanSkips()
        near(c.endMs, t.toEndMs + d) && now.size == t.toSkips.size &&
            now.indices.all { near(now[it].fromMs, t.toSkips[it].fromMs + d) && near(now[it].toMs, t.toSkips[it].toMs + d) }
    }

    /** [c] as it was before it was tightened; null when it isn't (any more). */
    fun undo(c: Clip): Clip? = of(c)?.let { t ->
        val d = c.startMs - t.toStartMs
        val was = c.copy(startMs = t.startMs + d, endMs = t.endMs + d, skips = t.skips.map { Skip(it.fromMs + d, it.toMs + d) }, tight = null)
        // moved since: something else has placed it, and its word on that stands
        if (d != 0L) return@let was
        // each mark goes back only while it is as Tighten's own change left it
        fun <T> back(now: T, left: T, before: T) = if (now == left) before else now
        was.copy(unplaced = back(c.unplaced, false, t.unplaced), timed = back(c.timed, false, t.timed),
            ownOnly = back(c.ownOnly, t.ownOnly || t.unplaced && c.ownFile.isNotEmpty(), t.ownOnly),
            // in their old order; a mark cleared by something else since (a note typed) stays cleared
            guessed = t.guessed.filter { it in c.guessed || it == "times" || it == "sound" } + c.guessed.filter { it !in t.guessed })
    }

    /** How much shorter [after] is than [before], by the whole seconds the two are shown with, so the figures agree. */
    fun shorterMs(before: Long, after: Long): Long = (before / 1000 - after / 1000) * 1000

    /** How much quiet Tighten took out of [c]. */
    fun cutOutMs(c: Clip): Long = undo(c)?.let { shorterMs(it.keptMs, c.keptMs) } ?: 0
}
