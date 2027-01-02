package dev.sharptalons.obsdirector.core

import kotlinx.serialization.Serializable

/** How a second caption stands: made by the computer, corrected by the person, or behind the first language's words. */
enum class TrackState { MADE, CORRECTED, STALE }

/**
 * A second caption: [text] over the first language's lines [of] (their ids, one after another; more than one when the
 * translation was too short for them all). [was]: their words when it was made or last checked. Its times are always
 * theirs. (A line kept is [TrackState.MADE] or [TrackState.CORRECTED]; stale is worked out, see [CaptionTracks.state].)
 */
@Serializable
data class TrackLine(val id: String, val of: List<String>, val text: String, val was: String, val state: TrackState = TrackState.MADE)

/** A clip's captions in another language. The first language (the [Captions]' own lines) stays the master. */
@Serializable
data class CaptionTrack(val lang: String, val lines: List<TrackLine> = emptyList())

/** A row of a second language's page: the translation (null: not made yet) and the first language's lines under it. */
data class TrackRow(val line: TrackLine?, val of: List<CaptionLine>, val state: TrackState?) {
    val fromMs: Long get() = of.first().fromMs
    val toMs: Long get() = of.last().toMs
    val key: String get() = line?.id ?: of.first().id
}

/** The changes to second captions, as sums over [Captions]. Pure. */
object CaptionTracks {
    /** a sentence longer than this is translated in pieces */
    private const val MOST_WORDS = 30
    /** a pause longer than this ends a sentence, whatever the punctuation */
    private const val PAUSE_MS = 2500L
    private const val ENDS = ".!?…。！？؟۔।"

    private fun norm(s: String) = s.filterNot { it.isWhitespace() }

    /** the words of [lines] as one text; [language] written without spaces is joined without */
    fun words(lines: List<CaptionLine>, language: String): String =
        lines.joinToString(if (Languages.isUnspaced(language)) "" else " ") { l ->
            if (Languages.isUnspaced(language)) l.words.joinToString("") { it.text } else l.text
        }.trim()

    fun track(c: Captions, lang: String): CaptionTrack? = c.tracks.firstOrNull { it.lang == lang }

    private fun put(c: Captions, t: CaptionTrack): Captions =
        if (track(c, t.lang) == t) c else c.copy(tracks = c.tracks.map { if (it.lang == t.lang) t else it })

    fun add(c: Captions, lang: String): Captions = if (track(c, lang) != null) c else c.copy(tracks = c.tracks + CaptionTrack(lang))
    fun remove(c: Captions, lang: String): Captions = if (track(c, lang) == null) c else c.copy(tracks = c.tracks.filterNot { it.lang == lang })

    /** [lines] as sentences: to the punctuation that ends one, a long pause, or about [MOST_WORDS] words. */
    fun sentences(lines: List<CaptionLine>): List<List<CaptionLine>> {
        val out = ArrayList<List<CaptionLine>>()
        var now = ArrayList<CaptionLine>()
        var count = 0
        for ((i, l) in lines.withIndex()) {
            now.add(l)
            count += l.words.size
            val next = lines.getOrNull(i + 1)
            val ends = l.text.trimEnd('"', '\'', '”', '’', ')', ' ').lastOrNull()?.let { it in ENDS } == true
            if (next == null || ends || next.fromMs - l.toMs > PAUSE_MS || count + next.words.size > MOST_WORDS) {
                out += now; now = ArrayList(); count = 0
            }
        }
        return out
    }

    /**
     * The second captions brought in step with the first language's lines after any change to those: a line split keeps its
     * translation over both halves, lines joined keep theirs as one, and a translation of lines that are gone goes. Words
     * that changed are not touched here (see [state] and [pending]).
     */
    fun follow(c: Captions): Captions {
        if (c.tracks.all { it.lines.isEmpty() }) return c
        val at = c.lines.withIndex().associate { it.value.id to it.index }
        fun now(ids: List<String>) = norm(words(ids.mapNotNull { id -> at[id]?.let { c.lines[it] } }, c.language))
        var changed = false
        val tracks = c.tracks.map { t ->
            var lines = t.lines.map { l -> l.copy(of = l.of.filter { it in at }.sortedBy { at.getValue(it) }) }
            val taken = lines.flatMapTo(HashSet()) { it.of }
            // lines written again come with new ids: the same words are the same line
            lines = lines.map { l ->
                if (l.of.isNotEmpty()) return@map l
                val run = run(c.lines, taken, norm(l.was), c.language) ?: return@map l
                taken += run
                l.copy(of = run)
            }
            // a split line: what was cut off it belongs to it still
            lines = lines.map { l ->
                var of = l.of
                while (of.isNotEmpty() && now(of) != norm(l.was)) {
                    val next = c.lines.getOrNull(at.getValue(of.last()) + 1)?.takeIf { it.id !in taken } ?: break
                    if (!norm(l.was).startsWith(now(of + next.id))) break
                    of = of + next.id
                    taken += next.id
                }
                l.copy(of = of)
            }
            // lines joined: the translations of both, one after the other
            val joined = ArrayList<TrackLine>()
            for (l in lines) {
                val before = joined.lastOrNull()
                val both = before?.let { (it.of + l.of).distinct().sortedBy { id -> at.getValue(id) } }
                if (before != null && now(before.of) != norm(before.was) && both!!.isNotEmpty() && now(both) == norm(before.was + l.was)) {
                    val space = if (Languages.isUnspaced(t.lang)) "" else " "
                    joined[joined.lastIndex] = before.copy(of = both, text = listOf(before.text, l.text).filter { it.isNotEmpty() }.joinToString(space),
                        was = before.was + " " + l.was, state = maxOf(before.state, l.state))
                } else joined += l
            }
            val kept = joined.filter { it.of.isNotEmpty() }.sortedBy { at.getValue(it.of.first()) }
            if (kept != t.lines) changed = true
            t.copy(lines = kept)
        }
        return if (changed) c.copy(tracks = tracks) else c
    }

    /**
     * [now], the captions [old] written again (with [old]'s translations still): a translation the person corrected (or one
     * behind) whose lines went and whose words [follow] can't find moves to the new lines over most of its time, as it is,
     * so it shows as behind. Two on the same lines are joined in order. With no new line over its time at all, it goes.
     */
    fun rewritten(old: Captions, now: Captions): Captions {
        if (old.tracks.all { it.lines.isEmpty() }) return now
        val followed = follow(now)
        val was = old.lines.associateBy { it.id }
        val at = followed.lines.withIndex().associate { it.value.id to it.index }
        return followed.copy(tracks = followed.tracks.map { t ->
            val before = track(old, t.lang) ?: return@map t
            fun from(l: TrackLine) = l.of.mapNotNull(was::get).minOfOrNull { it.fromMs }
            val hand = before.lines.filter { state(old, before, it).let { s -> s == TrackState.CORRECTED || s == TrackState.STALE } }
            val started = hand.associate { it.id to (from(it) ?: 0L) }
            var lines = t.lines
            for (l in hand.sortedBy { started.getValue(it.id) }) {
                // still there: under its own name, or joined into another
                if (lines.any { it.id == l.id || it.text.contains(l.text) && norm(it.was).contains(norm(l.was)) }) continue
                val a = from(l) ?: continue
                val b = l.of.mapNotNull(was::get).maxOf { it.toMs }
                fun over(n: CaptionLine) = minOf(n.toMs, b) - maxOf(n.fromMs, a)
                val near = followed.lines.filter { over(it) > 0 && it.text.isNotBlank() }
                if (near.isEmpty()) continue
                val take = near.filter { over(it) * 2 > it.toMs - it.fromMs }.ifEmpty { listOf(near.maxBy(::over)) }
                var first = take.minOf { at.getValue(it.id) }
                var last = take.maxOf { at.getValue(it.id) }
                // lines one after another: the person's translations reaching into them come along whole
                var mine: List<TrackLine>
                var touched: List<TrackLine>
                while (true) {
                    val ids = followed.lines.subList(first, last + 1).mapTo(HashSet()) { it.id }
                    touched = touching(t.copy(lines = lines), ids)
                    mine = touched.filter { it.id in started }
                    val reach = mine.flatMap { it.of }.map(at::getValue)
                    val lo = minOf(first, reach.minOrNull() ?: first)
                    val hi = maxOf(last, reach.maxOrNull() ?: last)
                    if (lo == first && hi == last) break
                    first = lo; last = hi
                }
                val all = (mine + l).sortedBy { started.getValue(it.id) }
                val space = if (Languages.isUnspaced(t.lang)) "" else " "
                val moved = TrackLine(all.first().id, followed.lines.subList(first, last + 1).map { it.id },
                    all.map { it.text }.filter { it.isNotEmpty() }.joinToString(space), all.joinToString(" ") { it.was }, TrackState.CORRECTED)
                lines = (lines - touched.toSet() + moved).sortedBy { at.getValue(it.of.first()) }
            }
            t.copy(lines = lines)
        })
    }

    /** consecutive lines nobody has, whose words are [text] */
    private fun run(lines: List<CaptionLine>, taken: Set<String>, text: String, language: String): List<String>? {
        if (text.isEmpty()) return null
        for (i in lines.indices) {
            var j = i
            while (j < lines.size && lines[j].id !in taken) {
                val got = norm(words(lines.subList(i, j + 1), language))
                if (got == text) return lines.subList(i, j + 1).map { it.id }
                if (!text.startsWith(got)) break
                j++
            }
        }
        return null
    }

    private fun changed(c: Captions, l: TrackLine, by: Map<String, CaptionLine>): Boolean =
        norm(words(l.of.mapNotNull(by::get), c.language)) != norm(l.was)

    /** the translations in [t] of any of [ids] */
    private fun touching(t: CaptionTrack, ids: Set<String>) = t.lines.filter { l -> l.of.any { it in ids } }

    /**
     * [l] as it stands: behind ([TrackState.STALE]) when its words changed and the person has corrected something in that
     * sentence; null when it is to be translated again quietly; else as it is kept.
     */
    fun state(c: Captions, t: CaptionTrack, l: TrackLine): TrackState? = state(c, t, l, c.lines.associateBy { it.id })

    private fun state(c: Captions, t: CaptionTrack, l: TrackLine, by: Map<String, CaptionLine>): TrackState? {
        if (!changed(c, l, by)) return l.state
        val mine = sentences(c.lines).filter { s -> s.any { it.id in l.of } }.flatten().mapTo(HashSet()) { it.id }
        return if (touching(t, mine).any { it.state == TrackState.CORRECTED }) TrackState.STALE else null
    }

    /**
     * What is to be translated for [lang]: stretches of first language lines, each translated as one. A sentence with words
     * that changed or lines with no translation is done whole, unless the person has corrected part of it: then only the
     * lines with none.
     */
    fun pending(c: Captions, lang: String): List<List<CaptionLine>> {
        val t = track(c, lang) ?: return emptyList()
        val by = c.lines.associateBy { it.id }
        val covered = t.lines.flatMapTo(HashSet()) { it.of }
        val out = ArrayList<List<CaptionLine>>()
        val done = HashSet<String>()
        for (s in sentences(c.lines)) {
            val ids = s.mapTo(HashSet()) { it.id }
            val mine = touching(t, ids)
            val bare = s.filter { it.id !in covered && it.text.isNotBlank() }
            if (mine.none { it.state == TrackState.CORRECTED }) {
                if (bare.isEmpty() && mine.none { changed(c, it, by) }) continue
                val all = ids + mine.flatMap { it.of }
                val run = c.lines.filter { it.id in all && it.id !in done && it.text.isNotBlank() }
                if (run.isNotEmpty()) { out += run; done += run.map { it.id } }
            } else if (bare.isNotEmpty()) {
                var run = ArrayList<CaptionLine>()
                for (l in s) {
                    if (l in bare && l.id !in done) run.add(l) else if (run.isNotEmpty()) { out += run; run = ArrayList() }
                }
                if (run.isNotEmpty()) out += run
                done += bare.map { it.id }
            }
        }
        return out
    }

    /**
     * [made] (the translation of [run], a stretch [pending] gave) put into [c] as it is now: not at all when the words
     * have changed since, or the person has corrected one of them meanwhile.
     */
    fun apply(c: Captions, lang: String, run: List<CaptionLine>, made: List<TrackLine>): Captions {
        val t = track(c, lang) ?: return c
        val by = c.lines.associateBy { it.id }
        val ids = run.mapTo(HashSet()) { it.id }
        if (run.any { by[it.id]?.text != it.text }) return c
        val old = touching(t, ids)
        if (old.any { it.state == TrackState.CORRECTED }) return c
        val at = c.lines.withIndex().associate { it.value.id to it.index }
        return put(c, t.copy(lines = (t.lines - old.toSet() + made).sortedBy { at[it.of.first()] ?: Int.MAX_VALUE }))
    }

    /** The person's words for the translation [id]. */
    fun edit(c: Captions, lang: String, id: String, text: String): Captions {
        val t = track(c, lang) ?: return c
        val l = t.lines.firstOrNull { it.id == id } ?: return c
        if (l.text == text) return c
        val by = c.lines.associateBy { it.id }
        return put(c, t.copy(lines = t.lines.map {
            if (it.id == id) it.copy(text = text, was = words(l.of.mapNotNull(by::get), c.language), state = TrackState.CORRECTED) else it
        }))
    }

    /** "Keep mine": the translation is right for the words as they are now. */
    fun keepMine(c: Captions, lang: String, id: String): Captions {
        val t = track(c, lang) ?: return c
        val l = t.lines.firstOrNull { it.id == id } ?: return c
        val by = c.lines.associateBy { it.id }
        return put(c, t.copy(lines = t.lines.map {
            if (it.id == id) it.copy(was = words(l.of.mapNotNull(by::get), c.language), state = TrackState.CORRECTED) else it
        }))
    }

    /** "Translate again": the sentence [id] is in loses its translation, so it is made anew. */
    fun again(c: Captions, lang: String, id: String): Captions {
        val t = track(c, lang) ?: return c
        val l = t.lines.firstOrNull { it.id == id } ?: return c
        val mine = sentences(c.lines).filter { s -> s.any { it.id in l.of } }.flatten().mapTo(HashSet()) { it.id }
        return put(c, t.copy(lines = t.lines - touching(t, mine + l.of).toSet()))
    }

    /**
     * Undo of [again]: the translations it took away ([removed]) go back where nobody has changed them since. A translation
     * the computer made in their place goes; one the person corrected stays, as does everything else.
     */
    fun putBack(c: Captions, lang: String, removed: List<TrackLine>): Captions {
        val t = track(c, lang) ?: return c
        val at = c.lines.withIndex().associate { it.value.id to it.index }
        var lines = t.lines
        for (r in removed) {
            if (r.of.any { it !in at }) continue
            val there = lines.filter { l -> l.of.any { it in r.of } }
            if (there.any { it.state == TrackState.CORRECTED || it in removed }) continue
            lines = lines - there.toSet() + r
        }
        return put(c, t.copy(lines = lines.sortedBy { at[it.of.first()] ?: Int.MAX_VALUE }))
    }

    /** Every line translated afresh. */
    fun againAll(c: Captions, lang: String): Captions = track(c, lang)?.let { put(c, it.copy(lines = emptyList())) } ?: c

    /** "Clear": every translation's words go and stay gone, for the person to write their own. */
    fun clear(c: Captions, lang: String): Captions {
        val t = track(c, lang) ?: return c
        val by = c.lines.associateBy { it.id }
        val have = t.lines.flatMapTo(HashSet()) { it.of }
        fun empty(id: String, of: List<String>) = TrackLine(id, of, "", words(of.mapNotNull(by::get), c.language), TrackState.CORRECTED)
        val lines = t.lines.map { empty(it.id, it.of) } + c.lines.filter { it.id !in have }.map { empty("$lang:${it.id}", listOf(it.id)) }
        val at = c.lines.withIndex().associate { it.value.id to it.index }
        return put(c, t.copy(lines = lines.sortedBy { at[it.of.first()] ?: Int.MAX_VALUE }))
    }

    /** The page's rows, over [shown] (the first language's lines as they show in the clip), in order. */
    fun rows(c: Captions, lang: String, shown: List<CaptionLine>): List<TrackRow> {
        val t = track(c, lang) ?: return emptyList()
        val of = HashMap<String, TrackLine>()
        t.lines.forEach { l -> l.of.forEach { of[it] = l } }
        val by = c.lines.associateBy { it.id }
        val out = ArrayList<TrackRow>()
        var i = 0
        while (i < shown.size) {
            val l = of[shown[i].id]
            var j = i + 1
            if (l != null) while (j < shown.size && of[shown[j].id] === l) j++
            out += TrackRow(l, shown.subList(i, j), l?.let { state(c, t, it, by) })
            i = j
        }
        return out
    }

    /** The second language as caption lines of its own, over the times of the first (for drawing on the picture). */
    fun lines(c: Captions, lang: String, shown: List<CaptionLine>): List<CaptionLine> = rows(c, lang, shown).mapNotNull { row ->
        val text = row.line?.text?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val words = if (Languages.isUnspaced(lang)) listOf(text) else text.split(' ').filter { it.isNotEmpty() }
        CaptionLine(row.line.id, row.fromMs, row.toMs, words.map { CaptionWord(it, row.fromMs, row.toMs) })
    }
}
