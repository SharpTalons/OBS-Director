package dev.sharptalons.obsdirector.core

import java.text.BreakIterator
import kotlin.math.abs

/**
 * A translated sentence shared over the lines it was made from: cut at spaces (by characters where a language has none),
 * after punctuation where it can, along the translator's word matching where there is one and else by the lines' lengths.
 * No line is left empty: with fewer words than lines, lines are taken together. Pure.
 */
object CaptionShare {
    /** two rows of 42 letters; a wide (Chinese, Japanese) letter counts as two */
    const val MOST = 84

    /** [lines]: which of the first language's lines the [text] is over */
    data class Share(val lines: IntRange, val text: String)

    private const val AFTER = ".,;:!?…、。，！？；：؟،؛۔।"

    private class Token(val from: Int, val to: Int)

    private fun width(s: CharSequence): Int = s.sumOf { c ->
        val w = c.code in 0x2E80..0x9FFF || c.code in 0xF900..0xFAFF || c.code in 0xFF01..0xFF60
        if (w) 2.toInt() else if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) 0 else 1
    }

    /** words; without spaces, letters, with punctuation staying with the letter before it */
    private fun tokens(text: String, unspaced: Boolean): List<Token> {
        if (!unspaced) return Regex("\\S+").findAll(text).map { Token(it.range.first, it.range.last + 1) }.toList()
        val letters = BreakIterator.getCharacterInstance()
        letters.setText(text)
        val out = ArrayList<Token>()
        var from = letters.first()
        var to = letters.next()
        while (to != BreakIterator.DONE) {
            val c = text[from]
            val last = out.lastOrNull()
            val joins = last != null && (c in AFTER || c in "」』）】》”’%" ||
                // a word of Latin letters or a number isn't cut inside
                c.code < 0x250 && c.isLetterOrDigit() && text[from - 1].code < 0x250 && text[from - 1].isLetterOrDigit() ||
                // Thai vowels written before their consonant, and brackets that open
                text[from - 1] in "เแโใไ「『（【《“‘")
            if (c.isWhitespace()) { /* spaces are between letters */ }
            else if (joins) out[out.lastIndex] = Token(last.from, to)
            else out += Token(from, to)
            from = to
            to = letters.next()
        }
        return out
    }

    /**
     * [text] over lines of these [lengths] (letters of the first language). [align]: for words of [text], the char each
     * starts at and the line its source word is in.
     */
    fun share(text: String, lengths: List<Int>, unspaced: Boolean, align: List<Pair<Int, Int>> = emptyList()): List<Share> {
        val n = lengths.size
        val tokens = tokens(text, unspaced)
        if (n == 0) return emptyList()
        if (tokens.isEmpty()) return listOf(Share(0 until n, ""))
        val m = tokens.size
        // fewer words than lines: take lines together, of a like length
        val groups = group(lengths, minOf(n, m))
        val g = groups.size
        val groupOf = IntArray(n)
        groups.forEachIndexed { i, r -> r.forEach { groupOf[it] = i } }
        val line = IntArray(m) { -1 }
        for (i in 0 until m) {
            val votes = align.filter { it.first >= tokens[i].from && it.first < tokens[i].to }.map { groupOf[it.second.coerceIn(0, n - 1)] }
            line[i] = votes.groupBy { it }.maxByOrNull { it.value.size }?.key ?: -1
        }
        val aligned = line.any { it >= 0 }
        fun widthOf(i: Int, j: Int) = width(text.substring(tokens[i].from, tokens[j - 1].to))
        val all = widthOf(0, m)
        val want = groups.map { r -> all.toDouble() * r.sumOf { lengths[it].coerceAtLeast(1) } / lengths.sumOf { it.coerceAtLeast(1) } }
        fun cost(i: Int, j: Int, k: Int): Double {
            val w = widthOf(i, j)
            var c = (w - MOST).coerceAtLeast(0) * 1000.0
            c += abs(w - want[k]) * if (aligned) 0.3 else 1.0
            if (aligned) for (t in i until j) if (line[t] >= 0 && line[t] != k) c += (tokens[t].to - tokens[t].from) * 2.0
            if (j < m && text[tokens[j - 1].to - 1] !in AFTER) c += 6
            return c
        }
        // best[k][j]: the least cost of the first j words in the first k groups
        val best = Array(g + 1) { DoubleArray(m + 1) { Double.MAX_VALUE } }
        val from = Array(g + 1) { IntArray(m + 1) }
        best[0][0] = 0.0
        for (k in 1..g) for (j in k..m - (g - k)) for (i in k - 1 until j) {
            if (best[k - 1][i] == Double.MAX_VALUE) continue
            val c = best[k - 1][i] + cost(i, j, k - 1)
            if (c < best[k][j]) { best[k][j] = c; from[k][j] = i }
        }
        val out = ArrayList<Share>()
        var j = m
        for (k in g downTo 1) {
            val i = from[k][j]
            out += Share(groups[k - 1], text.substring(tokens[i].from, tokens[j - 1].to).trim())
            j = i
        }
        return out.reversed()
    }

    /** [lengths] in [count] runs of one or more, of a like length */
    private fun group(lengths: List<Int>, count: Int): List<IntRange> {
        val total = lengths.sumOf { it.coerceAtLeast(1) }
        val out = ArrayList<IntRange>()
        var start = 0
        var had = 0
        for (g in 0 until count) {
            var end = start
            had += lengths[end].coerceAtLeast(1)
            // leaving a line for each group still to come
            while (end + 1 < lengths.size - (count - 1 - g) && (g == count - 1 || had + lengths[end + 1] / 2 <= total.toDouble() * (g + 1) / count)) {
                end++
                had += lengths[end].coerceAtLeast(1)
            }
            out += start..end
            start = end + 1
        }
        return out
    }

    /** The translation [made] of [run] (lines of [language] joined by [CaptionTracks.words]), as second captions. */
    fun lines(run: List<CaptionLine>, language: String, lang: String, made: Translated, newId: () -> String): List<TrackLine> {
        val between = if (Languages.isUnspaced(language)) 0 else 1
        // where each line starts, in bytes of the source text
        var at = 0
        val starts = run.map { l -> at.also { at += CaptionTracks.words(listOf(l), language).toByteArray().size + between } }
        // and where each char of the translation is, in its bytes
        val chars = HashMap<Int, Int>()
        var byte = 0
        var i = 0
        while (i < made.text.length) {
            chars[byte] = i
            val code = made.text.codePointAt(i)
            byte += String(Character.toChars(code)).toByteArray().size
            i += Character.charCount(code)
        }
        val align = made.align.mapNotNull { (target, source) -> chars[target]?.let { c -> c to starts.indexOfLast { it <= source }.coerceAtLeast(0) } }
        val lengths = run.map { CaptionTracks.words(listOf(it), language).length }
        return share(made.text, lengths, Languages.isUnspaced(lang), align).map { s ->
            val of = run.slice(s.lines)
            TrackLine(newId(), of.map { it.id }, s.text, CaptionTracks.words(of, language))
        }
    }
}
