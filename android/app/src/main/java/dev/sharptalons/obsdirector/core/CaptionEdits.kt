package dev.sharptalons.obsdirector.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * The captions page's changes, as sums over [Captions]: what the person sees and gives is the clip's playing time, what is
 * kept is session time. A line a cut hides, and a word of a line that is in a cut, are left as they are. Every change
 * marks its line [CaptionLine.edited]; one that changes nothing gives back the very same [Captions]. Pure.
 */
object CaptionEdits {
    /** the shortest a line may be */
    const val MIN_LINE = 300L
    /** how long a new line is, where there is room */
    const val NEW_LINE = 2000L
    /** a changed word gets at least this long */
    private const val MIN_WORD = 60L

    fun tokens(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** The session time a line that ends at playing time [p] ends at: the near side of a cut. */
    private fun endAt(clip: Clip, p: Long): Long = if (p <= 0) clip.sessionAt(0) else clip.sessionAt(p - 1) + 1

    private fun hears(clip: Clip, w: CaptionWord): Boolean { val mid = (w.fromMs + w.toMs) / 2; return clip.keptParts().any { mid >= it.first && mid < it.second } }

    private fun replace(c: Captions, line: CaptionLine): Captions =
        if (c.lines.any { it == line }) c else c.copy(lines = c.lines.map { if (it.id == line.id) line else it })

    /** [words] given times over [from]..[to] (playing time) by the length of each. */
    private fun share(words: List<String>, from: Long, to: Long): List<Pair<Long, Long>> {
        val all = words.sumOf { it.length.coerceAtLeast(1) }.coerceAtLeast(1)
        var had = 0
        return words.map { w ->
            val a = from + (to - from) * had / all
            had += w.length.coerceAtLeast(1)
            a to from + (to - from) * had / all
        }
    }

    /**
     * The line [id] with the words [text]: words that are still there keep their times, how sure they were and their place;
     * changed ones share out the time between them by length.
     */
    fun retext(c: Captions, clip: Clip, id: String, text: String): Captions {
        val line = c.lines.firstOrNull { it.id == id } ?: return c
        val shownLine = c.copy(lines = listOf(line)).playing(clip).firstOrNull() ?: return c
        val (seen, hidden) = line.words.partition { hears(clip, it) }
        val old = shownLine.words
        var new = tokens(text)
        if (new == old.map { it.text }) return c
        // all its words gone: one empty word holds the line until it is left
        if (new.isEmpty()) new = listOf("")
        // the longest run of words that are in both, in order
        val n = old.size; val m = new.size
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            lcs[i][j] = if (old[i].text == new[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        val same = IntArray(m) { -1 }
        var i = 0; var j = 0
        while (i < n && j < m) when {
            old[i].text == new[j] -> { same[j] = i; i++; j++ }
            lcs[i + 1][j] >= lcs[i][j + 1] -> i++
            else -> j++
        }
        val times = arrayOfNulls<Pair<Long, Long>>(m)
        for (k in 0 until m) if (same[k] >= 0) times[k] = old[same[k]].fromMs to old[same[k]].toMs
        var k = 0
        while (k < m) {
            if (times[k] != null) { k++; continue }
            var a = k; var b = k
            while (b + 1 < m && times[b + 1] == null) b++
            fun from() = if (a > 0) times[a - 1]!!.second else shownLine.fromMs
            fun to() = if (b < m - 1) times[b + 1]!!.first else shownLine.toMs
            // too little room between its neighbours: they give up theirs too
            while (to() - from() < MIN_WORD * (b - a + 1) && (a > 0 || b < m - 1)) {
                if (b < m - 1) { b++; while (b + 1 < m && times[b + 1] == null) b++ } else { a--; while (a > 0 && times[a - 1] == null) a-- }
            }
            val got = share(new.subList(a, b + 1), from(), maxOf(from(), to()))
            for (x in a..b) times[x] = got[x - a]
            k = b + 1
        }
        val words = new.mapIndexed { x, t ->
            val at = times[x]!!
            val was = same[x].takeIf { it >= 0 }?.let { seen[it] }
            // untouched: exactly as it was
            if (was != null && at.first == old[same[x]].fromMs && at.second == old[same[x]].toMs) was
            else CaptionWord(t, clip.sessionAt(at.first), maxOf(clip.sessionAt(at.first), endAt(clip, at.second)), was?.sure ?: 1f)
        }
        return replace(c, line.copy(words = (hidden + words).sortedBy { it.fromMs }, edited = true))
    }

    /** Done on a line: its words are checked. */
    fun checked(c: Captions, id: String): Captions {
        val line = c.lines.firstOrNull { it.id == id } ?: return c
        if (line.words.none { it.unsure }) return c
        return replace(c, line.copy(words = line.words.map { if (it.unsure) it.copy(sure = 1f) else it }, edited = true))
    }

    /** The line shown as [shown] now over [from]..[to] (playing time); [by]: it moved as a whole, its words with it. */
    private fun retimed(line: CaptionLine, shown: CaptionLine, clip: Clip, from: Long, to: Long, by: Long = 0): CaptionLine {
        if (from == shown.fromMs && to == shown.toMs && by == 0L) return line
        // never backwards, whatever was stored
        @Suppress("NAME_SHADOWING") val to = maxOf(to, from + 1)
        val a = if (from == shown.fromMs && by == 0L) line.fromMs else clip.sessionAt(from)
        val b = if (to == shown.toMs && by == 0L) line.toMs else maxOf(a + 1, endAt(clip, to))
        val seen = line.words.filter { hears(clip, it) }
        var times = shown.words.map { (it.fromMs + by).coerceIn(from, to) to (it.toMs + by).coerceIn(from, to) }
        // a word squeezed to nothing: they all share the new time
        if (times.any { it.second - it.first < MIN_WORD / 3 }) times = share(shown.words.map { it.text }, from, to)
        val moved = seen.mapIndexed { i, w ->
            val (x, y) = times.getOrElse(i) { from to to }
            if (by == 0L && x == shown.words[i].fromMs && y == shown.words[i].toMs) w
            else w.copy(fromMs = clip.sessionAt(x), toMs = maxOf(clip.sessionAt(x), endAt(clip, y)))
        }
        val hidden = line.words - seen.toSet()
        return line.copy(fromMs = a, toMs = b, words = (hidden + moved).sortedBy { it.fromMs }, edited = true)
    }

    /**
     * The start of line [id] at [ms]: never over the line before, at least [MIN_LINE] long. [after]: the whole of it and
     * every line after it move by as much, as far as there is room.
     */
    fun setStart(c: Captions, clip: Clip, id: String, ms: Long, after: Boolean = false): Captions {
        val shown = c.playing(clip)
        val i = shown.indexOfFirst { it.id == id }
        if (i < 0) return c
        val me = shown[i]
        val line = c.lines.first { it.id == id }
        // the line before, shown or hidden in a cut
        val hidden = c.lines.filter { it.id != id && it.fromMs <= line.fromMs }.maxOfOrNull { it.toMs }?.let { clip.playingAt(it) } ?: 0L
        val floor = maxOf(shown.getOrNull(i - 1)?.toMs ?: 0L, hidden)
        if (!after) {
            val from = ms.coerceIn(floor, maxOf(floor, me.toMs - MIN_LINE))
            return replace(c, retimed(line, me, clip, from, maxOf(me.toMs, from + MIN_LINE)))
        }
        return shifted(c, clip, shown, i, ms - me.fromMs, floor)
    }

    /** The end of line [id] at [ms], held the same way; [after]: the lines after it move by as much. */
    fun setEnd(c: Captions, clip: Clip, id: String, ms: Long, after: Boolean = false): Captions {
        val shown = c.playing(clip)
        val i = shown.indexOfFirst { it.id == id }
        if (i < 0) return c
        val me = shown[i]
        val next = shown.getOrNull(i + 1)
        val line = c.lines.first { it.id == id }
        val least = me.fromMs + MIN_LINE
        if (!after || next == null) {
            val hidden = c.lines.filter { it.id != id && it.fromMs > line.fromMs }.minOfOrNull { it.fromMs }?.let { clip.playingAt(it) } ?: clip.keptMs
            return replace(c, retimed(line, me, clip, me.fromMs, ms.coerceIn(least, maxOf(least, minOf(next?.fromMs ?: clip.keptMs, hidden)))))
        }
        val last = shown.last()
        val d = (ms - me.toMs).coerceIn(minOf(0L, least - me.toMs), maxOf(0L, clip.keptMs - MIN_LINE - last.fromMs))
        if (d == 0L) return c
        var out = replace(c, retimed(line, me, clip, me.fromMs, me.toMs + d))
        for (l in shown.drop(i + 1)) out = replace(out, retimed(c.lines.first { it.id == l.id }, l, clip, l.fromMs + d, minOf(clip.keptMs, l.toMs + d), d))
        return out
    }

    /** Line [i] and every one after it moved by [by], kept after [floor] and inside the clip. */
    private fun shifted(c: Captions, clip: Clip, shown: List<CaptionLine>, i: Int, by: Long, floor: Long): Captions {
        val d = by.coerceIn(minOf(0L, floor - shown[i].fromMs), maxOf(0L, clip.keptMs - MIN_LINE - shown.last().fromMs))
        if (d == 0L) return c
        var out = c
        for (l in shown.drop(i)) out = replace(out, retimed(c.lines.first { it.id == l.id }, l, clip, l.fromMs + d, minOf(clip.keptMs, l.toMs + d), d))
        return out
    }

    /** How many words of [text] are before the cursor: in the middle of a word, the nearer side. */
    fun wordsBefore(text: String, cursor: Int): Int = Regex("\\S+").findAll(text).count { (it.range.first + it.range.last + 1) / 2f < cursor }

    /** How many of [line]'s words are said before [ms]. */
    fun wordsBefore(line: CaptionLine, ms: Long): Int = line.words.count { (it.fromMs + it.toMs) / 2 < ms }

    /** Line [id] in two before its [at]th word shown; [newId] names the second. Nothing when a half would be empty or too short. */
    fun split(c: Captions, clip: Clip, id: String, at: Int, newId: String): Captions {
        val line = c.lines.firstOrNull { it.id == id } ?: return c
        val shown = c.copy(lines = listOf(line)).playing(clip).firstOrNull() ?: return c
        if (at <= 0 || at >= shown.words.size || shown.toMs - shown.fromMs < 2 * MIN_LINE) return c
        val first = line.words.indexOf(line.words.filter { hears(clip, it) }[at])
        val cut = shown.words[at].fromMs.coerceIn(shown.fromMs + MIN_LINE, shown.toMs - MIN_LINE)
        val end = shown.words[at - 1].toMs.coerceIn(shown.fromMs + MIN_LINE, cut)
        val a = line.words.take(first); val b = line.words.drop(first)
        val one = CaptionLine(line.id, line.fromMs, endAt(clip, end), a, true)
        val two = CaptionLine(newId, clip.sessionAt(cut), line.toMs, b, true)
        return c.copy(lines = c.lines.flatMap { if (it.id == id) listOf(one, two) else listOf(it) })
    }

    /** Line [id] and the one shown after it made one. */
    fun join(c: Captions, clip: Clip, id: String): Captions {
        val shown = c.playing(clip)
        val next = shown.getOrNull(shown.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.plus(1) ?: return c) ?: return c
        val a = c.lines.first { it.id == id }; val b = c.lines.first { it.id == next.id }
        // and any hidden in a cut between them: the one line covers their time
        val all = c.lines.filter { it.id == a.id || it.id == b.id || it.fromMs in a.fromMs..b.fromMs }.sortedBy { it.fromMs }
        val words = all.flatMap { it.words }.sortedBy { it.fromMs }
        val one = CaptionLine(a.id, all.minOf { it.fromMs }, all.maxOf { it.toMs }, words.filter { it.text.isNotEmpty() }.ifEmpty { a.words }, true)
        val gone = all.mapTo(HashSet()) { it.id } - a.id
        return c.copy(lines = c.lines.filterNot { it.id in gone }.map { if (it.id == a.id) one else it })
    }

    fun delete(c: Captions, id: String): Captions =
        if (c.lines.none { it.id == id }) c else c.copy(lines = c.lines.filterNot { it.id == id })

    /** Where a new line at [ms] would go: null inside a line, or with no room for one. */
    fun room(c: Captions, clip: Clip, ms: Long): Pair<Long, Long>? = room(c.playing(clip), clip.keptMs, ms)

    /** [room] with the lines as they show already at hand, [kept] the clip's length. */
    fun room(shown: List<CaptionLine>, kept: Long, ms: Long): Pair<Long, Long>? {
        if (shown.any { ms >= it.fromMs && ms < it.toMs }) return null
        val floor = shown.lastOrNull { it.toMs <= ms }?.toMs ?: 0L
        val ceil = shown.firstOrNull { it.fromMs > ms }?.fromMs ?: kept
        if (ceil - floor < MIN_LINE) return null
        val from = ms.coerceIn(floor, ceil - MIN_LINE)
        return from to minOf(ceil, from + NEW_LINE)
    }

    /** A new line with no words yet at [ms]; it goes again if it is left empty ([tidy]). */
    fun add(c: Captions, clip: Clip, ms: Long, newId: String): Captions {
        val (from, to) = room(c, clip, ms) ?: return c
        val a = clip.sessionAt(from); val b = maxOf(a + 1, endAt(clip, to))
        return c.copy(lines = (c.lines + CaptionLine(newId, a, b, listOf(CaptionWord("", a, b)), true)).sortedBy { it.fromMs })
    }

    /** [c] without empty words and lines with none: what is kept. */
    fun tidy(c: Captions): Captions {
        if (c.lines.none { l -> l.words.isEmpty() || l.words.any { it.text.isBlank() } }) return c
        return c.copy(lines = c.lines.mapNotNull { l ->
            val w = l.words.filter { it.text.isNotBlank() }
            if (w.isEmpty()) null else l.copy(words = w)
        })
    }

    /** [c] with nothing held back as the person's own, so writing them again replaces every line, deleted ones too. */
    fun release(c: Captions): Captions {
        // asked again before the last time was done: what it let go is still to be put back
        val before = if (writingAgain(c)) c.letGo.orEmpty() else emptyList()
        return c.copy(byHand = false, lines = c.lines.map { if (it.edited) it.copy(edited = false) else it },
            letGo = (before + c.lines.filter { it.edited }.map { it.id }).distinct(), letGoAt = c.madeAt,
            letGoByHand = changedByHand(c) || writingAgain(c) && c.letGoByHand)
    }

    /** Asked to be written again, and not written since. */
    fun writingAgain(c: Captions): Boolean = c.letGo != null && c.madeAt == c.letGoAt

    /** The writing failed: the person's lines are marked as theirs again. */
    fun takeBack(c: Captions): Captions = if (!writingAgain(c)) c else c.copy(
        lines = c.lines.map { if (it.id in c.letGo.orEmpty()) it.copy(edited = true) else it },
        byHand = c.byHand || c.letGoByHand, letGo = null, letGoByHand = false)

    /** The person has changed some: a line edited, checked, added or removed. */
    fun changedByHand(c: Captions): Boolean = c.byHand || c.lines.any { it.edited }

    /** Every line shown, one under another: for the clipboard. */
    fun allWords(lines: List<CaptionLine>): String = lines.map { it.text }.filter { it.isNotBlank() }.joinToString("\n")

    /** The line being said at [ms] of [lines] (in order), or -1. */
    fun lineAt(lines: List<CaptionLine>, ms: Long): Int {
        var lo = 0; var hi = lines.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            val l = lines[mid]
            if (ms < l.fromMs) hi = mid - 1 else if (ms >= l.toMs) lo = mid + 1 else return mid
        }
        return -1
    }

    /** A line across the waveform where a caption begins or ends; [chosen]: of the line that is chosen. */
    data class Guide(val ms: Long, val chosen: Boolean)

    /** The lines to draw: one where two meet, and at this zoom ([pxPerMs]) none nearer another than [apart] px. */
    fun guides(lines: List<CaptionLine>, chosen: String?, pxPerMs: Float, apart: Float): List<Guide> {
        val mine = lines.firstOrNull { it.id == chosen }?.let { listOf(it.fromMs, it.toMs) }.orEmpty()
        val out = mine.mapTo(ArrayList()) { Guide(it, true) }
        var last = Long.MIN_VALUE / 2
        for (l in lines) for (ms in listOf(l.fromMs, l.toMs)) {
            if ((ms - last) * pxPerMs < apart || mine.any { abs(it - ms) * pxPerMs < apart }) continue
            out += Guide(ms, false); last = ms
        }
        return out
    }

    /** Where sound starts and stops in [peaks] (one per 10 ms, 0..1), for a dragged end to settle on. */
    fun soundEdges(peaks: FloatArray): LongArray {
        if (peaks.isEmpty()) return LongArray(0)
        val loud = peaks.sorted()[((peaks.size - 1) * 0.95).toInt()]
        val threshold = maxOf(0.03f, loud * 0.2f)
        val out = ArrayList<Long>()
        var on = false; var quiet = 0; var from = 0
        for (i in peaks.indices) {
            if (peaks[i] >= threshold) {
                if (!on) { on = true; out += i * 10L }
                quiet = 0; from = i + 1
            } else if (on && ++quiet >= 12) { on = false; out += from * 10L } // a pause of over 0.1 s
        }
        if (on) out += from * 10L
        return out.toLongArray()
    }

    /** The edge within [reach] of [ms], else null. */
    fun nearEdge(edges: LongArray, ms: Long, reach: Long): Long? = edges.minByOrNull { abs(it - ms) }?.takeIf { abs(it - ms) <= reach }
}

/**
 * The captions being edited, with undo and redo. [captions] is Compose state. Changes given the same [key] one after
 * another are one step (a run of typing, a key held, a drag).
 */
class CaptionEditor(first: Captions) {
    var captions: Captions by mutableStateOf(first)
        private set
    var canUndo: Boolean by mutableStateOf(false)
        private set
    var canRedo: Boolean by mutableStateOf(false)
        private set

    private val undone = ArrayList<Captions>()
    private val redone = ArrayList<Captions>()
    private var lastKey: String? = null
    /** goes up when they change by something other than an edit (Undo, Redo, written anew) */
    var turns: Int by mutableIntStateOf(0)
        private set

    fun edit(key: String? = null, change: (Captions) -> Captions) {
        val changed = change(captions)
        if (changed === captions || changed == captions) return
        // what this changed gives way to what it didn't: lines are never kept one over another
        val had = captions.lines.toHashSet()
        val lines = CaptionLines.apart(changed.lines) { it in had }
        // changed by hand: writing them again says so first (second captions alone aren't those lines)
        val next = CaptionTracks.follow(changed.copy(lines = lines, byHand = changed.byHand || changed.lines != captions.lines))
        if (key == null || key != lastKey) {
            undone += captions
            if (undone.size > StudioEditor.MAX_STEPS) undone.removeAt(0)
        }
        lastKey = key
        redone.clear()
        captions = next
        sync()
    }

    /** The next change is a step of its own. */
    fun seal() { lastKey = null }

    fun undo() { val back = undone.removeLastOrNull() ?: return; redone += captions; captions = back; lastKey = null; turns++; sync() }
    fun redo() { val on = redone.removeLastOrNull() ?: return; undone += captions; captions = on; lastKey = null; turns++; sync() }

    /** Second captions written by the translator: taken in without touching the steps back. */
    fun translated(c: Captions) { captions = c; sync() }

    /** Written again as was asked: [before] (what there was) is one Undo away. */
    fun written(before: Captions, now: Captions) { adopt(now); undone += before; sync() }

    /** They were written anew somewhere else: taken as they are, with no steps back into what was. */
    fun adopt(c: Captions) { captions = c; undone.clear(); redone.clear(); lastKey = null; turns++; sync() }

    private fun sync() { canUndo = undone.isNotEmpty(); canRedo = redone.isNotEmpty() }
}
