package dev.sharptalons.obsdirector.core

/**
 * Tighten: cuts out the quiet parts of a clip, from the loudest sample (0..1) of every 10 ms of its own sound. The same
 * rules as the PC's editor (clip-cutter/clip-model.cpp, Outline::quietLevel, tighten and silences).
 */
object Tighten {
    const val PEAK_MS = 10L
    /** kept before the first sound and after the last */
    const val LEAD_MS = 150L
    /** how far in from each end it looks for that sound */
    const val LOOK_MS = 4_000L
    /** the shortest pause worth cutting, and what is left of it on each side */
    const val PAUSE_MS = 1_500L
    const val KEEP_MS = 200L

    /** Below this is a pause: a little above the room's quiet (its 15th loudest percent). */
    fun quietLevel(peaks: FloatArray): Float {
        if (peaks.isEmpty()) return 0.02f
        val sorted = peaks.copyOf().also { it.sort() }
        return (sorted[(sorted.size * 0.15).toInt()] * 2f + 0.01f).coerceIn(0.015f, 0.12f)
    }

    /** A clip's sound: [peaks] from [startMs] on, and what counts as quiet in it. */
    class Sound(val startMs: Long, val peaks: FloatArray, val quiet: Float = quietLevel(peaks)) {
        val endMs: Long get() = startMs + peaks.size * PEAK_MS
        fun at(ms: Long): Float = peaks.getOrElse(((ms - startMs) / PEAK_MS).toInt()) { 0f }
    }

    /** The quiet start and end of [from]..[to] trimmed to [LEAD_MS]; both as they were when under a second would be left. */
    fun ends(s: Sound, from: Long, to: Long): Pair<Long, Long> {
        var a = from
        var b = to
        var t = from
        while (t < minOf(to, from + LOOK_MS)) {
            if (s.at(t) >= s.quiet) { a = maxOf(from, t - LEAD_MS); break }
            t += PEAK_MS
        }
        t = to
        while (t > maxOf(a, to - LOOK_MS)) {
            if (s.at(t) >= s.quiet) { b = minOf(to, t + LEAD_MS); break }
            t -= PEAK_MS
        }
        return if (b - a < 1000) from to to else a to b
    }

    /** Pauses of at least [minMs] inside [from]..[to] (not at its very edges), each with [KEEP_MS] left on both sides. */
    fun silences(s: Sound, from: Long, to: Long, skips: List<Skip>, minMs: Long = PAUSE_MS): List<Skip> {
        val found = ArrayList<Skip>()
        var run = -1L
        val a = maxOf(from, s.startMs)
        val b = minOf(to, s.endMs)
        var t = a
        while (t <= b) {
            val still = t < b && s.at(t) < s.quiet && skips.none { t >= it.fromMs && t < it.toMs }
            if (still && run < 0) run = t
            if (!still && run >= 0) {
                if (t - run >= minMs && run > from && t < to) found += Skip(run + KEEP_MS, t - KEEP_MS)
                run = -1
            }
            t += PEAK_MS
        }
        return found
    }

    /**
     * What Tighten would make of [clip]: the clip [made], the stretches that newly go ([gone]), how much of that is at the
     * two ends, and how many pauses with how much in all.
     */
    data class Plan(val made: Clip, val gone: List<Skip>, val endsMs: Long, val pauses: Int, val pausesMs: Long) {
        val nothing: Boolean get() = gone.isEmpty()
    }

    fun plan(clip: Clip, s: Sound, atEnds: Boolean = true, inMiddle: Boolean = true, minMs: Long = PAUSE_MS): Plan {
        val cuts = clip.cleanSkips()
        val (from, to) = if (atEnds) ends(s, clip.startMs, clip.endMs) else clip.startMs to clip.endMs
        val trimmed = clip.copy(startMs = from, endMs = to, skips = cuts).let { it.copy(skips = it.cleanSkips()) }
        val pauses = if (inMiddle) silences(s, from, to, trimmed.skips, minMs) else emptyList()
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
