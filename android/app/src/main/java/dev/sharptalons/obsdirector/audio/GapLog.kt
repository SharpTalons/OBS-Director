package dev.sharptalons.obsdirector.audio

import dev.sharptalons.obsdirector.core.Gap

/**
 * Where a session's saved audio has holes (lost packets that couldn't be got back), in session
 * time, so the app knows which clips came out choppy. Runs less than [mergeMs] apart count as one.
 * Adding to an open run allocates nothing; a new run closes the last one into the list.
 */
class GapLog(private val mergeMs: Long = 20) {
    private val done = ArrayList<Gap>()
    private var start = -1L
    private var end = -1L

    /** [lengthMs] of filled-in sound at session time [atMs]. */
    fun add(atMs: Long, lengthMs: Long) {
        if (start >= 0 && atMs - end < mergeMs) {
            if (atMs + lengthMs > end) end = atMs + lengthMs
            return
        }
        close()
        start = atMs
        end = atMs + lengthMs
    }

    private fun close() {
        if (start >= 0) done.add(Gap(start, end - start))
        start = -1
    }

    /** Every gap so far, the open one included. */
    fun snapshot(): List<Gap> = if (start >= 0) done + Gap(start, end - start) else ArrayList(done)

    /** Starts from what was saved before (a session carried on after the app restarted). */
    fun restore(gaps: List<Gap>) { done.clear(); done.addAll(gaps); start = -1 }
}
