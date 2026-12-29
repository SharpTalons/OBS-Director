package dev.sharptalons.obsdirector.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * From what the listener hears to lines of captions. All plain logic on numbers, so it is tested without a phone.
 * Times are milliseconds in whatever time the caller gives (the maker uses session time).
 */

/** One token as whisper gave it: a word, part of one, or punctuation. [text] is raw UTF-8: a letter can be split over two. */
class HeardToken(val fromMs: Long, val toMs: Long, val sure: Float, val logSure: Float, val text: ByteArray)

/** What was heard in one piece of speech. */
class Heard(val noSpeech: Float, val language: String, val tokens: List<HeardToken>) {
    companion object {
        /** caption_engine.h's bytes; [atMs] is where the piece starts. */
        fun read(bytes: ByteArray, atMs: Long): Heard {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder())
            fun text() = ByteArray(b.int).also { b.get(it) }
            val noSpeech = b.float
            val language = String(text(), Charsets.UTF_8)
            val tokens = List(b.int) {
                val from = b.long
                val to = b.long
                b.long // the other timing (dtw), measured only
                val sure = b.float
                val log = b.float
                HeardToken(atMs + from, atMs + to, sure, log, text())
            }
            return Heard(noSpeech, language, tokens)
        }
    }
}

object CaptionLines {
    const val MAX_CHARS = 42
    const val MAX_MS = 6_000L
    /** a longer pause than this begins a new line */
    const val PAUSE_MS = 600L
    const val PIECE_MS = 28_000L
    private const val APART_MS = 2_000L
    private const val ROOM_BEFORE_MS = 250L
    private const val ROOM_AFTER_MS = 300L
    private const val BEFORE_MS = 80L
    private const val AFTER_MS = 200L
    /** quiet this long is a clear pause */
    private const val CLEAR_MS = 150L
    /** how far beyond the first and last line a pause is looked for */
    private const val OUTER_MS = 1_000L
    /** peaks are one value for this long */
    const val BIN_MS = 10L

    /** written without spaces between words */
    private val SOLID = setOf("zh", "ja", "th", "lo", "my", "km", "yue")
    private const val SOLID_WORD = 12
    private val SENTENCE_END = charArrayOf('.', '!', '?', '…', '。', '！', '？')
    private val COMMA = charArrayOf(',', ';', ':', '，', '、', '—')
    private val NOT_AN_END = setOf("mr.", "mrs.", "ms.", "dr.", "st.", "vs.", "rev.", "fr.", "jr.", "sr.", "mt.")
    private val JOINING = setOf("and", "but", "or", "so", "because", "that", "which", "who", "when", "where", "while", "if",
        "than", "then", "as", "with", "for", "to")

    // ------------------------------------------------------------- words

    /** A token that starts with a space starts a word; punctuation joins the word before, and doesn't stretch its time. */
    fun words(tokens: List<HeardToken>, language: String): List<CaptionWord> {
        val solid = language in SOLID
        val out = ArrayList<CaptionWord>()
        var bytes = java.io.ByteArrayOutputStream()
        var from = 0L
        var to = 0L
        var sure = 1f
        var spoken = false
        fun close() {
            val text = bytes.toString("UTF-8").trim()
            if (text.isNotEmpty()) {
                if (!spoken && out.isNotEmpty()) out[out.lastIndex] = out.last().let { it.copy(text = it.text + text) }
                else out += CaptionWord(text, from, maxOf(to, from), sure)
            }
            bytes = java.io.ByteArrayOutputStream()
            sure = 1f
            spoken = false
        }
        for (t in tokens) {
            val space = t.text.firstOrNull() == ' '.code.toByte()
            val so = bytes.toString("UTF-8")
            // (a letter split over two tokens is never cut in half)
            val whole = !so.endsWith('�')
            val begins = space || solid && whole && so.isNotEmpty() &&
                (so.last() in SENTENCE_END || so.last() in COMMA || so.trim().length >= SOLID_WORD || t.fromMs - to > PAUSE_MS)
            if (begins && bytes.size() > 0) close()
            val letters = String(t.text, Charsets.UTF_8).any { it.isLetterOrDigit() || it == '�' }
            if (bytes.size() == 0) { from = t.fromMs; to = t.toMs }
            if (letters) {
                if (!spoken) from = t.fromMs
                to = t.toMs
                sure = minOf(sure, t.sure)
                spoken = true
            }
            bytes.write(t.text)
        }
        close()
        return noNoises(out)
    }

    /** "[MUSIC]", "(applause)", "♪": sounds written down aren't captions. */
    private fun noNoises(words: List<CaptionWord>): List<CaptionWord> {
        var inside = false
        return words.filter { w ->
            val opens = w.text.startsWith('[') || w.text.startsWith('(') || w.text.startsWith('*')
            val closes = w.text.trimEnd('.', ',', '!', '?').let { it.endsWith(']') || it.endsWith(')') || it.length > 1 && it.endsWith('*') }
            val noise = inside || opens || w.text.all { it == '♪' || it == '♫' || it == '-' }
            if (opens) inside = !closes else if (closes) inside = false
            !noise
        }
    }

    // ------------------------------------------------------------- what isn't speech

    /** Whisper's own rule for no speech: it says so, and isn't sure of the words either. */
    fun nothingSaid(heard: Heard): Boolean =
        heard.noSpeech > 0.6f && (heard.tokens.isEmpty() || heard.tokens.map { it.logSure }.average() < -1.0)

    /**
     * The listener stuck repeating itself: the same words 3 or more times in a row making up most of a piece. Three short
     * words said three times ("Holy, holy, holy") is speech, so it also takes a long run, or words it wasn't sure of.
     */
    fun looping(words: List<CaptionWord>): Boolean {
        val w = words.map { it.text.lowercase().filter { c -> c.isLetterOrDigit() } }
        for (n in 1..minOf(8, w.size / 3)) {
            var start = 0
            while (start + n * 3 <= w.size) {
                var end = start + n
                while (end < w.size && w[end] == w[end - n]) end++
                val run = end - start
                if (run >= n * 3 && run * 5 >= w.size * 4 && (run >= 12 || words.subList(start, end).map { it.sure }.average() < 0.5)) return true
                start++
            }
        }
        return false
    }

    // ------------------------------------------------------------- lines

    private fun endsSentence(word: String) = word.isNotEmpty() && word.trimEnd('"', '\'', '”', '’').lastOrNull()?.let { it in SENTENCE_END } == true &&
        word.lowercase() !in NOT_AN_END

    /** Words to lines: new at a sentence's end and at a pause, and where a long one must be split, at the best place. */
    fun split(words: List<CaptionWord>): List<List<CaptionWord>> {
        val out = ArrayList<List<CaptionWord>>()
        var start = 0
        for (i in words.indices) {
            if (i == words.lastIndex || endsSentence(words[i].text) || words[i + 1].fromMs - words[i].toMs > PAUSE_MS) {
                out += fit(words.subList(start, i + 1))
                start = i + 1
            }
        }
        return out
    }

    private fun fit(words: List<CaptionWord>): List<List<CaptionWord>> {
        val n = words.size
        // best[i]: the least cost of the first i words in lines; from[i]: where the last of them starts
        val best = DoubleArray(n + 1) { Double.MAX_VALUE }
        val from = IntArray(n + 1)
        best[0] = 0.0
        for (end in 1..n) {
            var chars = -1
            for (start in end - 1 downTo 0) {
                chars += words[start].text.length + 1
                if (end - start > 1 && (chars > MAX_CHARS || words[end - 1].toMs - words[start].fromMs > MAX_MS)) break
                var cost = best[start] + 1000
                // one word on its own, when the others could have had it
                if (end - start == 1 && n > 1) cost += 2000
                if (end < n) {
                    val last = words[end - 1].text.lastOrNull()
                    cost += when {
                        last != null && last in COMMA -> 0
                        words[end].text.lowercase().trim(',', '.') in JOINING -> 100
                        else -> 400
                    }
                }
                // lines of a like length
                cost += (MAX_CHARS - chars).coerceAtLeast(0).let { it * it } / 10.0
                if (cost < best[end]) { best[end] = cost; from[end] = start }
            }
        }
        val out = ArrayList<List<CaptionWord>>()
        var end = n
        while (end > 0) { out.add(words.subList(from[end], end).toList()); end = from[end] }
        out.reverse()
        return out
    }

    // ------------------------------------------------------------- lining up with the sound

    /** The loudest sample of every [BIN_MS] of 16 kHz sound. */
    fun peaks(sound: FloatArray): FloatArray {
        val step = (16 * BIN_MS).toInt()
        return FloatArray((sound.size + step - 1) / step) { b ->
            var top = 0f
            for (i in b * step until minOf(sound.size, (b + 1) * step)) top = maxOf(top, kotlin.math.abs(sound[i]))
            top
        }
    }

    /** Below this it is quiet: a few times the room's own noise, and well under the speech. */
    private fun quietUnder(peaks: FloatArray): Float {
        if (peaks.isEmpty()) return 0f
        val sorted = peaks.copyOf().also { it.sort() }
        return maxOf(sorted[sorted.size / 20] * 3f, sorted[sorted.size * 19 / 20] * 0.06f, 0.003f)
    }

    /** The stretches at least [CLEAR_MS] long that stay under the quiet level, in the peaks' time. */
    private fun pauses(peaks: FloatArray, quiet: Float): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var from = -1
        for (i in 0..peaks.size) {
            if (i < peaks.size && peaks[i] <= quiet) { if (from < 0) from = i; continue }
            if (from >= 0 && (i - from) * BIN_MS >= CLEAR_MS) out += from * BIN_MS to i * BIN_MS
            from = -1
        }
        return out
    }

    private fun middle(w: CaptionWord) = (w.fromMs + w.toMs) / 2

    /**
     * Lines for [groups] of words. Where there is a clear pause between one line's last word and the next one's first
     * (searched between those words' middles), the one ends where the pause begins and the other starts where it is over;
     * without one, the listener's times stay. Each gets a little air before and after, never over a neighbour. [peaks]
     * begin at [peaksFromMs]; [afterMs] and [beforeMs] are where the lines before and after these end and start.
     */
    fun lines(groups: List<List<CaptionWord>>, peaks: FloatArray, peaksFromMs: Long, newId: () -> String,
              afterMs: Long = 0, beforeMs: Long = Long.MAX_VALUE): List<CaptionLine> {
        val said = groups.filter { it.isNotEmpty() }
        if (said.isEmpty()) return emptyList()
        val quiet = pauses(peaks, quietUnder(peaks)).map { it.first + peaksFromMs to it.second + peaksFromMs }
        val starts = LongArray(said.size) { said[it].first().fromMs }
        val ends = LongArray(said.size) { said[it].last().toMs }
        for (k in 0..said.size) {
            val last = said.getOrNull(k - 1)?.last()
            val first = said.getOrNull(k)?.first()
            val lo = last?.let(::middle) ?: (first!!.fromMs - OUTER_MS)
            val hi = first?.let(::middle) ?: (last!!.toMs + OUTER_MS)
            val between = quiet.filter { it.second > lo && it.first < hi }
            // before the first line the pause nearest its word, after the last the first one; else the longest
            val pause = when {
                last == null -> between.lastOrNull()
                first == null -> between.firstOrNull()
                else -> between.maxByOrNull { it.second - it.first }
            } ?: continue
            if (last != null && pause.first > said[k - 1].first().fromMs) ends[k - 1] = pause.first
            if (first != null && pause.second < said[k].last().toMs) starts[k] = pause.second
        }
        val out = ArrayList<CaptionLine>()
        var floor = afterMs
        said.forEachIndexed { i, g ->
            val a = starts[i]
            val b = maxOf(ends[i], a + BIN_MS)
            val next = if (i < said.lastIndex) starts[i + 1] else beforeMs
            val from = maxOf(a - BEFORE_MS, floor, 0)
            // the air after gives way to the next line's sound; speech that runs straight on is shared at its start
            val to = minOf(b + AFTER_MS, maxOf(next - BEFORE_MS, minOf(b, next)), beforeMs)
            if (to <= from) return@forEachIndexed
            // each word after the one before, and none ending before it starts, wherever the edges were moved to
            var at = from
            val words = g.mapIndexed { k, w ->
                val start = (if (k == 0) a else w.fromMs).coerceIn(at, to)
                val end = (if (k == g.lastIndex) b else w.toMs).coerceIn(start, to)
                at = start
                w.copy(fromMs = start, toMs = end)
            }
            out += CaptionLine(newId(), from, to, words)
            floor = to
        }
        return out
    }

    // ------------------------------------------------------------- pieces

    /**
     * The stretches of speech put together into pieces of up to 28 s, cut at pauses; one longer than that is cut at its
     * quietest moment near the end. [peaks] and [speech] are in the same time.
     */
    fun pieces(speech: List<Pair<Long, Long>>, peaks: FloatArray): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        fun add(a: Long, b: Long) {
            val last = out.lastOrNull()
            if (last != null && a - last.second < APART_MS && b - last.first <= PIECE_MS) out[out.lastIndex] = last.first to maxOf(b, last.second)
            else out += a to b
        }
        for ((start, end) in speech.sortedBy { it.first }) {
            var a = start
            while (end - a > PIECE_MS) {
                val lo = ((a + PIECE_MS * 2 / 3) / BIN_MS).toInt()
                val hi = ((a + PIECE_MS) / BIN_MS).toInt()
                val cut = (lo..hi).filter { it in peaks.indices }.minByOrNull { peaks[it] }?.let { it * BIN_MS } ?: (a + PIECE_MS)
                add(a, cut)
                a = cut
            }
            add(a, end)
        }
        // room at each end: speech finding can come in late, and a clipped first word puts the times out
        return out.mapIndexed { i, (a, b) ->
            val before = out.getOrNull(i - 1)?.second
            val after = out.getOrNull(i + 1)?.first
            maxOf(a - ROOM_BEFORE_MS, before?.let { (it + a) / 2 } ?: 0) to
                minOf(b + ROOM_AFTER_MS, after?.let { (b + it) / 2 } ?: (peaks.size * BIN_MS))
        }
    }

    // ------------------------------------------------------------- joining what is new to what is there

    /**
     * [fresh] lines joined into [old] ones. Lines in [keep] stay whatever happens; a new line that would lie over one of
     * them goes.
     */
    fun join(keep: List<CaptionLine>, fresh: List<CaptionLine>): List<CaptionLine> =
        apart((keep + fresh.filter { f -> keep.none { f.fromMs < it.toMs && f.toMs > it.fromMs && mostlyOver(f, it) } })) { it.edited }

    /**
     * [lines] in order with none over another, as they are kept: where two overlap, the one that doesn't [hold] gives way
     * (of two alike, the later one). The same list when nothing overlaps.
     */
    fun apart(lines: List<CaptionLine>, hold: (CaptionLine) -> Boolean): List<CaptionLine> {
        if (lines.zipWithNext().all { (a, b) -> a.toMs <= b.fromMs }) return lines
        fun fit(l: CaptionLine, a: Long, b: Long) = l.copy(fromMs = a, toMs = b, words = l.words.map {
            val x = it.fromMs.coerceIn(a, b)
            it.copy(fromMs = x, toMs = it.toMs.coerceIn(x, b))
        })
        val out = ArrayList<CaptionLine>()
        for (line in lines.sortedBy { it.fromMs }) {
            val before = out.lastOrNull()
            var now = line
            if (before != null && now.fromMs < before.toMs) {
                if (hold(now) && !hold(before) && now.fromMs > before.fromMs) out[out.lastIndex] = fit(before, before.fromMs, now.fromMs)
                else now = fit(now, before.toMs, maxOf(now.toMs, before.toMs + BIN_MS))
            }
            out += now
        }
        return out
    }

    /** more than the air at their ends: a third of the shorter one */
    private fun mostlyOver(a: CaptionLine, b: CaptionLine) =
        (minOf(a.toMs, b.toMs) - maxOf(a.fromMs, b.fromMs)) * 3 > minOf(a.toMs - a.fromMs, b.toMs - b.fromMs)
}
