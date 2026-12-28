package dev.sharptalons.obsdirector.core

/**
 * What a clip's live copy lost: the holes in it, for the words about a clip. (Its clean sound now comes with the whole
 * session, see [SessionSwap].) Pure, so every case can be tested.
 */
object ClipRepair {
    /** How far either side of a clip a hole in the live copy still counts as the clip's. */
    const val NEAR_MS = 500L

    /** The live copy has a hole within [NEAR_MS] of the clip. */
    fun choppy(c: Clip, rec: Recording): Boolean =
        rec.sessionGaps.any { g -> g.atMs < c.endMs + NEAR_MS && g.atMs + g.lengthMs > c.startMs - NEAR_MS }

    /** How much of the clip's live copy is holes, in ms (for "This clip had 2 s of dropouts"). */
    fun dropoutMs(c: Clip, rec: Recording): Long = rec.sessionGaps.sumOf { g ->
        (minOf(g.atMs + g.lengthMs, c.endMs) - maxOf(g.atMs, c.startMs)).coerceAtLeast(0)
    }
}
