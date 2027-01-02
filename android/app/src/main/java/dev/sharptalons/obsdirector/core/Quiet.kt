package dev.sharptalons.obsdirector.core

/**
 * What counts as no sound in a session, and which of its one-minute pieces at the start and the end hold none. Pure.
 * The loudness is the phone's own, one value per 100 ms: the square root of the loudest sample.
 */
object Quiet {
    /** under this is not even faint sound */
    private const val FAINT = 0.0015f
    /** a hiss this low, and flat for the whole minute, is no sound either */
    private const val HISS = 0.006f
    /** stands for loudness nobody knows: barely drawn, and not silence */
    const val UNKNOWN = 0.1f
    /** how much silence is left before the first sound and after the last */
    const val ROOM_MS = 60_000L
    /** either side of a clip: its own copy of the sound reaches this far */
    private const val BY_CLIP_MS = 10_000L

    private fun peak(v: Float) = v * v

    /** Whether [fromMs]..[toMs] holds no sound. In doubt (the loudness isn't known there) it does. */
    fun silent(envelope: List<Float>, fromMs: Long, toMs: Long): Boolean {
        val a = (fromMs / 100).toInt()
        if (envelope.size * 100L < toMs - 1_000 || a < 0 || a >= envelope.size) return false
        var low = Float.MAX_VALUE
        var high = 0f
        for (i in a until minOf(envelope.size, maxOf(a + 1, (toMs / 100).toInt()))) {
            val p = peak(envelope[i])
            low = minOf(low, p); high = maxOf(high, p)
        }
        return high < FAINT || high < HISS && high <= low * 2
    }

    /** What must stay whatever it holds: where clips are, and what OBS recorded. */
    fun held(r: Recording): List<LongRange> =
        r.clips.map { (it.startMs - BY_CLIP_MS)..(it.endMs + BY_CLIP_MS) } + r.obs.map { it.fromMs until it.toMs }

    /**
     * The pieces of [segments] that may go: silent ones more than [ROOM_MS] before the first sound and, once the session is
     * [over], after the last. [keep]: stretches never touched. [posMs]: how far the session has got. The newest piece stays.
     */
    fun cuttable(envelope: List<Float>, segments: List<AudioSeg>, keep: List<LongRange>, over: Boolean, posMs: Long): List<AudioSeg> {
        // only the one-minute pieces: a sound made anew with OBS's in it is left as it is
        if (segments.any { Swapper.isSwapName(it.name) }) return emptyList()
        val pieces = segments.sortedBy { it.startMs }
        val quiet = pieces.map { silent(envelope, it.startMs, it.endMs) }
        val first = quiet.indexOf(false)
        val last = quiet.lastIndexOf(false)
        fun loud(i: Int) = peak(envelope[i]) >= FAINT
        fun windows(p: AudioSeg) = (p.startMs / 100).toInt() until minOf(envelope.size, (p.endMs / 100).toInt())
        val from = if (first < 0) null else windows(pieces[first]).firstOrNull(::loud)?.let { it * 100L } ?: pieces[first].startMs
        val to = if (last < 0) null else windows(pieces[last]).lastOrNull(::loud)?.let { it * 100L + 100 } ?: pieces[last].endMs
        val before = minOf(from ?: posMs, posMs) - ROOM_MS
        return pieces.filterIndexed { i, p ->
            quiet[i] && i < pieces.lastIndex + (if (over && to != null) 1 else 0) &&
                ((first < 0 || i < first) && p.endMs <= before || over && to != null && i > last && p.startMs >= to + ROOM_MS) &&
                keep.none { it.first < p.endMs && it.last >= p.startMs }
        }
    }

    /** [r] with the pieces [cut] (their files [bytes] long in all) let go, and noted, so their files are known to be gone. */
    fun without(r: Recording, cut: List<AudioSeg>, bytes: Long): Recording {
        val names = cut.mapTo(HashSet()) { it.name }
        val left = r.segments.filter { it.name !in names }
        if (cut.isEmpty() || left.isEmpty()) return r
        val was = r.silence ?: Silence()
        val start = left.minOf { it.startMs }
        val end = left.maxOf { it.endMs }
        return r.copy(segments = left, silence = Silence(
            fromMs = if (cut.any { it.startMs < start }) start else was.fromMs,
            toMs = if (cut.any { it.endMs > end }) end else was.toMs,
            cutMs = was.cutMs + cut.sumOf { it.endMs - it.startMs },
            bytes = was.bytes + bytes,
            files = was.files + names))
    }

    /** No sound at all, no clip and no OBS recording: nothing to keep. Never one a rescue put together. */
    fun empty(r: Recording, envelope: List<Float> = r.envelope): Boolean {
        if (!r.session || r.rebuilt || r.clips.isNotEmpty() || r.obs.isNotEmpty()) return false
        if (r.segments.any { Swapper.isSwapName(it.name) }) return false
        // by the minute, over what was saved; a session with nothing saved, over all of it
        val parts = r.segments.map { it.startMs to it.endMs }.ifEmpty {
            (0 until r.durationMs step 60_000).map { it to minOf(r.durationMs, it + 60_000) }
        }
        return parts.all { (a, b) -> b - a < 100 || silent(envelope, a, b) }
    }
}
