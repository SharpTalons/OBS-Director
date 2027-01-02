package dev.sharptalons.obsdirector.core

/**
 * Clip Studio's cutting, as sums over a project's [VideoPart]s: split, delete, cut out a stretch, trim
 * an end, and how everything laid over the picture (words, photos) follows. Pure: no files, no Android.
 *
 * A project's time (what the timeline and the playhead show) is the parts laid end to end. A part is
 * [VideoPart.fromMs]..[VideoPart.toMs] of [VideoPart.path]; a sound project has the path "" for the
 * clip's own sound, and then those times are the recording's (session) times. [VideoPart.fileMs] is the
 * time in the OBS recording the part's first moment stands for (-1 for extra time at the ends and still
 * pictures, which stand for no moment); it always moves by exactly as much as [VideoPart.fromMs], so
 * [VideoEdit.change] and [rebase] can tell which moments of the recording a project still has.
 * Every operation that changes nothing returns the very same list.
 */
object Cuts {
    /** the shortest a part may be */
    const val MIN_PART = 300L
    /** the shortest a project may be */
    const val MIN_TOTAL = 1000L
    /** the shortest words or photo over the picture may be left after a cut */
    const val MIN_BLOCK = 300L

    /** The project's length. */
    fun total(parts: List<VideoPart>): Long = parts.sumOf { it.lengthMs }

    /** Where part [i] starts in the project's time. */
    fun startOf(parts: List<VideoPart>, i: Int): Long = parts.take(i).sumOf { it.lengthMs }

    /**
     * The part at project time [t] and the time in its file: a boundary belongs to the part that starts
     * there; the end of the project to the last part's end. (0, 0) when there are no parts.
     */
    fun at(parts: List<VideoPart>, t: Long): Pair<Int, Long> {
        if (parts.isEmpty()) return 0 to 0L
        var s = 0L
        for ((i, p) in parts.withIndex()) {
            if (t < s + p.lengthMs) return i to p.fromMs + (t - s).coerceAtLeast(0)
            s += p.lengthMs
        }
        return parts.lastIndex to parts.last().toMs
    }

    /** The recording time a part's first moment stands for: -1 for none (also a part of another video than the clip's). */
    private fun recStart(p: VideoPart): Long = if (p.src.isNotEmpty()) -1 else if (p.path.isEmpty()) p.fromMs else p.fileMs

    /** Whether [a] and [b] are of the same file of the same source (the same clip added twice is two sources). */
    private fun sameFile(a: VideoPart, b: VideoPart) = a.path == b.path && a.src == b.src

    /** [p] with its file range moved to [from]..[to], its [VideoPart.fileMs] by the same amount as its start. */
    private fun ranged(p: VideoPart, from: Long, to: Long): VideoPart =
        p.copy(fromMs = from, toMs = to, fileMs = if (p.fileMs >= 0) p.fileMs + (from - p.fromMs) else p.fileMs)

    /** A sound project's first parts: what the clip keeps, its cut-outs left out, each as the clip's own sound. */
    fun ofClip(c: Clip): List<VideoPart> =
        VideoEdit.kept(c.startMs, c.endMs, c.cleanSkips()).map { (a, b) -> VideoPart("", a, b, a) }

    /** Splits the part at project time [t] in two; nothing when either half would be shorter than [MIN_PART]. */
    fun split(parts: List<VideoPart>, t: Long): List<VideoPart> {
        var s = 0L
        for ((i, p) in parts.withIndex()) {
            val d = t - s
            if (d >= 0 && d < p.lengthMs) {
                if (d < MIN_PART || p.lengthMs - d < MIN_PART) return parts
                val cut = p.fromMs + d
                return parts.subList(0, i) + ranged(p, p.fromMs, cut) + ranged(p, cut, p.toMs) + parts.subList(i + 1, parts.size)
            }
            s += p.lengthMs
        }
        return parts
    }

    /** [parts] with those in [range] taken out and put back before place [to] of the rest. */
    fun move(parts: List<VideoPart>, range: IntRange, to: Int): List<VideoPart> {
        val order = order(parts.size, range, to)
        return if (order == parts.indices.toList()) parts else order.map { parts[it] }
    }

    /** [move] as the old places in their new order. */
    fun order(size: Int, range: IntRange, to: Int): List<Int> {
        val all = (0 until size).toList()
        if (range.isEmpty() || range.first < 0 || range.last >= size) return all
        val rest = all.filter { it !in range }.toMutableList()
        rest.addAll(to.coerceIn(0, rest.size), range.toList())
        return rest
    }

    /** Takes part [i] out; the last part can't go, nor can the project get shorter than [MIN_TOTAL]. */
    fun delete(parts: List<VideoPart>, i: Int): List<VideoPart> {
        if (i !in parts.indices || parts.size <= 1) return parts
        if (total(parts) - parts[i].lengthMs < MIN_TOTAL) return parts
        return parts.filterIndexed { j, _ -> j != i }
    }

    /**
     * Takes out project time [from]..[to], over any number of parts, and closes the gap. A piece of a
     * part the cut leaves shorter than [MIN_PART] goes with it. Nothing when it would leave less than [MIN_TOTAL].
     */
    fun cutRange(parts: List<VideoPart>, from: Long, to: Long): List<VideoPart> {
        val len = total(parts)
        val a = from.coerceIn(0, len); val b = to.coerceIn(0, len)
        if (b <= a) return parts
        val out = ArrayList<VideoPart>()
        var s = 0L
        for (p in parts) {
            val e = s + p.lengthMs
            if (e <= a || s >= b) { out += p } else {
                if (a - s >= MIN_PART) out += ranged(p, p.fromMs, p.fromMs + (a - s))
                if (e - b >= MIN_PART) out += ranged(p, p.fromMs + (b - s), p.toMs)
            }
            s = e
        }
        if (out.isEmpty() || total(out) < MIN_TOTAL) return parts
        return out
    }

    /**
     * Moves the start of part [i] to [toFileMs] of its file (earlier brings back what was cut, later cuts
     * more). Held between the end of the part before it on the same file and 0.3 s short of its own end,
     * never before the recording's start, and never leaving the project under [MIN_TOTAL]. [fileLen]
     * is how much the file has (0: not known); [fileStart] the first time it has (a clip's sound cut from
     * the recording starts later than the recording does).
     */
    fun trimStart(parts: List<VideoPart>, i: Int, toFileMs: Long, fileLen: Long, fileStart: Long = 0): List<VideoPart> {
        val p = parts.getOrNull(i) ?: return parts
        var lo = fileStart.coerceAtLeast(0)
        for ((j, q) in parts.withIndex()) if (j != i && sameFile(q, p) && q.toMs <= p.fromMs) lo = maxOf(lo, q.toMs)
        if (p.fileMs >= 0) lo = maxOf(lo, p.fromMs - p.fileMs)
        lo = minOf(lo, p.fromMs)
        var hi = minOf(p.toMs - MIN_PART, p.fromMs + (total(parts) - MIN_TOTAL).coerceAtLeast(0))
        if (fileLen > 0) hi = minOf(hi, fileLen)
        hi = maxOf(hi, p.fromMs)
        val now = toFileMs.coerceAtLeast(lo).coerceAtMost(hi)
        if (now == p.fromMs) return parts
        return parts.mapIndexed { j, q -> if (j == i) ranged(q, now, q.toMs) else q }
    }

    /** Moves the end of part [i] to [toFileMs] of its file, held the same way as [trimStart] (by the next part on the file, and by [fileLen]). */
    fun trimEnd(parts: List<VideoPart>, i: Int, toFileMs: Long, fileLen: Long): List<VideoPart> {
        val p = parts.getOrNull(i) ?: return parts
        // a file of unknown length ([fileLen] 0: its source is missing) gives nothing more: the end can come in, not go out
        var hi = if (fileLen > 0) fileLen else p.toMs
        for ((j, q) in parts.withIndex()) if (j != i && sameFile(q, p) && q.fromMs >= p.toMs) hi = minOf(hi, q.fromMs)
        hi = maxOf(hi, p.toMs)
        val lo = minOf(maxOf(p.fromMs + MIN_PART, p.toMs - (total(parts) - MIN_TOTAL).coerceAtLeast(0)), p.toMs)
        val now = toFileMs.coerceAtLeast(lo).coerceAtMost(hi)
        if (now == p.toMs) return parts
        return parts.mapIndexed { j, q -> if (j == i) q.copy(toMs = now) else q }
    }

    /** The project time in [now] of the moment that was at [t] in [old]; null when that moment is gone. [end]: [t] is where something stops (the moment just before it is followed). */
    fun carry(t: Long, old: List<VideoPart>, now: List<VideoPart>, end: Boolean = false): Long? {
        val probe = if (end) t - 1 else t
        var s = 0L
        for (p in old) {
            if (probe >= s && probe < s + p.lengthMs) return placeIn(now, p, p.fromMs + (probe - s))?.let { if (end) it + 1 else it }
            s += p.lengthMs
        }
        // past the end: the end of the new project
        return if (!end && old.isNotEmpty() && t >= s) total(now) else null
    }

    private fun placeIn(parts: List<VideoPart>, of: VideoPart, fileTime: Long): Long? {
        var s = 0L
        for (q in parts) {
            if (sameFile(q, of) && fileTime >= q.fromMs && fileTime < q.toMs) return s + (fileTime - q.fromMs)
            s += q.lengthMs
        }
        return null
    }

    /** What is left, in [now], of project time [from]..[to] of [old]: from the first moment kept to the last; null when none is. */
    private fun carrySpan(from: Long, to: Long, old: List<VideoPart>, now: List<VideoPart>): Pair<Long, Long>? {
        var lo = Long.MAX_VALUE; var hi = Long.MIN_VALUE
        var s = 0L
        for (p in old) {
            val ps = s; s += p.lengthMs
            val a = maxOf(from, ps); val b = minOf(to, s)
            if (b <= a) continue
            val fa = p.fromMs + (a - ps); val fb = fa + (b - a)
            var ns = 0L
            for (q in now) {
                if (sameFile(q, p)) {
                    val x = maxOf(fa, q.fromMs); val y = minOf(fb, q.toMs)
                    if (y > x) { lo = minOf(lo, ns + x - q.fromMs); hi = maxOf(hi, ns + y - q.fromMs) }
                }
                ns += q.lengthMs
            }
        }
        return if (hi > lo) lo to hi else null
    }

    /**
     * [words] after the parts changed from [old] to [now]: each stays with the moments it was over,
     * shortened when part of them went and cut away when all of them did (or under [MIN_BLOCK] is left).
     */
    fun carryWords(words: List<WordBlock>, old: List<VideoPart>, now: List<VideoPart>): List<WordBlock> {
        if (old == now) return words
        val len = total(now)
        return words.mapNotNull { w ->
            val (a, b) = carrySpan(w.fromMs, w.toMs, old, now) ?: return@mapNotNull null
            val e = minOf(b, len)
            if (e - a < minOf(MIN_BLOCK, w.toMs - w.fromMs)) null else if (a == w.fromMs && e == w.toMs) w else w.copy(fromMs = a, toMs = e)
        }
    }

    /**
     * [photos] after the parts changed, the same way. One that went entirely is cut away unless it is in
     * [keep]: that one stays for as long as before from where its moment was.
     */
    fun carryPhotos(photos: List<PhotoBlock>, old: List<VideoPart>, now: List<VideoPart>, keep: Set<String> = emptySet()): List<PhotoBlock> {
        if (old == now) return photos
        val len = total(now)
        return photos.mapNotNull { b ->
            val span = carrySpan(b.fromMs, b.toMs, old, now)
            val a = span?.first; val e = span?.second?.let { minOf(it, len) }
            when {
                a != null && e != null && e - a >= minOf(MIN_BLOCK, b.toMs - b.fromMs) -> if (a == b.fromMs && e == b.toMs) b else b.copy(fromMs = a, toMs = e)
                b.id in keep -> {
                    val d = (b.toMs - b.fromMs).coerceAtMost(len)
                    val s = (nextKept(b.fromMs, old, now) ?: len).coerceAtMost((len - d).coerceAtLeast(0))
                    b.copy(fromMs = s, toMs = minOf(len, s + d))
                }
                else -> null
            }
        }
    }

    /** Where, in [now], the first moment from [t] on that [now] still has is. */
    private fun nextKept(t: Long, old: List<VideoPart>, now: List<VideoPart>): Long? {
        var s = 0L
        for (p in old) {
            val ps = s; s += p.lengthMs
            if (s <= t) continue
            carrySpan(maxOf(t, ps), s, old, now)?.let { return it.first }
        }
        return null
    }

    /**
     * The stretches of the OBS recording (its own times) that [old] had and [now] no longer has, merged
     * and in order: what the person took out, which is not a change of the clip's sound ([VideoEdit.change]).
     * Parts that stand for no moment (extra time, stills) are not counted.
     */
    fun dropped(old: List<VideoPart>, now: List<VideoPart>): List<Pair<Long, Long>> {
        val gone = ArrayList<Pair<Long, Long>>()
        for (p in old) {
            val r = recStart(p)
            if (r < 0) continue
            // what [now] keeps of this part's file range, then what's left of it
            val kept = now.filter { sameFile(it, p) }.map { it.fromMs to it.toMs }
            for ((a, b) in VideoEdit.minus(listOf(p.fromMs to p.toMs), kept)) gone += (a - p.fromMs + r) to (b - p.fromMs + r)
        }
        return mergeRanges(gone)
    }

    /** [x] in order with the ones that touch or overlap made one. */
    fun mergeRanges(x: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (p in x.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && p.first <= last.second) out[out.lastIndex] = last.first to maxOf(last.second, p.second) else out += p
        }
        return out
    }

    /**
     * [parts] for a clip whose sound changed from [oldClip] to [newClip] (both in the times the parts use:
     * the recording's for sound, the OBS file's for a video): each part keeps what the clip still has of
     * the moments it stands for, by their time in the recording, and what no longer exists goes. A sound
     * project (every path "") also gets the sound the clip gained, in its place in time. Parts that stand for
     * no moment stay. If nothing is left a sound project starts again from the clip; a video's parts stay as they are.
     */
    fun rebase(parts: List<VideoPart>, oldClip: Clip, newClip: Clip): List<VideoPart> {
        val keptNew = VideoEdit.kept(newClip.startMs, newClip.endMs, newClip.cleanSkips())
        val keptOld = VideoEdit.kept(oldClip.startMs, oldClip.endMs, oldClip.cleanSkips())
        if (keptNew == keptOld) return parts
        val out = ArrayList<VideoPart>()
        for (p in parts) {
            val r = recStart(p)
            if (r < 0) { out += p; continue }
            for ((a, b) in keptNew) {
                val x = maxOf(a, r); val y = minOf(b, r + p.lengthMs)
                if (y - x >= MIN_PART) out += ranged(p, p.fromMs + (x - r), p.fromMs + (y - r))
            }
        }
        val sound = parts.isNotEmpty() && parts.all { it.path.isEmpty() }
        if (sound) {
            for ((a, b) in VideoEdit.minus(keptNew, keptOld)) {
                if (b - a < MIN_PART) continue
                val i = out.indexOfFirst { it.fromMs >= b }.let { if (it < 0) out.size else it }
                val before = out.getOrNull(i - 1); val after = out.getOrNull(i)
                var piece = VideoPart("", a, b, a)
                var at = i
                if (before != null && before.toMs == a) { piece = piece.copy(fromMs = before.fromMs, fileMs = before.fileMs.takeIf { it >= 0 } ?: before.fromMs); out.removeAt(i - 1); at-- }
                if (after != null && after.fromMs == b) { piece = piece.copy(toMs = after.toMs); out.removeAt(at) }
                out.add(at, piece)
            }
            if (out.isEmpty()) return ofClip(newClip)
        }
        return if (out.isEmpty()) parts else out
    }
}
