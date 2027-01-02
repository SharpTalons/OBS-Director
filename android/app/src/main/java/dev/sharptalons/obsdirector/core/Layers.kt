package dev.sharptalons.obsdirector.core

/**
 * Clip Studio's layers as sums over a [StudioProject]: moving and adding videos, unlinking sound and captions, what is
 * heard when and how loud, what a hidden lane leaves out, and the captions of several sources. Pure: no files, no Android.
 *
 * The picture row is the parts laid end to end. A part's sound follows its picture unless it is unlinked: then it is a
 * [SoundPart] at its own place, and those moments of that file are silent in the picture row, however it is cut or moved.
 * Captions follow the sound, wherever it is, unless they are unlinked.
 */
object Layers {
    /** the music's lane and its key in [StudioProject.tracks] */
    const val MUSIC = "music"
    const val VIDEO_LANE = "video"
    const val CAPTIONS_LANE = "captions"
    /** a second language's lane and layer is "lang:" and its code */
    const val LANGUAGE = "lang:"
    fun languageLane(lang: String) = LANGUAGE + lang
    /** what a second language's line ids start with, so no two layers' blocks share one */
    private const val OF = '~'
    fun trackLineId(id: String): String = id.substringAfter(OF).substringBefore('#')
    /** the language of a caption line's id, or of a caption lane's key ("" the captions themselves) */
    fun langOf(lineId: String): String = lineId.substringBefore(OF, "")
    fun laneLang(key: String): String = if (key.startsWith(LANGUAGE)) key.removePrefix(LANGUAGE) else ""
    /** how long a closing photo or black is when added, and how long it can be made */
    const val CARD_MS = 5_000L
    const val CARD_MOST_MS = 60_000L

    /** A lane's id in [StudioProject.hidden]. */
    fun laneId(l: LayerOf): String = when (l.kind) { StudioLayerKind.VIDEO -> VIDEO_LANE; StudioLayerKind.CAPTIONS -> CAPTIONS_LANE; else -> l.id.toString() }

    /** The parts of one source that follow each other, around part [i]; a closing photo or black is alone. */
    fun stretch(parts: List<VideoPart>, i: Int): IntRange {
        val p = parts.getOrNull(i) ?: return IntRange.EMPTY
        if (p.card) return i..i
        var a = i; var z = i
        while (a > 0 && parts[a - 1].src == p.src && !parts[a - 1].card) a--
        while (z < parts.lastIndex && parts[z + 1].src == p.src && !parts[z + 1].card) z++
        return a..z
    }

    fun stretches(parts: List<VideoPart>): List<IntRange> {
        val out = ArrayList<IntRange>()
        while ((out.lastOrNull()?.last ?: -1) < parts.lastIndex) out += stretch(parts, (out.lastOrNull()?.last ?: -1) + 1)
        return out
    }

    /**
     * Words and photos of [p] once its parts are [now]: each goes with the part its middle is over, by as much as that part
     * went ([newStart] of each old part's place), its length kept. Music and unlinked sounds stay.
     */
    private fun carried(p: StudioProject, now: List<VideoPart>, newStart: (Int) -> Long): StudioProject {
        val total = Cuts.total(now)
        fun moved(from: Long, to: Long): Pair<Long, Long> {
            val middle = (from + to) / 2
            if (middle >= Cuts.total(p.parts)) return from to to
            val i = Cuts.at(p.parts, middle).first
            val a = (from + newStart(i) - Cuts.startOf(p.parts, i)).coerceIn(0, maxOf(0, total - (to - from)))
            return a to a + (to - from)
        }
        return p.copy(parts = now, words = p.words.map { w -> moved(w.fromMs, w.toMs).let { (a, z) -> w.copy(fromMs = a, toMs = z) } },
            photos = p.photos.map { b -> moved(b.fromMs, b.toMs).let { (a, z) -> b.copy(fromMs = a, toMs = z) } })
    }

    /** Moves the parts in [range] (a [stretch], or a single part of one) to before place [to] of the others. */
    fun move(p: StudioProject, range: IntRange, to: Int): StudioProject {
        val order = Cuts.order(p.parts.size, range, to)
        if (order == p.parts.indices.toList()) return p
        val now = order.map { p.parts[it] }
        return carried(p, now) { old -> Cuts.startOf(now, order.indexOf(old)) }
    }

    /**
     * Where the parts in [range] may go: before which place of the other parts (the start, and after each video), and where
     * that leaves them.
     */
    fun places(parts: List<VideoPart>, range: IntRange): List<Int> {
        val rest = parts.filterIndexed { i, _ -> i !in range }
        return listOf(0) + stretches(rest).map { it.last + 1 }
    }

    /** The next place earlier ([dir] < 0) or later; null when it is at that end. */
    fun step(parts: List<VideoPart>, range: IntRange, dir: Int): Int? =
        if (range.isEmpty()) null else places(parts, range).let { at -> if (dir < 0) at.lastOrNull { it < range.first } else at.firstOrNull { it > range.first } }

    /** The place a video held with its middle at [centre] ms goes to: after the videos whose middles are before it. */
    fun placeAt(parts: List<VideoPart>, range: IntRange, centre: Long): Int {
        val rest = parts.filterIndexed { i, _ -> i !in range }
        var at = 0L
        var to = 0
        for (s in stretches(rest)) {
            val len = s.sumOf { rest[it].lengthMs }
            if (at + len / 2 < centre) to = s.last + 1
            at += len
        }
        return to
    }

    /** The unlinked sound [id] put at [atMs] of a project: never before its start, nor so late that none of it is heard. */
    fun moveSound(p: StudioProject, id: String, atMs: Long): StudioProject {
        val s = p.freed.firstOrNull { it.id == id } ?: return p
        val at = atMs.coerceIn(0, maxOf(0, Cuts.total(p.parts) - Cuts.MIN_PART))
        return if (at == s.atMs) p else p.copy(freed = p.freed.map { if (it.id == id) it.copy(atMs = at) else it })
    }

    /**
     * Trims the start ([start]) or end of the unlinked sound [id] to [fileTime] of its file, which has [from]..[to]. Trimming
     * the start keeps its end where it is heard. Its picture stays silent where it was taken from.
     */
    fun trimSound(p: StudioProject, id: String, start: Boolean, fileTime: Long, from: Long, to: Long): StudioProject {
        val s = p.freed.firstOrNull { it.id == id } ?: return p
        val now = if (start) {
            val lo = maxOf(from, s.fromMs - s.atMs)
            val a = fileTime.coerceIn(minOf(lo, s.fromMs), maxOf(minOf(lo, s.fromMs), s.toMs - Cuts.MIN_PART))
            s.copy(fromMs = a, atMs = s.atMs + (a - s.fromMs), fileMs = if (s.fileMs >= 0) s.fileMs + (a - s.fromMs) else s.fileMs)
        } else s.copy(toMs = fileTime.coerceIn(s.fromMs + Cuts.MIN_PART, maxOf(s.fromMs + Cuts.MIN_PART, maxOf(to, s.toMs))))
        return if (now == s) p else p.copy(freed = p.freed.map { if (it.id == id) now else it })
    }

    /** What a video's parts of source [src] stand for, in [plain] (the video's parts as it is now): each piece by its moments in the recording. */
    private fun piecesIn(plain: List<VideoPart>, path: String, fromMs: Long, fileMs: Long, length: Long): List<Triple<VideoPart, Long, Long>> =
        plain.filter { it.fileMs >= 0 }.mapNotNull { q ->
            val x = maxOf(fileMs, q.fileMs); val y = minOf(fileMs + length, q.fileMs + q.lengthMs)
            if (y - x < 40) null else Triple(q, q.fromMs + (x - q.fileMs), y - x)
        }

    /**
     * [p] after the video of source [src] came anew: [plain] is its parts as they are now, [stale] says which of the files the
     * project has are no longer the video. Each part, unlinked sound and held caption keeps the moments of the recording it
     * stood for, so cuts stay cuts; extra time at the ends stays where it can; words and photos stay with their moments.
     */
    fun onto(p: StudioProject, src: String, plain: List<VideoPart>, stale: (String) -> Boolean): StudioProject {
        fun old(q: VideoPart) = q.src == src && q.path.isNotEmpty() && stale(q.path)
        fun extra(q: VideoPart) = q.fileMs < 0 && !q.still
        val lead = plain.takeWhile { extra(it) }.lastOrNull()
        val tail = plain.takeLastWhile { extra(it) }.firstOrNull()
        val mine = p.parts.filter { it.src == src }
        var seen = false
        var changed = false
        val parts = ArrayList<VideoPart>()
        for (q in p.parts) {
            if (q.src != src) { parts += q; continue }
            val leading = !seen
            if (q.fileMs >= 0) seen = true
            if (!old(q)) { parts += q; continue }
            changed = true
            parts += when {
                q.fileMs >= 0 -> piecesIn(plain, q.path, q.fromMs, q.fileMs, q.lengthMs).map { (to, from, len) ->
                    VideoPart(to.path, from, from + len, to.fileMs + (from - to.fromMs), q.still, src)
                }
                extra(q) -> listOfNotNull(if (leading) lead?.let { it.copy(fromMs = it.toMs - minOf(q.lengthMs, it.lengthMs), src = src) }
                    else tail?.let { it.copy(toMs = it.fromMs + minOf(q.lengthMs, it.lengthMs), src = src) })
                else -> emptyList()
            }
        }
        if (parts.none { it.src == src } && mine.isNotEmpty()) parts += plain.map { it.copy(src = src) }
        fun sounds(list: List<SoundPart>) = list.flatMap { s ->
            if (s.src != src || s.path.isEmpty() || !stale(s.path)) listOf(s) else {
                changed = true
                if (s.fileMs < 0) emptyList() else piecesIn(plain, s.path, s.fromMs, s.fileMs, s.lengthMs).mapIndexed { i, (to, from, len) ->
                    val file = to.fileMs + (from - to.fromMs)
                    // how far the file's times moved: what it silences moved as far
                    val by = from - (s.fromMs + (file - s.fileMs))
                    s.copy(id = if (i == 0 || s.id.isEmpty()) s.id else "${s.id}-$i", path = to.path, fromMs = from, toMs = from + len, fileMs = file,
                        atMs = s.atMs + (file - s.fileMs), ofFrom = if (s.ofFrom >= 0) s.ofFrom + by else -1, ofTo = if (s.ofFrom >= 0) s.ofTo + by else -1)
                }
            }
        }
        val freed = sounds(p.freed)
        val links = p.links.map { l -> l.copy(held = sounds(l.held)) }
        if (!changed) return p
        // both rows of parts by what they show, so words and photos find their moments again
        fun byMoment(row: List<VideoPart>): List<VideoPart> {
            var had = false
            return row.map { q ->
                if (q.src != src) return@map q
                val first = !had
                if (q.fileMs >= 0) had = true
                when {
                    q.fileMs >= 0 -> VideoPart("moment$src", q.fileMs, q.fileMs + q.lengthMs)
                    q.still -> VideoPart("still " + q.path, q.fromMs, q.toMs)
                    first -> VideoPart("lead$src", Int.MAX_VALUE - q.lengthMs, Int.MAX_VALUE.toLong())
                    else -> VideoPart("tail$src", 0, q.lengthMs)
                }
            }
        }
        val before = byMoment(p.parts); val after = byMoment(parts)
        return p.copy(parts = parts, freed = freed, links = links, words = Cuts.carryWords(p.words, before, after),
            photos = Cuts.carryPhotos(p.photos, before, after, p.photos.map { it.id }.toSet()), playheadMs = p.playheadMs.coerceIn(0, Cuts.total(parts)))
    }

    /**
     * The photos as they are drawn: those that were a sound project's photos ([PhotoBlock.shot]) come and go as
     * [StudioProject.between] says, worked out from where they are now, so a moved or trimmed one still dissolves into the next.
     */
    fun shownPhotos(p: StudioProject): List<PhotoBlock> {
        if (p.photos.none { it.shot }) return p.photos
        val shots = shots(p)
        fun len(b: PhotoBlock) = b.toMs - b.fromMs
        val styled = shots.mapIndexed { i, b ->
            val before = shots.getOrNull(i - 1)?.takeIf { it.toMs == b.fromMs }
            val after = shots.getOrNull(i + 1)?.takeIf { it.fromMs == b.toMs }
            val edge = minOf(400L, len(b) / 4).coerceAtLeast(1)
            val fade = p.between == StudioExport.Between.FADE
            val lead = if (p.between == StudioExport.Between.DISSOLVE && before != null) minOf(700L, len(before) / 3, len(b) / 3).coerceAtLeast(1) else 0L
            b.copy(leadMs = lead, inMs = if (fade || before == null) edge else 0, outMs = if (fade || after == null) edge else 0)
        }
        return styled + p.photos.filterNot { it.shot }
    }

    /** The row of a sound project's photos, in time order. */
    fun shots(p: StudioProject): List<PhotoBlock> = p.photos.filter { it.shot }.sortedBy { it.fromMs }

    /** Moves shot [id] to place [to] of the row; the lengths stay with their photos, the gaps where they are. */
    fun moveShot(p: StudioProject, id: String, to: Int): StudioProject {
        val row = shots(p)
        val from = row.indexOfFirst { it.id == id }
        if (from < 0 || to !in row.indices || from == to) return p
        val order = row.toMutableList().apply { add(to, removeAt(from)) }
        val gaps = row.zipWithNext { a, b -> b.fromMs - a.toMs }
        var at = row.first().fromMs
        val placed = order.mapIndexed { i, b -> b.copy(fromMs = at, toMs = at + (b.toMs - b.fromMs)).also { at = it.toMs + gaps.getOrElse(i) { 0 } } }.associateBy { it.id }
        return p.copy(photos = p.photos.map { placed[it.id] ?: it })
    }

    /**
     * The start ([start]) or end of shot [id] moved to [t]: a neighbour that touches it gives or takes that time, each keeping
     * half a second at least.
     */
    fun shotEdge(p: StudioProject, id: String, start: Boolean, t: Long): StudioProject {
        val row = shots(p)
        val i = row.indexOfFirst { it.id == id }
        val b = row.getOrNull(i) ?: return p
        val other = if (start) row.getOrNull(i - 1)?.takeIf { it.toMs == b.fromMs } else row.getOrNull(i + 1)?.takeIf { it.fromMs == b.toMs }
        val least = StudioExport.MIN_PHOTO_MS
        val lo = if (start) (other?.let { it.fromMs + least } ?: 0L) else b.fromMs + least
        val hi = if (start) b.toMs - least else (other?.let { it.toMs - least } ?: Cuts.total(p.parts))
        if (hi < lo) return p
        val edge = t.coerceIn(lo, hi)
        return p.copy(photos = p.photos.map {
            when (it.id) {
                b.id -> if (start) it.copy(fromMs = edge) else it.copy(toMs = edge)
                other?.id -> if (start) it.copy(toMs = edge) else it.copy(fromMs = edge)
                else -> it
            }
        })
    }

    /** [p] with [parts] (and the videos [added] they are of) at the end. A sound project becomes a video project. */
    fun append(p: StudioProject, parts: List<VideoPart>, added: List<AddedVideo> = emptyList()): StudioProject = insert(p, p.parts.size, parts, added)

    /** The same after the video part [i] is of. */
    fun insertAfter(p: StudioProject, i: Int, parts: List<VideoPart>, added: List<AddedVideo> = emptyList()): StudioProject =
        insert(p, stretch(p.parts, i).let { if (it.isEmpty()) p.parts.size else it.last + 1 }, parts, added)

    private fun insert(p: StudioProject, at: Int, parts: List<VideoPart>, added: List<AddedVideo>): StudioProject {
        if (parts.isEmpty()) return p
        val base = if (p.kind == StudioProject.SOUND && added.isNotEmpty()) asVideo(p) else p
        val now = base.parts.subList(0, at) + parts + base.parts.subList(at, base.parts.size)
        val more = Cuts.total(parts)
        return carried(base, now) { old -> Cuts.startOf(base.parts, old) + if (old >= at) more else 0 }.copy(added = base.added + added)
    }

    /** A closing photo ([path] its picture) or black (""): a still, silent part. */
    fun card(path: String, id: String = ClipStore.newId()): VideoPart = VideoPart(path, 0, CARD_MS, still = true, src = VideoPart.CARD + id)

    /** The project's own parts: its clip's, not an added video's nor a closing card. */
    fun own(parts: List<VideoPart>): List<VideoPart> = parts.filter { it.src.isEmpty() }

    /** Whether [p] is of its own clip's parts only: then it can take the place of the video on the phone. */
    fun onlyOwn(p: StudioProject): Boolean = p.parts.all { it.src.isEmpty() }

    /** [old] with its own parts now [own] (cut, filled in, brought back): added videos and cards stay behind what they followed. */
    fun reseat(old: List<VideoPart>, own: List<VideoPart>): List<VideoPart> {
        if (old.all { it.src.isEmpty() }) return own
        // the moment of the recording a part stands for; -1: none
        fun moment(q: VideoPart) = if (q.fileMs >= 0) q.fileMs else if (q.path.isEmpty()) q.fromMs else -1L
        val after = HashMap<Int, ArrayList<VideoPart>>()
        var before: VideoPart? = null
        var count = 0
        for (q in old) {
            if (q.src.isEmpty()) { before = q; count++; continue }
            val b = before
            val at = when {
                b == null -> 0
                moment(b) >= 0 -> own.indexOfLast { moment(it) in 0 until moment(b) + b.lengthMs } + 1
                else -> minOf(count, own.size)
            }
            after.getOrPut(at) { ArrayList() } += q
        }
        val out = ArrayList<VideoPart>()
        for (i in 0..own.size) { after[i]?.let { out += it }; if (i < own.size) out += own[i] }
        return out
    }

    /** Stretches [ranges] of the own parts' time (as if they were alone) as stretches of the project's. */
    fun ownToProject(parts: List<VideoPart>, ranges: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var at = 0L; var mine = 0L
        for (q in parts) {
            if (q.src.isEmpty()) {
                for ((a, b) in ranges) { val x = maxOf(a, mine); val y = minOf(b, mine + q.lengthMs); if (y > x) out += (at + x - mine) to (at + y - mine) }
                mine += q.lengthMs
            }
            at += q.lengthMs
        }
        return Cuts.mergeRanges(out)
    }

    /**
     * A sound project as a video project: its sound under black, its photos timed over it, each keeping its crop, zoom,
     * fades and dissolve.
     */
    fun asVideo(p: StudioProject): StudioProject {
        if (p.kind == StudioProject.VIDEO) return p
        val lengths = StudioExport.durations(Cuts.total(p.parts), p.shots.map { it.weight })
        var at = 0L
        val last = p.shots.lastIndex
        val fade = p.between == StudioExport.Between.FADE
        val photos = p.shots.mapIndexed { i, s ->
            // the same edges and dissolve as the sound project's picture has
            val edge = minOf(400L, lengths[i] / 4).coerceAtLeast(1)
            val lead = if (p.between == StudioExport.Between.DISSOLVE && i > 0) minOf(700L, lengths[i - 1] / 3, lengths[i] / 3).coerceAtLeast(1) else 0L
            PhotoBlock("shot-$i", s.path, look = "full", fromMs = at, toMs = at + lengths[i], zoom = p.zoom, fade = false, fx = s.fx, fy = s.fy,
                shot = true, leadMs = lead, inMs = if (fade || i == 0) edge else 0, outMs = if (fade || i == last) edge else 0).also { at += lengths[i] }
        }
        val l = p.layers
        val layers = if (l.isEmpty() || l.any { it.kind == StudioLayerKind.VIDEO }) l
            else l.flatMap { if (it.kind == StudioLayerKind.PHOTOS) listOf(it, LayerOf(l.maxOf { x -> x.id } + 1, StudioLayerKind.VIDEO)) else listOf(it) }
        return p.copy(kind = StudioProject.VIDEO, soundBased = true, shots = emptyList(), photos = photos + p.photos, shape = p.shape ?: StudioExport.Shape.TALL, layers = layers)
    }

    /** The sources that have sound, in the order they came into the project: its own clip, then the added ones; then the music. */
    fun soundKeys(p: StudioProject): List<String> {
        val there = (p.parts.filter { !it.card }.map { it.src } + p.freed.map { it.src }).toSet()
        val order = listOf("") + p.added.map { it.id }
        return order.filter { it in there } + there.filter { it !in order } + listOfNotNull(MUSIC.takeIf { p.music != null })
    }

    /** Where the sound of source [src] lies now: under its picture, and where it was put when unlinked. In project order. */
    fun soundPlaces(p: StudioProject, src: String): List<SoundPart> {
        val out = ArrayList<SoundPart>()
        var at = 0L
        for (q in p.parts) {
            if (q.src == src && !q.card) {
                val gone = p.freed.filter { it.src == src && it.path == q.path }.map { it.silences }
                for ((a, b) in VideoEdit.minus(listOf(q.fromMs to q.toMs), gone))
                    out += SoundPart("", src, q.path, a, b, at + a - q.fromMs, if (q.fileMs >= 0) q.fileMs + a - q.fromMs else -1)
            }
            at += q.lengthMs
        }
        out += p.freed.filter { it.src == src }
        return out.sortedBy { it.atMs }
    }

    fun unlinked(p: StudioProject, src: String): Boolean = p.freed.any { it.src == src }

    /** Frees the sound of source [src] from its picture, where it is now. */
    fun unlink(p: StudioProject, src: String, newId: () -> String = ClipStore::newId): StudioProject {
        if (unlinked(p, src)) return p
        val pieces = ArrayList<SoundPart>()
        for (s in soundPlaces(p, src)) {
            val last = pieces.lastOrNull()
            // split parts side by side are one sound
            if (last != null && last.path == s.path && last.toMs == s.fromMs && last.atMs + last.lengthMs == s.atMs) pieces[pieces.lastIndex] = last.copy(toMs = s.toMs)
            else pieces += s.copy(id = newId())
        }
        for (i in pieces.indices) pieces[i] = pieces[i].copy(ofFrom = pieces[i].fromMs, ofTo = pieces[i].toMs)
        return if (pieces.isEmpty()) p else p.copy(freed = p.freed + pieces)
    }

    /** The sound of [src] back under its picture. */
    fun relink(p: StudioProject, src: String): StudioProject = if (!unlinked(p, src)) p else p.copy(freed = p.freed.filterNot { it.src == src })

    fun captionsUnlinked(p: StudioProject, src: String, lang: String = ""): Boolean = p.links.any { it.src == src && it.lang == lang && it.free }

    /** Frees the captions of [src] (in [lang]; "" the captions themselves): they stay where they are now whatever its sound does. */
    fun unlinkCaptions(p: StudioProject, src: String, lang: String = ""): StudioProject {
        if (captionsUnlinked(p, src, lang)) return p
        // a second language stays where the first captions have it now, also where those were unlinked and moved
        val first = p.links.firstOrNull { it.src == src && it.lang.isEmpty() && it.free }.takeIf { lang.isNotEmpty() }
        val link = CaptionLink(src, true, first?.held ?: soundPlaces(p, src), lang = lang, base = first?.moves.orEmpty())
        return p.copy(links = p.links.filterNot { it.src == src && it.lang == lang } + link)
    }

    /** The captions of [src] back where its sound says them. */
    fun relinkCaptions(p: StudioProject, src: String, lang: String = ""): StudioProject =
        if (p.links.none { it.src == src && it.lang == lang }) p else p.copy(links = p.links.filterNot { it.src == src && it.lang == lang })

    /** Moves unlinked captions of [src] by [by] ms: the line [line], or all of them when it is "". */
    fun moveCaptions(p: StudioProject, src: String, by: Long, line: String = "", lang: String = ""): StudioProject =
        if (by == 0L || !captionsUnlinked(p, src, lang)) p
        else p.copy(links = p.links.map { if (it.src == src && it.lang == lang) it.copy(moves = it.moves + (line to (it.moves[line] ?: 0) + by)) else it })

    /** How lane [key] sounds. The clip's volume and the music's volume and "only" are the project's own fields, kept in one place. */
    fun trackOf(p: StudioProject, key: String): Track {
        val t = p.tracks[key] ?: Track()
        return when (key) {
            "" -> t.copy(volume = p.soundVolume)
            MUSIC -> t.copy(volume = p.music?.volume ?: 1f, only = p.music?.only == true)
            else -> t
        }
    }

    fun withTrack(p: StudioProject, key: String, t: Track): StudioProject {
        val volume = t.volume.coerceIn(0f, 1.5f)
        val kept = when (key) { "" -> t.copy(volume = 1f); MUSIC -> t.copy(volume = 1f, only = false); else -> t.copy(volume = volume) }
        val tracks = if (kept == Track()) p.tracks - key else p.tracks + (key to kept)
        return when (key) {
            "" -> p.copy(tracks = tracks, soundVolume = volume)
            MUSIC -> p.copy(tracks = tracks, music = p.music?.copy(volume = volume, only = t.only))
            else -> p.copy(tracks = tracks)
        }
    }

    /** The lanes heard alone ("Only this"); empty: all are. */
    fun onlyKeys(p: StudioProject): Set<String> = soundKeys(p).filter { trackOf(p, it).only }.toSet()

    /**
     * One sound of the finished video: [path] (of source [key]; "music": its uri) from [fromMs] to [toMs], heard from [atMs],
     * [gain] times as loud. It fades over the run it is part of, [runFrom]..[runTo] of the project. [duck]: the music, lowered for speech.
     */
    data class Sound(val key: String, val path: String, val fromMs: Long, val toMs: Long, val atMs: Long, val gain: Float,
                     val fadeInMs: Long = 0, val fadeOutMs: Long = 0, val runFrom: Long = 0, val runTo: Long = 0, val duck: Boolean = false,
                     /** unlinked from its picture: heard from a place of its own */
                     val freed: Boolean = false) {
        /** how loud at project time [t], before any lowering for speech */
        fun gainAt(t: Long): Float {
            var g = gain
            if (fadeInMs > 0) g *= ((t - runFrom).toFloat() / fadeInMs).coerceIn(0f, 1f)
            if (fadeOutMs > 0) g *= ((runTo - t).toFloat() / fadeOutMs).coerceIn(0f, 1f)
            return g
        }
    }

    /**
     * Everything that is heard, for the preview and the export alike: muted lanes are out, with "Only this" the others too,
     * overlapping sounds each keep their own level, and nothing runs past the picture's end.
     */
    fun audioPlan(p: StudioProject): List<Sound> {
        val total = Cuts.total(p.parts)
        val only = onlyKeys(p)
        val out = ArrayList<Sound>()
        for (key in soundKeys(p)) {
            val t = trackOf(p, key)
            if (t.mute || only.isNotEmpty() && key !in only) continue
            if (key == MUSIC) {
                val m = p.music!!
                val end = minOf(total, m.lengthMs - m.startMs)
                if (end <= 0) continue
                // the song's own fade, unless the lane says its own
                val own = if (m.fade) minOf(1500L, end / 4).coerceAtLeast(1) else 0L
                out += Sound(key, m.uri, m.startMs, m.startMs + end, 0, t.volume, if (t.fadeInMs > 0) t.fadeInMs else own,
                    if (t.fadeOutMs > 0) t.fadeOutMs else own, 0, end,
                    // (lowered for speech only while some speech is heard)
                    duck = m.duck && !m.only && out.isNotEmpty())
                continue
            }
            val places = soundPlaces(p, key).filter { it.atMs < total && it.atMs + it.lengthMs > 0 }
            // runs: the stretches with no gap, over which the lane fades in and out
            val runs = Cuts.mergeRanges(places.map { it.atMs to minOf(total, it.atMs + it.lengthMs) })
            for (s in places) {
                val cut = maxOf(0, -s.atMs)
                val at = s.atMs + cut
                val len = minOf(s.lengthMs - cut, total - at)
                if (len <= 0) continue
                val (a, z) = runs.first { at >= it.first && at < it.second }
                out += Sound(key, s.path, s.fromMs + cut, s.fromMs + cut + len, at, t.volume, t.fadeInMs, t.fadeOutMs, a, z, freed = s.id.isNotEmpty())
            }
        }
        return out
    }

    /** [sounds] in as few rows as hold them without two at once: what one player, or one row of the export, can carry. */
    fun rows(sounds: List<Sound>): List<List<Sound>> {
        val rows = ArrayList<ArrayList<Sound>>()
        for (s in sounds.sortedBy { it.atMs }) {
            val row = rows.firstOrNull { it.last().let { last -> last.atMs + last.toMs - last.fromMs <= s.atMs } } ?: ArrayList<Sound>().also { rows += it }
            row += s
        }
        return rows
    }

    /** Whether the export needs the sound laid out from [audioPlan]: something is unlinked, muted, faded or heard alone. */
    fun plansSound(p: StudioProject): Boolean = p.freed.isNotEmpty() || p.tracks.values.any { it.mute || it.only || it.fadeInMs > 0 || it.fadeOutMs > 0 }

    /** How lane [key] fades in and out; the song's own fade while the lane says none. */
    fun fades(p: StudioProject, key: String): Pair<Long, Long> {
        val t = trackOf(p, key)
        val m = p.music
        if (key != MUSIC || m == null || !m.fade) return t.fadeInMs to t.fadeOutMs
        val own = maxOf(1L, minOf(1500L, minOf(Cuts.total(p.parts), m.lengthMs - m.startMs) / 4))
        return (if (t.fadeInMs > 0) t.fadeInMs else own) to (if (t.fadeOutMs > 0) t.fadeOutMs else own)
    }

    /** Lane [key] fading in over [inMs] and out over [outMs]; the song's own fade is then said by these two. */
    fun withFades(p: StudioProject, key: String, inMs: Long, outMs: Long): StudioProject {
        val now = withTrack(p, key, trackOf(p, key).copy(fadeInMs = inMs.coerceAtLeast(0), fadeOutMs = outMs.coerceAtLeast(0)))
        return if (key == MUSIC) now.copy(music = now.music?.copy(fade = false)) else now
    }

    /**
     * [p] as it is seen: what is on a hidden lane left out. "video" stays in [StudioProject.hidden] for whoever draws the picture
     * (black, its sound still heard); sound is muted on its own lane, not hidden.
     */
    fun visible(p: StudioProject): StudioProject {
        if (p.hidden.isEmpty()) return p
        fun gone(kind: StudioLayerKind): Boolean {
            // (a project from before layers were kept has these two under their first ids)
            val of = p.layers.ifEmpty { listOf(LayerOf(1, StudioLayerKind.WORDS), LayerOf(2, StudioLayerKind.PHOTOS)) }.filter { it.kind == kind }
            return of.isNotEmpty() && of.all { laneId(it) in p.hidden }
        }
        val photos = gone(StudioLayerKind.PHOTOS)
        // a hidden photo is not the thumbnail either: it would show for the first moment
        val cover = if (photos && (p.photos.any { it.path == p.cover } || p.shots.any { it.path == p.cover })) "" else p.cover
        return p.copy(words = if (gone(StudioLayerKind.WORDS)) emptyList() else p.words,
            photos = if (photos) emptyList() else p.photos, shots = if (photos) emptyList() else p.shots, cover = cover,
            captions = if (CAPTIONS_LANE in p.hidden) p.captions.copy(on = false) else p.captions,
            second = p.hidden.filter { it.startsWith(LANGUAGE) }.fold(p.second) { all, id -> id.removePrefix(LANGUAGE).let { all + (it to secondStyle(p, it).copy(on = false)) } })
    }

    /**
     * A source's captions ([lines], session time) and the session time of a part's first moment (null: none). [all]: the
     * clip's captions as stored, with its other languages.
     */
    class CaptionSource(val lines: List<CaptionLine>, val all: Captions? = null, val sessionAt: (VideoPart) -> Long?)

    /** A caption line in the project's time, the source it is of and its language ("" the captions themselves). */
    data class Heard(val src: String, val line: CaptionLine, val lang: String = "")

    private fun captionKeys(p: StudioProject): List<String> =
        (soundKeys(p).filter { it != MUSIC } + p.links.filter { it.free }.map { it.src }).distinct()

    /** The first captions of [src] over [held] (or where its sound lies), moved by [moves]; ids as the clip has them. */
    private fun firstOf(p: StudioProject, src: String, from: CaptionSource, held: List<SoundPart>?, moves: Map<String, Long>): List<CaptionLine> {
        val pieces = (held ?: soundPlaces(p, src)).map { it.atMs to VideoPart(it.path, it.fromMs, it.toMs, it.fileMs, src = src) }
        return CaptionVideo.onPieces(from.lines, pieces, from.sessionAt).map { line ->
            val by = (moves[""] ?: 0) + (moves[line.id.substringBefore('#')] ?: 0)
            if (by == 0L) line else moved(line, by)
        }.sortedBy { it.fromMs }
    }

    private fun moved(line: CaptionLine, by: Long) = line.copy(fromMs = line.fromMs + by, toMs = line.toMs + by,
        words = line.words.map { it.copy(fromMs = it.fromMs + by, toMs = it.toMs + by) })

    /** [lines] held within the video, each source's ids made its own. */
    private fun placed(total: Long, src: String, lang: String, lines: List<CaptionLine>, ids: HashSet<String>): List<Heard> = lines.mapNotNull { line ->
        val a = line.fromMs.coerceAtLeast(0); val z = minOf(total, line.toMs)
        if (z <= a) return@mapNotNull null
        // the same clip added twice: its lines are told apart
        val id = if (ids.add(line.id)) line.id else "${line.id}#$src"
        // (its words with it: none is left out, none stands outside the video)
        Heard(src, line.copy(id = id, fromMs = a, toMs = z, words = line.words.map { it.copy(fromMs = it.fromMs.coerceIn(a, z), toMs = it.toMs.coerceIn(a, z)) }), lang)
    }

    /**
     * The captions of every source in the project's time: each line where its source's sound says it, or where it was put
     * when unlinked. None with captions off.
     */
    fun captionsOf(p: StudioProject, source: (String) -> CaptionSource?): List<Heard> {
        if (!p.captions.on) return emptyList()
        val total = Cuts.total(p.parts)
        val out = ArrayList<Heard>()
        val ids = HashSet<String>()
        for (src in captionKeys(p)) {
            val from = source(src) ?: continue
            val link = p.links.firstOrNull { it.src == src && it.lang.isEmpty() && it.free }
            out += placed(total, src, "", firstOf(p, src, from, link?.held, link?.moves.orEmpty()), ids)
        }
        return out.sortedBy { it.line.fromMs }
    }

    /** The second languages the project's clips have, in the order they came: each is a layer. */
    fun languagesOf(p: StudioProject, source: (String) -> CaptionSource?): List<String> =
        captionKeys(p).flatMap { source(it)?.all?.tracks.orEmpty().map { t -> t.lang } }.distinct()

    /**
     * The second captions in [lang] in the project's time. Their times are the first captions': each translation shows
     * while the lines it is of do, wherever they are (moved, trimmed, cut, unlinked), unless it was unlinked itself; then
     * it stays where it was then, moved as the person moved it. A translation has no word times of its own: the words
     * share the time of their line evenly (a language written without spaces is shown a line at a time).
     */
    fun secondOf(p: StudioProject, lang: String, source: (String) -> CaptionSource?): List<Heard> {
        val total = Cuts.total(p.parts)
        val out = ArrayList<Heard>()
        val ids = HashSet<String>()
        for (src in captionKeys(p)) {
            val from = source(src) ?: continue
            val captions = from.all ?: continue
            if (CaptionTracks.track(captions, lang) == null) continue
            val own = p.links.firstOrNull { it.src == src && it.lang == lang && it.free }
            val first = p.links.firstOrNull { it.src == src && it.lang.isEmpty() && it.free }
            val shown = if (own != null) firstOf(p, src, from, own.held, own.base) else firstOf(p, src, from, first?.held, first?.moves.orEmpty())
            // a run of lines that follow each other: the same words met again (a part used twice) start a new one
            val runs = ArrayList<ArrayList<CaptionLine>>()
            for (line in shown.map { it.copy(id = it.id.substringBefore('#')) }) {
                val run = runs.lastOrNull()
                if (run == null || line.fromMs - run.last().toMs > 2_500 || run.any { it.id == line.id }) runs += arrayListOf(line) else run += line
            }
            val lines = runs.flatMap { run -> CaptionTracks.lines(captions, lang, run) }.map { line ->
                val by = own?.let { (it.moves[""] ?: 0) + (it.moves[line.id] ?: 0) } ?: 0
                val n = line.words.size.coerceAtLeast(1)
                val each = (line.toMs - line.fromMs) / n
                moved(line.copy(id = "$lang$OF${line.id}", words = line.words.mapIndexed { i, w ->
                    w.copy(fromMs = line.fromMs + i * each, toMs = if (i == n - 1) line.toMs else line.fromMs + (i + 1) * each)
                }), by)
            }
            // (the same line cut in two by a join gets its own id)
            out += placed(total, src, lang, lines, ids)
        }
        return out.sortedBy { it.line.fromMs }
    }

    /** The look of a second language that has none of its own yet: yellow, slanted, a little smaller than the first captions. */
    val SECOND_LOOK = CaptionStyle(on = true, look = "elegant", textColour = CaptionColours.YELLOW, scale = 0.9f)

    fun secondStyle(p: StudioProject, lang: String): CaptionStyle = p.second[lang] ?: SECOND_LOOK

    /** The look of the captions in [lang] ("" the captions themselves), and the project with it changed. */
    fun styleOf(p: StudioProject, lang: String): CaptionStyle = if (lang.isEmpty()) p.captions else secondStyle(p, lang)

    fun withStyle(p: StudioProject, lang: String, style: CaptionStyle): StudioProject =
        if (lang.isEmpty()) p.copy(captions = style) else p.copy(second = p.second + (lang to style))

    // ------------------------------------------------------------- the finished mix

    /** where the mix starts to be bent, and what it never passes (1 is full scale) */
    private const val MIX_KNEE = 0.9f
    private const val MIX_TOP = 0.98f

    /**
     * What every sound is turned down by, each 10 ms of the project, so that several loud layers together don't clip:
     * where the loudest samples of the sounds that play at once ([level], 0..1) add up past the knee, their sum is bent to
     * stay under full scale. One curve for the preview and the export. It dips just ahead and comes back over half a
     * second. Empty: nothing needs it. A sound on its own is never touched.
     */
    fun mixCurve(plan: List<Sound>, total: Long, level: (Sound, Long) -> Float): FloatArray {
        val n = (total / 10).toInt().coerceAtLeast(0)
        val sum = FloatArray(n)
        val count = IntArray(n)
        for (s in plan) {
            val from = (s.atMs / 10).toInt().coerceAtLeast(0)
            val to = (((s.atMs + s.toMs - s.fromMs) + 9) / 10).toInt().coerceAtMost(n)
            for (k in from until to) { val v = level(s, maxOf(s.atMs, k * 10L)); if (v > 0f) { sum[k] += v; count[k]++ } }
        }
        val out = FloatArray(n) { 1f }
        var any = false
        for (k in 0 until n) if (count[k] > 1 && sum[k] > MIX_KNEE) {
            val bent = MIX_KNEE + (MIX_TOP - MIX_KNEE) * kotlin.math.tanh((sum[k] - MIX_KNEE) / (MIX_TOP - MIX_KNEE))
            out[k] = bent / sum[k]
            any = true
        }
        if (!any) return FloatArray(0)
        // down before the peak arrives, and back gently
        val down = FloatArray(n) { k -> var v = out[k]; for (j in k until minOf(n, k + 4)) v = minOf(v, out[j]); v }
        var g = 1f
        for (k in 0 until n) { g = minOf(down[k], g + 0.02f); down[k] = g }
        return down
    }

    /** [mix] at project time [t]; 1 with none. */
    fun mixAt(mix: FloatArray, t: Long): Float = if (mix.isEmpty()) 1f else mix[(t / 10).toInt().coerceIn(0, mix.lastIndex)]

}
