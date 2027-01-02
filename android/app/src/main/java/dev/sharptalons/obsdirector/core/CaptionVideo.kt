package dev.sharptalons.obsdirector.core

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import kotlinx.serialization.Serializable

/**
 * The captions on a picture: which show when in a project, where they go on a frame and how they are drawn. One place for
 * the preview and the finished video, so they are the same.
 */
/** One layer of captions on the picture: its lines, its look and its language ("" the captions themselves). */
class CaptionLayer(val lines: List<CaptionLine>, val style: CaptionStyle, val lang: String = "")

internal object CaptionVideo {
    /**
     * [lines] (session time) as a project made of [parts] shows them, in the project's time. [sessionAt] is the session time
     * of a part's first moment, null for one that stands for none. A word shows where its middle is in a part; a line cut
     * through by a split or a cut-out stays one line.
     */
    fun onParts(lines: List<CaptionLine>, parts: List<VideoPart>, sessionAt: (VideoPart) -> Long?): List<CaptionLine> {
        var at = 0L
        return onPieces(lines, parts.map { p -> (at to p).also { at += p.lengthMs } }, sessionAt)
    }

    /** [onParts] for pieces that each say where in the project they start, in order. */
    fun onPieces(lines: List<CaptionLine>, pieces: List<Pair<Long, VideoPart>>, sessionAt: (VideoPart) -> Long?): List<CaptionLine> {
        val out = ArrayList<CaptionLine>()
        val seen = HashMap<String, Int>()
        for ((at, p) in pieces) {
            val s0 = sessionAt(p)
            if (s0 != null) for (line in lines) {
                val words = line.words.filter { (it.fromMs + it.toMs) / 2 - s0 in 0 until p.lengthMs && it.text.isNotBlank() }
                if (words.isEmpty()) continue
                fun place(ms: Long) = at + (ms - s0).coerceIn(0, p.lengthMs)
                // the line's own ends, cut to the part: pieces of a split line meet
                val from = place(line.fromMs)
                val to = place(line.toMs)
                if (to <= from) continue
                val moved = words.map { it.copy(fromMs = place(it.fromMs), toMs = place(it.toMs)) }
                val before = out.lastOrNull()
                if (before != null && before.id.substringBefore('#') == line.id && from - before.toMs <= 50)
                    out[out.lastIndex] = before.copy(toMs = to, words = before.words + moved)
                else {
                    // the same words a second time (a part copied, or words far apart) is a line of its own
                    val n = (seen[line.id] ?: 0) + 1
                    seen[line.id] = n
                    out += line.copy(id = if (n == 1) line.id else "${line.id}#$n", fromMs = from, toMs = to, words = moved)
                }
            }
        }
        return out.sortedBy { it.fromMs }
    }

    /**
     * Where the stretches [wanted] (the recording's times, in order) are in a video made of [parts], as stretches of that one
     * file [path]; null when the video hasn't got all of them (it is an older cut).
     */
    fun inVideo(parts: List<VideoPart>, path: String, wanted: List<Pair<Long, Long>>, slack: Long = 150): List<VideoPart>? {
        val out = ArrayList<VideoPart>()
        for ((a, b) in wanted) {
            var at = 0L
            var had = a
            for (p in parts) {
                if (p.fileMs >= 0) {
                    // (from what is already had: a moment the video has twice isn't played twice)
                    val x = maxOf(a, p.fileMs, had); val y = minOf(b, p.fileMs + p.lengthMs)
                    if (y > x && x - had <= slack) { out += VideoPart(path, at + x - p.fileMs, at + y - p.fileMs, x); had = maxOf(had, y) }
                }
                at += p.lengthMs
            }
            if (b - had > slack) return null
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /**
     * A player on [pieces] against the clip's playing time, [wanted] being the stretches they were found for: a video can
     * lack a few milliseconds at a join, so each piece says where in the clip it is and nothing adds up wrongly.
     */
    class PieceTimes(pieces: List<VideoPart>, wanted: List<Pair<Long, Long>>) {
        private val lengths = pieces.map { it.lengthMs }
        private val starts = pieces.map { p ->
            var before = 0L
            var at: Long? = null
            for ((a, b) in wanted) {
                if (at == null && p.fileMs >= a && p.fileMs < b) at = before + p.fileMs - a
                before += b - a
            }
            at ?: before
        }

        /** the clip's time at [position] of the player */
        fun clipAt(position: Long): Long {
            var had = 0L
            for (i in lengths.indices) {
                if (position < had + lengths[i]) return starts[i] + maxOf(0, position - had)
                had += lengths[i]
            }
            return if (lengths.isEmpty()) position else starts.last() + lengths.last()
        }

        /** where the player is for the clip's time [t]: a moment it lacks is the next one it has */
        fun positionAt(t: Long): Long {
            var had = 0L
            for (i in lengths.indices) {
                if (t < starts[i] + lengths[i]) return had + maxOf(0, t - starts[i])
                had += lengths[i]
            }
            return had
        }
    }

    /**
     * Where [t] of a project made of [parts] is in [clip]'s playing time; null where it shows no moment of it
     * ([sessionAt] as in [onParts]).
     */
    fun clipMoment(clip: Clip, parts: List<VideoPart>, sessionAt: (VideoPart) -> Long?, t: Long): Long? {
        val (i, at) = Cuts.at(parts, t)
        val part = parts.getOrNull(i) ?: return null
        val s0 = sessionAt(part) ?: return null
        return clip.playingAt(s0 + (at - part.fromMs))
    }

    /** The word being said at [t]: the last one begun; -1 before the first. */
    fun litWord(line: CaptionLine, t: Long): Int = line.words.indexOfLast { it.fromMs <= t }

    /**
     * The line to show at [t] of [lines] (in order), or -1. With one word at a time it holds through a short gap, so the
     * picture doesn't blink between lines.
     */
    fun shownAt(lines: List<CaptionLine>, t: Long, style: CaptionStyle): Int {
        val i = CaptionEdits.lineAt(lines, t)
        if (i >= 0 || style.preset.word != SpokenWord.ALONE) return i
        val before = lines.indexOfLast { it.toMs <= t }
        return if (before >= 0 && t - lines[before].toMs < HOLD_MS) before else -1
    }

    const val HOLD_MS = 600L

    /** One word placed: its place in the line, its left edge, baseline and width on the frame. */
    data class Word(val index: Int, val text: String, val x: Float, val baseline: Float, val width: Float)

    data class Laid(val box: WordsLayout.Box, val words: List<Word>, val size: Float, val pad: Float, val rows: Int) {
        /** the same, [by] lower */
        fun down(by: Float) = copy(box = WordsLayout.Box(box.left, box.top + by, box.right, box.bottom + by), words = words.map { it.copy(baseline = it.baseline + by) })
    }

    /** A layer's line as it is placed at a moment. */
    class Drawn(val layer: CaptionLayer, val line: CaptionLine, val laid: Laid) {
        val rect: RectF get() = RectF(laid.box.left, laid.box.top, laid.box.right, laid.box.bottom)
    }

    private fun unspaced(lang: String) = lang.isNotEmpty() && Languages.isUnspaced(lang)
    private fun rightToLeft(lang: String) = lang.isNotEmpty() && Languages.isRightToLeft(lang)

    /** The pieces a line written without spaces may be broken between: words, where the language's are known. */
    fun pieces(text: String, lang: String): List<String> {
        val it = java.text.BreakIterator.getLineInstance(java.util.Locale.forLanguageTag(lang))
        it.setText(text)
        val out = ArrayList<String>()
        var from = it.first()
        var to = it.next()
        while (to != java.text.BreakIterator.DONE) { out += text.substring(from, to); from = to; to = it.next() }
        return out.ifEmpty { listOf(text) }
    }

    private fun strongly(word: String, rtl: Boolean): Boolean {
        for (c in word) when (Character.getDirectionality(c)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return rtl
            Character.DIRECTIONALITY_LEFT_TO_RIGHT, Character.DIRECTIONALITY_EUROPEAN_NUMBER -> return !rtl
        }
        return false
    }

    /** A row of a right-to-left line from left to right on screen: backwards, but words read from the left keep their order. */
    fun <T> visual(row: List<T>, text: (T) -> String): List<T> {
        val out = ArrayList<T>()
        var latin = ArrayList<T>()
        for (w in row.asReversed()) {
            if (strongly(text(w), rtl = false)) latin.add(w)
            else { out += latin.asReversed(); latin = ArrayList(); out += w }
        }
        out += latin.asReversed()
        return out
    }

    private const val MAX_SHARE = 0.88f
    private const val SMALLEST = 0.4f

    /**
     * A line's [words] on a [w]×[h] frame in [style]'s look, the [lit]th being said: at most two rows, wrapped between words
     * and smaller until they fit; Big bold shows two short rows of them at a time and One word only the one being said. Low
     * in the frame unless [style] says where, clear of the bottom of an upright one, and always inside it.
     */
    fun layout(words: List<String>, w: Int, h: Int, style: CaptionStyle, m: WordsLayout.Metrics, lit: Int = -1, lang: String = ""): Laid? {
        if (words.none { it.isNotBlank() }) return null
        val look = style.preset
        val u = minOf(w, h) / 1080f
        val start = look.size * u * style.scale.coerceIn(0.5f, 2f)
        val pad = 22 * u
        val bar = if (look.left) 14 * u else 0f
        val wide = w * MAX_SHARE - 2 * pad - bar
        val all = words.mapIndexed { i, t -> i to if (look.capitals) t.uppercase(java.util.Locale.ROOT) else t }
        // without spaces a "word" is only somewhere a line may break: never shown alone, and nothing between them
        var shown = if (look.word == SpokenWord.ALONE && !unspaced(lang)) listOf(all[lit.coerceIn(0, all.lastIndex)]) else all
        var size = start
        fun space() = if (unspaced(lang)) 0f else m.width(" ", size, true) * if (look.word == SpokenWord.BOX) 1.4f else 1f
        fun width(row: List<Pair<Int, String>>) = row.sumOf { m.width(it.second, size, true).toDouble() }.toFloat() + space() * (row.size - 1)
        fun rows(limit: Float): List<List<Pair<Int, String>>> {
            val rows = ArrayList<MutableList<Pair<Int, String>>>()
            for (word in shown) {
                val row = rows.lastOrNull()
                if (row != null && width(row + word) <= limit) row += word else rows += mutableListOf(word)
            }
            return rows
        }
        var rows: List<List<Pair<Int, String>>>
        while (true) {
            // Big bold's rows are short, whatever the frame
            val limit = if (look == CaptionLook.BIG) minOf(wide, size * 11) else wide
            rows = rows(limit)
            val fits = rows.all { width(it) <= wide } && (rows.size <= 2 || look == CaptionLook.BIG)
            if (fits || size <= start * SMALLEST) break
            size *= 0.93f
        }
        if (look == CaptionLook.BIG && rows.size > 2) {
            val pages = rows.chunked(2)
            rows = pages.firstOrNull { p -> p.any { r -> r.any { it.first == lit } } } ?: pages.first()
        } else if (rows.size > 2) {
            // still too much at the smallest: the rest is left off with "…"
            val second = rows[1].toMutableList()
            second[second.lastIndex] = second.last().let { it.first to it.second + "…" }
            while (second.size > 1 && width(second) > wide) { second.removeAt(second.lastIndex - 1) }
            rows = listOf(rows[0], second)
        }
        // one word too wide even so: smaller still
        val widest0 = rows.maxOf { width(it) }
        if (widest0 > wide) size *= wide / widest0
        val asc = m.ascent(size, true); val desc = m.descent(size, true)
        val lh = desc - asc
        val widest = rows.maxOf { width(it) }
        val bw = minOf(w.toFloat(), widest + 2 * pad + bar)
        val bh = lh * rows.size + 1.5f * pad
        // upright videos have buttons and names over their lower part
        val low = h * (if (h > w) 0.18f else 0.07f)
        val left0 = when {
            style.x >= 0 -> style.x * w - bw / 2
            look.left -> w * 0.05f
            else -> (w - bw) / 2
        }
        val top0 = if (style.y >= 0) style.y * h - bh / 2 else h - low - bh
        val left = left0.coerceIn(0f, maxOf(0f, w - bw))
        val top = top0.coerceIn(0f, maxOf(0f, h - bh))
        val out = ArrayList<Word>()
        rows.forEachIndexed { n, row ->
            var x = left + if (look.left) pad + bar else (bw - width(row)) / 2
            val base = top + 0.75f * pad - asc + n * lh
            for ((i, word) in if (rightToLeft(lang)) visual(row) { it.second } else row) {
                val ww = m.width(word, size, true)
                out += Word(i, word, x, base, ww)
                x += ww + space()
            }
        }
        return Laid(WordsLayout.Box(left, top, left + bw, top + bh), out, size, pad, rows.size)
    }

    private fun face(look: CaptionLook): Typeface =
        Typeface.create(if (look.serif) Typeface.SERIF else Typeface.DEFAULT, if (look.serif) Typeface.ITALIC else Typeface.BOLD)

    internal class PaintMetrics(look: CaptionLook) : WordsLayout.Metrics {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face(look) }
        private fun set(size: Float): Paint { paint.textSize = size; return paint }
        override fun width(text: String, size: Float, bold: Boolean) = set(size).measureText(text)
        override fun ascent(size: Float, bold: Boolean) = set(size).fontMetrics.ascent
        override fun descent(size: Float, bold: Boolean) = set(size).fontMetrics.descent
    }

    private data class Key(val words: List<CaptionWord>, val w: Int, val h: Int, val look: String, val x: Float, val y: Float, val scale: Float, val word: Int, val lang: String)

    private val kept = object : LinkedHashMap<Key, Laid?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Key, Laid?>) = size > 48
    }

    /** [layout], worked out once for a line, look, place and size: a frame only draws it. */
    fun cachedLayout(words: List<CaptionWord>, w: Int, h: Int, style: CaptionStyle, lit: Int, lang: String = "", m: () -> WordsLayout.Metrics): Laid? {
        // only these two looks place differently as the words are said
        val word = if (style.preset == CaptionLook.BIG || style.preset == CaptionLook.ONE_WORD) lit else -1
        val key = Key(words, w, h, style.look, style.x, style.y, style.scale, word, lang)
        synchronized(kept) {
            if (kept.containsKey(key)) return kept[key]
            val texts = if (unspaced(lang)) pieces(words.joinToString("") { it.text }, lang) else words.map { it.text }
            return layout(texts, w, h, style, m(), lit, lang).also { kept[key] = it }
        }
    }

    private fun laid(w: Int, h: Int, line: CaptionLine, t: Long, style: CaptionStyle, lang: String = "",
                     m: (CaptionLook) -> WordsLayout.Metrics = ::PaintMetrics): Laid? =
        cachedLayout(line.words, w, h, style, maxOf(0, litWord(line, t)), lang) { m(style.preset) }

    private fun placedByPerson(s: CaptionStyle) = s.x >= 0 || s.y >= 0

    private fun overlap(a: WordsLayout.Box, b: WordsLayout.Box) = a.left < b.right && b.left < a.right && a.top < b.bottom - 0.5f && b.top < a.bottom - 0.5f

    /**
     * Every layer's line at [t] on a [w]×[h] frame, the captions themselves first. One layer alone is where it always was.
     * With more, those the person hasn't placed stack up from the usual place in order, each directly under the one before,
     * clear of any that were placed; should they not fit, all of them are drawn a little smaller.
     */
    fun stack(w: Int, h: Int, layers: List<CaptionLayer>, t: Long, metrics: (CaptionLook) -> WordsLayout.Metrics = ::PaintMetrics): List<Drawn> {
        val on = layers.filter { it.style.on }.mapNotNull { layer -> shownAt(layer.lines, t, layer.style).takeIf { it >= 0 }?.let { layer to layer.lines[it] } }
        var shrink = 1f
        while (true) {
            val drawn = on.mapNotNull { (layer, line) ->
                val style = if (shrink == 1f || placedByPerson(layer.style)) layer.style else layer.style.copy(scale = layer.style.scale * shrink)
                laid(w, h, line, t, style, layer.lang, metrics)?.let { Drawn(layer, line, it) }
            }
            if (layers.size < 2 || drawn.size < 2) return drawn
            val (fixed, free) = drawn.partition { placedByPerson(it.layer.style) }
            if (free.isEmpty()) return drawn
            val gap = 8f * minOf(w, h) / 1080f
            val tall = free.sumOf { (it.laid.box.bottom - it.laid.box.top).toDouble() }.toFloat() + gap * (free.size - 1)
            val bottom = free.maxOf { it.laid.box.bottom }
            // under the first captions where those were placed, else up from the usual bottom
            val first = fixed.firstOrNull { it.layer.lang.isEmpty() }
            var top = when {
                first != null && first.laid.box.bottom + gap + tall <= h -> first.laid.box.bottom + gap
                first != null -> first.laid.box.top - gap - tall
                else -> bottom - tall
            }.coerceAtLeast(0f)
            val taken = fixed.map { it.laid.box }.toMutableList()
            val moved = ArrayList<Drawn>()
            var fits = true
            for (d in free) {
                val height = d.laid.box.bottom - d.laid.box.top
                var at = top
                var box = d.laid.down(at - d.laid.box.top).box
                // clear of what was placed: under it if there is room, else over it
                var tries = 0
                while (tries++ < 8) {
                    val hit = taken.firstOrNull { overlap(it, box) } ?: break
                    at = if (hit.bottom + gap + height <= h) hit.bottom + gap else hit.top - gap - height
                    box = d.laid.down(at - d.laid.box.top).box
                }
                if (at < -0.5f || box.bottom > h + 0.5f || taken.any { overlap(it, box) }) fits = false
                moved += Drawn(d.layer, d.line, d.laid.down(at - d.laid.box.top))
                taken += box
                top = box.bottom + gap
            }
            if (fits || shrink < 0.45f) return drawn.map { d -> moved.firstOrNull { it.layer === d.layer } ?: d }
            shrink *= 0.9f
        }
    }

    /** The paints of one drawing thread (the screen's, the export's): set again for each frame, never made again. */
    private class Brushes {
        val text = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
        val band = Paint(Paint.ANTI_ALIAS_FLAG)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF()
        val faces = HashMap<CaptionLook, Typeface>()
        var shade: android.graphics.LinearGradient? = null
        var shadeFor: Triple<Float, Float, Int>? = null
    }

    private val brushes = object : ThreadLocal<Brushes>() { override fun initialValue() = Brushes() }

    private fun alpha(colour: Int, a: Int) = (colour and 0xFFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** [line] as it is at [t] on a [w]×[h] frame: the one drawing for the preview, the small pictures, the captions page and the video. */
    fun draw(canvas: Canvas, w: Int, h: Int, line: CaptionLine, t: Long, style: CaptionStyle, lang: String = "") {
        val laid = laid(w, h, line, t, style, lang) ?: return
        drawLaid(canvas, w, h, Drawn(CaptionLayer(listOf(line), style, lang), line, laid), t)
    }

    /** Whether any of them shows between [fromMs] and [toMs]. */
    fun within(lines: List<CaptionLine>, more: List<CaptionLayer>, fromMs: Long, toMs: Long): Boolean =
        (sequenceOf(lines) + more.asSequence().map { it.lines }).any { l -> l.any { it.toMs + HOLD_MS > fromMs && it.fromMs < toMs } }

    /** Every layer at [t], as [stack] places them. */
    fun draw(canvas: Canvas, w: Int, h: Int, layers: List<CaptionLayer>, t: Long) {
        for (d in stack(w, h, layers, t)) drawLaid(canvas, w, h, d, t)
    }

    private fun drawLaid(canvas: Canvas, w: Int, h: Int, drawn: Drawn, t: Long) {
        val line = drawn.line
        val style = drawn.layer.style
        val laid = drawn.laid
        val look = style.preset
        // without spaces no word is told apart: the line shows whole
        val whole = unspaced(drawn.layer.lang)
        val u = minOf(w, h) / 1080f
        val box = laid.box
        val brush = brushes.get()!!
        val paint = brush.text.apply { typeface = brush.faces.getOrPut(look) { face(look) }; textSize = laid.size; clearShadowLayer() }
        val back = style.back?.let { alpha(it, (100 - style.clear) * 255 / 100) }
        if (back != null) {
            val band = brush.band
            if (look.left) {
                // dark at the side line, fading away to the right
                val wanted = Triple(box.left, box.right + 160 * u, back)
                if (brush.shadeFor != wanted) {
                    brush.shade = android.graphics.LinearGradient(box.left, 0f, box.right + 160 * u, 0f, intArrayOf(back, back, alpha(back, 0)),
                        floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
                    brush.shadeFor = wanted
                }
                band.color = android.graphics.Color.BLACK; band.shader = brush.shade
                canvas.drawRect(box.left, box.top, box.right + 160 * u, box.bottom, band)
            } else {
                band.shader = null; band.color = back
                brush.rect.set(box.left, box.top, box.right, box.bottom)
                canvas.drawRoundRect(brush.rect, 18 * u, 18 * u, band)
            }
        }
        if (look.left) style.edge?.let { brush.fill.color = it; canvas.drawRect(box.left, box.top, box.left + 10 * u, box.bottom, brush.fill) }
        val said = litWord(line, t)
        val lit = if (!whole && (look.word == SpokenWord.BOX || look.word == SpokenWord.COLOUR && style.lit)) said else -1
        if (look.word == SpokenWord.BOX) laid.words.firstOrNull { it.index == lit }?.let { word ->
            val side = 0.14f * laid.size
            brush.rect.set(word.x - side, word.baseline + paint.ascent(), word.x + word.width + side, word.baseline + paint.descent())
            brush.fill.color = style.spoken
            canvas.drawRoundRect(brush.rect, 14 * u, 14 * u, brush.fill)
        }
        // Build up: only what has been said, each where it will stay
        fun there(word: Word) = whole || look.word != SpokenWord.BUILD || word.index <= maxOf(0, said)
        val edge = style.edge.takeIf { look.outline > 0 }
        if (edge != null) {
            val stroke = brush.stroke.apply { typeface = paint.typeface; textSize = laid.size; color = edge; strokeWidth = laid.size * look.outline }
            for (word in laid.words) if (there(word)) canvas.drawText(word.text, word.x, word.baseline, stroke)
        }
        // a soft shadow of the other shade, so it reads on a bright picture and a dark one
        val shade = if (edge == null && (look.shadow || back == null)) if (CaptionColours.light(style.text) > 0.18) 0xE6000000.toInt() else 0xE6FFFFFF.toInt() else null
        for (word in laid.words) {
            if (!there(word)) continue
            val inBox = look.word == SpokenWord.BOX && word.index == lit
            paint.color = when {
                inBox -> CaptionColours.on(style.spoken)
                word.index == lit -> style.spoken
                else -> style.text
            }
            // nothing shades the letters in the box
            if (shade != null && !inBox) paint.setShadowLayer(laid.size * 0.14f, 0f, laid.size * 0.04f, shade) else paint.clearShadowLayer()
            canvas.drawText(word.text, word.x, word.baseline, paint)
        }
    }

    /** Where the caption [line] is on the frame at [t], for touching it. */
    fun rect(w: Int, h: Int, line: CaptionLine, t: Long, style: CaptionStyle): RectF? =
        laid(w, h, line, t, style)?.let { RectF(it.box.left, it.box.top, it.box.right, it.box.bottom) }

    /**
     * The captions over a finished video, the frame's size; [offsetMs] is where the item it is laid on starts in the
     * project. Drawn again only when the line or the lit word changes.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    internal class Overlay(private val lines: List<CaptionLine>, private val style: CaptionStyle, private val w: Int, private val h: Int,
                           private val offsetMs: Long, private val more: List<CaptionLayer> = emptyList()) : BitmapOverlay() {
        private val layers = listOf(CaptionLayer(lines, style)) + more
        private var first = Long.MAX_VALUE
        private var shown: List<Pair<Int, Int>>? = null
        private var bitmap: android.graphics.Bitmap? = null

        override fun getBitmap(presentationTimeUs: Long): android.graphics.Bitmap {
            // each item's own clock: its first frame is 0
            if (presentationTimeUs < first) first = presentationTimeUs
            val t = offsetMs + (presentationTimeUs - first) / 1000
            // what is on each layer and which of its words is lit: drawn again only when that changes
            val key = layers.map { layer ->
                val style = layer.style
                val i = if (style.on) shownAt(layer.lines, t, style) else -1
                val still = style.preset.word == SpokenWord.NONE || style.preset.word == SpokenWord.COLOUR && !style.lit && style.preset != CaptionLook.BIG
                i to (if (i >= 0 && !still) litWord(layer.lines[i], t) else -1)
            }
            val had = bitmap
            if (had != null && key == shown) return had
            val out = had ?: androidx.core.graphics.createBitmap(w, h)
            out.eraseColor(android.graphics.Color.TRANSPARENT)
            draw(Canvas(out), w, h, layers, t)
            bitmap = out; shown = key
            return out
        }

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = StaticOverlaySettings.Builder().build()

        override fun release() { super.release(); bitmap = null }
    }
}
