package dev.sharptalons.obsdirector.core

import kotlinx.serialization.Serializable

/** What a clip needs listening to, and how the result joins what it has. */
internal enum class CaptionNeed { NEW, GROWN, AGAIN }

/** A clip's listening as far as it has got: kept after every piece, so it carries on where it was. */
@Serializable
internal data class CaptionWork(
    val need: String,
    val asked: String,
    val ranges: List<Pair<Long, Long>>,
    /** how far in the range it is on has been listened to */
    val at: Long,
    val range: Int = 0,
    /** the language found, when it is to find out by itself; used for the rest of the clip */
    val language: String = "",
    val lines: List<CaptionLine> = emptyList(),
    /** begun on the piece at [at] and never came back: the app died in it */
    val tries: Int = 0,
)

/** The listener, so the rest can be tried without it. Times are in the sound given. Null: stopped or failed. */
internal interface CaptionEar {
    fun speech(sound: FloatArray): List<Pair<Long, Long>>?
    fun hear(sound: FloatArray, atMs: Long, language: String): Heard?
}

internal object CaptionListen {
    /** how much sound is held at a time */
    const val WINDOW_MS = 60_000L
    /** speech that reaches this near the window's end may go on: it is left for the next window */
    private const val EDGE_MS = 2_000L
    /** a clip longer than this many ms past what was listened to has grown */
    private const val GREW_MS = 500L
    /** the old sound listened to again beside a new stretch, so a word at the join is heard whole */
    private const val AGAIN_MS = 2_000L

    fun need(clip: Clip, c: Captions?, on: Boolean, onSince: Long, asked: Boolean): CaptionNeed? = when {
        asked -> if (c == null) CaptionNeed.NEW else CaptionNeed.AGAIN
        !on -> null
        c == null -> CaptionNeed.NEW.takeIf { clip.createdAt >= onSince }
        clip.startMs < c.fromMs - GREW_MS || clip.endMs > c.toMs + GREW_MS -> CaptionNeed.GROWN
        else -> null
    }

    /** The stretches of session time to listen to: the whole clip, cut-outs and all, or only what it grew by. */
    fun ranges(clip: Clip, c: Captions?, need: CaptionNeed): List<Pair<Long, Long>> =
        if (need != CaptionNeed.GROWN || c == null) listOf(clip.startMs to clip.endMs)
        else listOfNotNull(
            (clip.startMs to minOf(clip.endMs, c.fromMs + AGAIN_MS)).takeIf { clip.startMs < c.fromMs - GREW_MS },
            (maxOf(clip.startMs, c.toMs - AGAIN_MS) to clip.endMs).takeIf { clip.endMs > c.toMs + GREW_MS },
        )

    fun percent(work: CaptionWork, partOfPiece: Long = 0): Int {
        val total = work.ranges.sumOf { it.second - it.first }.coerceAtLeast(1)
        val done = work.ranges.take(work.range).sumOf { it.second - it.first } +
            (work.ranges.getOrNull(work.range)?.let { work.at - it.first } ?: 0) + partOfPiece
        return (done * 100 / total).toInt().coerceIn(0, 99)
    }

    /**
     * Listens on from where [start] is, a window at a time and each piece of speech on its own. [sound] gives 16 kHz mono
     * of a stretch of session time; [keep] says which words are wanted; [save] is told after every step. Returns the work
     * finished, or null when [go] said to stop (or the listener did): what [save] was given last carries it on.
     */
    fun listen(start: CaptionWork, ear: CaptionEar, sound: (Long, Long) -> FloatArray?, keep: (CaptionWord) -> Boolean,
               go: () -> Boolean, save: (CaptionWork) -> Unit, newId: () -> String,
               heard: (CaptionWork, Long) -> Unit = { _, _ -> }): CaptionWork? {
        var w = start
        while (w.range < w.ranges.size) {
            val end = w.ranges[w.range].second
            if (w.at >= end) {
                w = w.copy(range = w.range + 1, at = w.ranges.getOrNull(w.range + 1)?.first ?: end)
                save(w)
                continue
            }
            if (!go()) return null
            val from = w.at
            val to = minOf(end, from + WINDOW_MS)
            val window = sound(from, to) ?: return null
            val peaks = CaptionLines.peaks(window)
            val speech = ear.speech(window) ?: return null
            var pieces = CaptionLines.pieces(speech, peaks)
            var next = to
            if (to < end) {
                // (a piece is at most 28 s, so one left for later starts well inside the window)
                pieces.firstOrNull { it.second > to - from - EDGE_MS }?.let { late ->
                    next = from + (late.first - 200).coerceAtLeast(1)
                    pieces = pieces.takeWhile { it.first < late.first }
                }
            }
            for (piece in pieces) {
                if (!go()) return null
                val a = (piece.first * 16).toInt().coerceIn(0, window.size)
                val b = (piece.second * 16).toInt().coerceIn(a, window.size)
                val begun = w.copy(at = from + piece.first, tries = w.tries + 1)
                save(begun)
                heard(begun, piece.second - piece.first)
                val got = ear.hear(window.copyOfRange(a, b), from + piece.first, w.language.ifEmpty { w.asked })
                // stopped on purpose isn't a try that failed
                if (got == null) { save(begun.copy(tries = w.tries)); return null }
                var lines = w.lines
                var language = w.language
                if (!CaptionLines.nothingSaid(got)) {
                    val words = CaptionLines.words(got.tokens, got.language.ifEmpty { w.asked })
                    if (words.isNotEmpty() && !CaptionLines.looping(words)) {
                        if (language.isEmpty() && got.language.isNotEmpty()) language = got.language
                        // only words inside the piece: the listener can put one after its end
                        // British English is what is asked for by "en": its spelling, before lines are measured
                        val spelt = if (w.asked == "en") BritishSpelling.words(words, lines.lastOrNull()?.words?.lastOrNull()?.text) else words
                        val wanted = spelt.map { it.copy(fromMs = it.fromMs.coerceIn(from + piece.first, from + piece.second),
                            toMs = it.toMs.coerceIn(from + piece.first, from + piece.second)) }.filter(keep)
                        lines = lines + CaptionLines.lines(CaptionLines.split(wanted), peaks, from, newId,
                            afterMs = lines.lastOrNull()?.toMs?.takeIf { it <= from + piece.second } ?: 0)
                    }
                }
                w = w.copy(at = from + piece.second, lines = lines, language = language, tries = 0)
                save(w)
            }
            w = w.copy(at = maxOf(next, w.at), tries = 0)
            save(w)
        }
        return w
    }

    /** The clip's captions with [work] done, on top of [c] as it is now (the person may have changed it meanwhile). */
    fun finished(clipId: String, c: Captions?, work: CaptionWork, need: CaptionNeed, now: Long): Captions {
        val from = work.ranges.minOf { it.first }
        val to = work.ranges.maxOf { it.second }
        val language = work.language.ifEmpty { work.asked }
        if (c == null) return Captions(clipId, language, from, to, CaptionLines.apart(work.lines.sortedBy { it.fromMs }) { false }, now)
        val keep = if (need != CaptionNeed.AGAIN) c.lines
            else c.lines.filter { it.edited || it.toMs <= from || it.fromMs >= to }
        val out = c.copy(language = if (need == CaptionNeed.AGAIN) language else c.language,
            fromMs = minOf(c.fromMs, from), toMs = maxOf(c.toMs, to), lines = CaptionLines.join(keep, work.lines), madeAt = now)
        // corrected translations move to the lines written now
        return CaptionTracks.rewritten(c, out)
    }

    /** Which words this work wants: of a clip that grew, those of the new stretch; else those no edited line has. */
    fun wanted(c: Captions?, need: CaptionNeed): (CaptionWord) -> Boolean {
        if (c == null) return { true }
        val edited = c.lines.filter { it.edited }
        return { w ->
            val mid = (w.fromMs + w.toMs) / 2
            (need != CaptionNeed.GROWN || mid < c.fromMs || mid >= c.toMs) && edited.none { mid >= it.fromMs && mid < it.toMs }
        }
    }
}
