package dev.sharptalons.obsdirector.core

/**
 * Which clips take their sound from a synced OBS copy, and how a clip's sound is put together
 * from the two. Pure, so every case can be tested.
 *
 * A clip qualifies when part of it lies inside a stretch OBS was recording, that recording is
 * synced to this phone from OBS's track 1 and lined up with the live copy, and (unless Settings
 * say every clip) the live copy has a hole within half a second of the clip.
 */
object ClipRepair {
    /** How far either side of a clip a hole in the live copy still counts as the clip's. */
    const val NEAR_MS = 500L

    /** A stretch of the session OBS was recording, whose synced copy lines up [alignMs] later. */
    data class Source(val span: ObsSpan, val path: String, val alignMs: Double)

    /** One part of a clip's sound: from the synced copy at [fileMs] on, or the live copy. */
    data class Part(val fromMs: Long, val toMs: Long, val obsPath: String? = null, val fileMs: Double = 0.0) {
        val obs: Boolean get() = obsPath != null
    }

    /** The lined-up OBS copies covering a session, from its spans and what is synced. */
    fun sources(rec: Recording, synced: Map<String, ObsRecordingSync>): List<Source> =
        rec.obs.mapNotNull { sp ->
            val s = synced[sp.file] ?: return@mapNotNull null
            val align = sp.alignMs ?: return@mapNotNull null
            if (s.state != Sync.SYNCED || !s.trackMatchesLive || s.localPath.isEmpty() || sp.alignFailed) null
            else Source(sp, s.localPath, align)
        }

    /** Whether [c] should take the OBS sound: inside a lined-up copy and, unless [everyClip], choppy. */
    fun qualifies(c: Clip, rec: Recording, sources: List<Source>, everyClip: Boolean): Boolean {
        if (sources.none { it.span.fromMs < c.endMs && it.span.toMs > c.startMs }) return false
        if (everyClip) return true
        return choppy(c, rec)
    }

    /** The live copy has a hole within [NEAR_MS] of the clip. */
    fun choppy(c: Clip, rec: Recording): Boolean =
        rec.sessionGaps.any { g -> g.atMs < c.endMs + NEAR_MS && g.atMs + g.lengthMs > c.startMs - NEAR_MS }

    /** How much of the clip's live copy is holes, in ms (for "This clip had 2 s of dropouts"). */
    fun dropoutMs(c: Clip, rec: Recording): Long = rec.sessionGaps.sumOf { g ->
        (minOf(g.atMs + g.lengthMs, c.endMs) - maxOf(g.atMs, c.startMs)).coerceAtLeast(0)
    }

    /**
     * The sound for [fromMs]..[toMs] of the session, in order and without gaps or overlaps: the
     * synced copy where a source covers it, the live copy elsewhere (before OBS started, while
     * it was paused, after it stopped).
     */
    fun plan(fromMs: Long, toMs: Long, sources: List<Source>): List<Part> {
        val out = ArrayList<Part>()
        var at = fromMs
        for (s in sources.sortedBy { it.span.fromMs }) {
            val a = maxOf(at, s.span.fromMs)
            val b = minOf(toMs, s.span.toMs)
            if (b <= a) continue
            if (a > at) out += Part(at, a)
            // the copy's own time for session time a: where the span started in the file, plus how far in, plus the alignment
            out += Part(a, b, s.path, s.span.fileStartMs + (a - s.span.fromMs) + s.alignMs)
            at = b
            if (at >= toMs) break
        }
        if (at < toMs) out += Part(at, toMs)
        return out
    }
}
