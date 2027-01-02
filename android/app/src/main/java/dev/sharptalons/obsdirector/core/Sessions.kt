package dev.sharptalons.obsdirector.core

import kotlin.math.abs

/**
 * When one session goes on, and when two that an older version split are one. Pure, so every case can be tested.
 */
object Sessions {
    /** back within this and the same session goes on */
    const val BREAK_MS = 10 * 60_000L

    /** the wall moment [r]'s last sound arrived; older versions didn't note it */
    fun lastAt(r: Recording): Long = if (r.lastAt > 0) r.lastAt else r.startedAt + r.durationMs

    /** Where in the recording's own time the last stretch of [file] ended, when it is the session's last one. */
    private fun fileEnd(spans: List<ObsSpan>, file: String): Pair<ObsSpan, Long>? =
        spans.maxByOrNull { it.toMs }?.takeIf { it.file == file }?.let { it to it.fileStartMs + (it.toMs - it.fromMs) }

    /**
     * Whether OBS is still making the recording [spans] (of a session [posMs] long) ended in: the same name, and its time
     * moved on by no more than the time that has passed ([awayMs]).
     */
    fun sameRecording(spans: List<ObsSpan>, posMs: Long, awayMs: Long, recording: Boolean, file: String, fileMs: Long): Boolean {
        if (!recording || file.isBlank()) return false
        val (span, end) = fileEnd(spans, file) ?: return false
        return fileMs > end && fileMs - end <= awayMs + (posMs - span.toMs) + 60_000
    }

    /** The ended session to open again for sound arriving [now], or null: a new one. */
    fun resumable(recs: List<Recording>, now: Long, recording: Boolean, file: String, fileMs: Long): Recording? {
        val r = recs.filter { it.session && !it.live && !it.rebuilt }.maxByOrNull(::lastAt) ?: return null
        val away = now - lastAt(r)
        if (away < 0) return null
        return r.takeIf { away <= BREAK_MS || sameRecording(r.obs, r.durationMs, away, recording, file, fileMs) }
    }

    /**
     * How much later the session's clock must be put: the time really away, by the recording's own time where that says the
     * same (a pause in OBS holds it back, and then the phone's clock counts).
     */
    fun awayMs(spans: List<ObsSpan>, posMs: Long, wallMs: Long, recording: Boolean, file: String, fileMs: Long): Long {
        val end = if (recording) fileEnd(spans, file) else null
        val byFile = end?.let { (span, at) -> fileMs - at - (posMs - span.toMs) }
        return (if (byFile != null && abs(byFile - wallMs) < 5_000) byFile else wallMs).coerceAtLeast(0)
    }

    private fun length(r: Recording) = maxOf(r.durationMs, r.segments.maxOfOrNull { it.endMs } ?: 0)
    private fun known(r: Recording) = r.segments.isEmpty() || r.envelope.size * 100L >= r.segments.maxOf { it.endMs } - 2_000

    /**
     * How much later [b]'s times are on [a]'s clock, when the two are surely one session split while one OBS recording ran;
     * null when they aren't, or it can't be told.
     */
    fun joinAt(a: Recording, b: Recording): Long? {
        if (listOf(a, b).any { !it.session || it.live || it.rebuilt || it.startGuessed || it.silence != null || !known(it) }) return null
        if (b.startedAt <= a.startedAt || b.startedAt < a.startedAt + length(a) - 5_000) return null
        val last = a.obs.maxByOrNull { it.toMs } ?: return null
        val next = b.obs.minByOrNull { it.fromMs } ?: return null
        if (last.file != next.file || next.fileStartMs < last.fileStartMs + (last.toMs - last.fromMs) - 1_000) return null
        // both say the recording began at about the same moment
        val first = a.obs.filter { it.file == last.file }.minBy { it.fromMs }
        val began = a.startedAt + first.fromMs - first.fileStartMs
        val later = b.startedAt + next.fromMs - next.fileStartMs - began
        if (later < -5_000 || later > BREAK_MS) return null
        if (a.clips.any { x -> b.clips.any { it.id == x.id } }) return null
        val wall = b.startedAt - a.startedAt
        val byFile = began - a.startedAt + next.fileStartMs - next.fromMs
        val by = (if (abs(byFile - wall) < 5_000) byFile else wall) / 100 * 100
        return by.takeIf { it >= length(a) }
    }

    /** [c] with every time in it [by] later. */
    fun later(c: Clip, by: Long): Clip {
        fun skips(l: List<Skip>) = l.map { Skip(it.fromMs + by, it.toMs + by) }
        return c.copy(startMs = c.startMs + by, endMs = c.endMs + by, skips = skips(c.skips),
            ownFromMs = if (c.ownFile.isEmpty()) c.ownFromMs else c.ownFromMs + by, ownToMs = if (c.ownFile.isEmpty()) c.ownToMs else c.ownToMs + by,
            repairedFromMs = if (c.repairedFile.isEmpty()) c.repairedFromMs else c.repairedFromMs + by,
            repairedToMs = if (c.repairedFile.isEmpty()) c.repairedToMs else c.repairedToMs + by,
            tight = c.tight?.let { t -> t.copy(startMs = t.startMs + by, endMs = t.endMs + by, skips = skips(t.skips),
                toStartMs = t.toStartMs + by, toEndMs = t.toEndMs + by, toSkips = skips(t.toSkips)) })
    }

    /** The one session [a] and [b] make, [b]'s times [by] later; the time between is time away. */
    fun joined(a: Recording, b: Recording, by: Long): Recording {
        val end = length(a)
        val away = listOfNotNull(Gap(end, by - end).takeIf { by - end > 0 })
        fun gaps(l: List<Gap>) = l.map { Gap(it.atMs + by, it.lengthMs) }
        val envelope = ArrayList<Float>(a.envelope.take((end / 100).toInt()))
        while (envelope.size < by / 100) envelope.add(0f)
        envelope.addAll(b.envelope)
        return a.copy(
            durationMs = by + length(b), clips = (a.clips + b.clips.map { later(it, by) }).sortedBy { it.startMs },
            segments = a.segments + b.segments.map { AudioSeg(it.name, it.startMs + by, it.endMs + by) },
            obs = a.obs + b.obs.map { it.copy(fromMs = it.fromMs + by, toMs = it.toMs + by) },
            sessionGaps = a.sessionGaps + away + gaps(b.sessionGaps), away = a.away + away + gaps(b.away),
            swapFills = a.swapFills + gaps(b.swapFills), envelope = envelope, lastAt = lastAt(b),
        )
    }
}
