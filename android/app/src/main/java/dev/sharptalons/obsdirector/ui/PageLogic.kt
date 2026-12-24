package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.Recording

/*
 * The thinking behind Clip info and the Recordings list, kept free of Compose so it can be tested on its own:
 * which one state a clip's video is in (the video card, and the one status line of a clip row), which clip
 * numbers over a session's sound share a pill, the session's sound across an OBS recording, and the list
 * itself: sessions by day with their clips, what a search or a chip leaves, and the clip list's one line.
 */

/** The video card's states, in the order they are tried: the first that fits is shown. */
internal enum class VideoStep { DOWNLOADING, CHANGED, FAILED, EXTRACTING, WAITING, COMING, READY, ON_PHONE, NONE }

/** The colour of a state: what it says about the video. */
internal enum class VideoTone { OK, AMBER, RED, BLUE, PLAIN }

/** What the button of the card does; [VideoCard.buttonName] is its whole name for TalkBack. */
internal enum class VideoAct { EXTRACT, ASK, DOWNLOAD, UPDATE, EXTRACT_AGAIN, CHANGE }

/** Everything known about a clip's video, as plain facts (see [videoCard]). */
internal data class VideoFacts(
    /** the clip is in an OBS recording the PC can cut it from (a PC with booth lists): else there is no card unless the phone has a video */
    val canExtract: Boolean,
    val controller: Boolean,
    /** the video on this phone: its quality ("720", "1080", "full"), size, and whether Clip Studio added to it */
    val onPhone: Boolean = false,
    val quality: String = "",
    val bytes: Long = 0,
    val edited: Boolean = false,
    /** coming to this phone now: how far (null: not known) and in words */
    val downloading: Boolean = false,
    val downloadFraction: Float? = null,
    val downloadWords: String = "",
    /** the clip's sound changed since the phone's video was made: how much was cut from it and added to it */
    val soundChanged: Boolean = false,
    val shrankMs: Long = 0,
    val grewMs: Long = 0,
    /** the newest job on the PC for this clip: its state (null: none), how far, when, and what went wrong */
    val job: String? = null,
    val progress: Double = 0.0,
    val after: Boolean = false,
    val error: String = "",
    /** the clip changed since the PC's video was made (its booth list signature differs) */
    val jobOutdated: Boolean = false,
    /** asked to come to this phone by itself once it's ready */
    val wanted: Boolean = false,
)

/**
 * The card: [title] and [line] (one each), at most one button ([button] shown, [buttonName] for TalkBack, [act] what it does),
 * [percent] on the right while something runs, [again] for the "Extract video again" text button, and the two-part bar:
 * how far it is extracted and how far on this phone, each with its label. [short] is the clip row's one status line.
 */
internal data class VideoCard(
    val step: VideoStep, val tone: VideoTone, val title: String, val line: String,
    val button: String? = null, val buttonName: String? = null, val act: VideoAct? = null, val percent: String? = null, val again: Boolean = false,
    val extracted: Float = 0f, val toPhone: Float = 0f, val extractedLabel: String = "Extracted", val phoneLabel: String = "To this phone",
    val short: String,
)

private fun pct(f: Double) = "${(f.coerceIn(0.0, 1.0) * 100).toInt()}%"

private fun lengthWords(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

/** The words for how the clip's sound changed: "0:25 was cut from the sound". */
internal fun changeWords(shrankMs: Long, grewMs: Long): String =
    listOfNotNull(if (shrankMs > 0) lengthWords(shrankMs) + " was cut from the sound" else null,
        if (grewMs > 0) lengthWords(grewMs) + " was added to the sound" else null).joinToString(" · ").ifBlank { "The sound was edited" }

/**
 * The one state of a clip's video, the first that fits: downloading; the sound changed; failed or missing; extracting;
 * waiting on the PC (or after the service); comes to this phone by itself; ready on the PC; on this phone; none yet.
 * Null: no card (the clip isn't in an OBS recording the PC can cut, and no video is on the phone). The conditions are
 * the ones the clip page had before as separate rows.
 */
internal fun videoCard(f: VideoFacts): VideoCard? {
    if (!f.canExtract && !f.onPhone && !f.downloading) return null
    val failed = f.job == "failed" || f.job == "missing"
    val running = f.job == "cutting" || f.job == "checking"
    val pending = f.job != null && f.job != "done" && f.job != "cancelled" && !failed && !running
    val hasVideo = f.onPhone || f.job == "done"
    // "Extract video again": offered (as before) once a video exists, the clip changed, and nothing is running on the PC
    val again = f.canExtract && hasVideo && (f.soundChanged || f.jobOutdated) && !failed && !running && !pending
    val quality = when (f.quality) { "720" -> "720p"; "1080" -> "1080p"; else -> "Original" }
    return when {
        f.downloading -> VideoCard(VideoStep.DOWNLOADING, VideoTone.BLUE, "Downloading to this phone", f.downloadWords.ifBlank { "Coming from the PC" },
            percent = f.downloadFraction?.let { pct(it.toDouble()) }, extracted = 1f, toPhone = (f.downloadFraction ?: 0f).coerceIn(0f, 1f),
            short = "Downloading" + (f.downloadFraction?.let { " " + pct(it.toDouble()) } ?: ""))
        f.onPhone && f.soundChanged -> VideoCard(VideoStep.CHANGED, VideoTone.AMBER, "Doesn't match the sound", changeWords(f.shrankMs, f.grewMs),
            button = "Update", buttonName = "Update the video", act = VideoAct.UPDATE, again = again, extracted = 1f, toPhone = 1f,
            phoneLabel = "On this phone", short = "Sound changed")
        f.canExtract && failed -> VideoCard(VideoStep.FAILED, VideoTone.RED, "The video didn't work",
            if (f.job == "missing") "The PC can't find this recording. Check it's in OBS's recordings folder." else f.error.ifBlank { "The video didn't work on the PC" },
            button = if (f.controller) "Extract again" else "Ask again", buttonName = if (f.controller) "Extract video again" else "Ask the booth for the video",
            act = if (f.controller) VideoAct.EXTRACT_AGAIN else VideoAct.ASK, extracted = 1f, extractedLabel = "Extracting", short = "Didn't work")
        f.canExtract && running -> VideoCard(VideoStep.EXTRACTING, VideoTone.BLUE, "Extracting the video", "The PC is cutting it from the recording",
            percent = pct(f.progress), extracted = f.progress.toFloat().coerceIn(0f, 1f), extractedLabel = "Extracting", short = "Extracting " + pct(f.progress))
        f.canExtract && pending -> VideoCard(VideoStep.WAITING, VideoTone.PLAIN, if (f.after) "Extracts after the service" else "Waiting on the PC",
            when { f.wanted && !f.onPhone -> "Comes to this phone when it's ready"; f.after -> "Starts when OBS stops recording and streaming"; else -> "The PC starts it as soon as it can" },
            button = "Change", buttonName = if (f.controller) "Extract video using clip" else "Ask the booth for the video",
            act = VideoAct.CHANGE, extractedLabel = "Extracting", short = if (f.after) "After the service" else "Waiting on the PC")
        f.canExtract && f.wanted && !f.onPhone && f.job != "done" -> VideoCard(VideoStep.COMING, VideoTone.PLAIN, "Comes to this phone when it's ready",
            "You don't need to do anything", short = "Comes when it's ready")
        f.canExtract && !f.onPhone && f.job == "done" -> VideoCard(VideoStep.READY, VideoTone.OK, "Ready on the PC",
            when { !f.controller -> "Only the controller can bring it to a phone"; f.jobOutdated -> "The sound changed since the video was made"; else -> "Download extracted video to this phone" },
            button = if (f.controller) "Download" else null, buttonName = if (f.controller) "Download extracted video to this phone" else null,
            act = if (f.controller) VideoAct.DOWNLOAD else null, again = again, extracted = 1f, short = "Ready on the PC")
        f.onPhone -> VideoCard(VideoStep.ON_PHONE, VideoTone.OK, "Video on this phone",
            listOfNotNull(quality, if (f.bytes > 0) mbText(f.bytes) else null, if (f.edited) "edited" else null).joinToString(" · "),
            again = again, extracted = 1f, toPhone = 1f, phoneLabel = "On this phone", short = "Video on this phone")
        else -> if (f.controller) VideoCard(VideoStep.NONE, VideoTone.PLAIN, "No video yet", "The PC cuts it from the OBS recording",
            button = "Extract video", buttonName = "Extract video using clip", act = VideoAct.EXTRACT, short = "No video yet")
        else VideoCard(VideoStep.NONE, VideoTone.PLAIN, "No video yet", "Only the booth can extract it",
            button = "Ask the booth", buttonName = "Ask the booth for the video", act = VideoAct.ASK, short = "No video yet")
    }
}

/** A pill of clip numbers over the session's sound: [label] ("3" or "3–4"), its middle [x], and the clips in it (their indexes, in order). */
internal data class NumberPill(val label: String, val x: Float, val clips: List<Int>)

/**
 * The clips' numbers over the session's sound: [marks] are each clip's number and the middle of its stretch (any unit),
 * in list order. Numbers whose places are closer than [minGap] to the one before share a pill, "3–4" (or "3, 5" when they
 * don't follow on). The pill sits halfway between its first and last place.
 */
internal fun mergeNumbers(marks: List<Pair<Int, Float>>, minGap: Float): List<NumberPill> {
    val order = marks.indices.sortedBy { marks[it].second }
    val groups = ArrayList<MutableList<Int>>()
    for (i in order) {
        val g = groups.lastOrNull()
        if (g != null && marks[i].second - marks[g.last()].second < minGap) g += i else groups += mutableListOf(i)
    }
    return groups.map { g ->
        val ns = g.map { marks[it].first }
        val label = when {
            ns.size == 1 -> "${ns[0]}"
            ns.sorted().zipWithNext().all { (a, b) -> b == a + 1 } -> "${ns.min()}–${ns.max()}"
            else -> ns.joinToString(", ")
        }
        NumberPill(label, (marks[g.first()].second + marks[g.last()].second) / 2f, g)
    }
}

/**
 * The session's sound across OBS recording [file] (one value 0..1 per 100 ms of the file), from the loudness envelopes the
 * phone kept: each session's [envelopes] (in its own time, 100 ms a value) through its OBS spans ([spans]: session from, to,
 * file start, for this file). Null when none of it is known: then the page draws a quiet flat line, never made-up bars.
 */
internal fun fileEnvelope(lengthMs: Long, sessions: List<Pair<List<Float>, List<Triple<Long, Long, Long>>>>): FloatArray? {
    val n = (lengthMs / 100).toInt().coerceAtLeast(0)
    if (n == 0) return null
    val out = FloatArray(n)
    var any = false
    for ((env, spans) in sessions) for ((from, to, fileStart) in spans) {
        // only the part of the span inside the file and inside what the envelope holds (an old entry's span runs on for ever)
        var s = maxOf(from, from - fileStart)
        val end = minOf(to, from + n * 100L - fileStart, env.size * 100L)
        while (s < end) {
            val v = env.getOrNull((s / 100).toInt()) ?: 0f; val j = ((fileStart + s - from) / 100).toInt()
            if (j in 0 until n && v > 0f) { out[j] = maxOf(out[j], v); any = true }
            s += 100
        }
    }
    return if (any) out else null
}

/** [values] in [bars] buckets, each the loudest it holds. */
internal fun bucketPeaks(values: FloatArray, bars: Int): FloatArray {
    if (bars <= 0 || values.isEmpty()) return FloatArray(0)
    return FloatArray(bars) { k ->
        val a = (k.toLong() * values.size / bars).toInt(); val b = maxOf(a + 1, ((k + 1).toLong() * values.size / bars).toInt())
        var p = 0f; for (i in a until minOf(b, values.size)) p = maxOf(p, values[i]); p
    }
}

/**
 * A clip row's one status line and its colour: the video's state. A [choppy] clip (its sound has gaps that can be repaired)
 * says so in place of "No video yet" or where nothing else is worth more. Where a clip is (no OBS recording) its card says.
 */
internal fun rowStatus(card: VideoCard?, choppy: Boolean = false): Pair<String, VideoTone>? = when {
    choppy && (card == null || card.step == VideoStep.NONE) -> "Choppy sound" to VideoTone.AMBER
    card != null -> card.short to when (card.step) {
        VideoStep.NONE, VideoStep.WAITING, VideoStep.COMING -> VideoTone.PLAIN
        else -> card.tone
    }
    else -> null
}

/** One clip in the list: its entry and the clip, its OBS recording ([file], null for a clip no OBS recording holds) and its part in it, its number, who made it. */
internal data class ListClip(val r: Recording, val c: Clip, val file: String?, val inFile: Clip?, val n: Int, val by: String) {
    /** "entry|clip id", the way the app names one clip everywhere */
    val id: String get() = "${r.file}|${c.id}"
    /** "obs file|clip id", the key of its video on this phone */
    val videoKey: String? get() = file?.let { "$it|${c.id}" }
}

/** A session of the list: an OBS recording [obs] with its clips, or a session the phone kept with only its sound ([kept]). */
internal data class ListSession(val id: String, val at: Long, val title: String, val obs: ObsRecording?, val kept: Recording?, val clips: List<ListClip>) {
    val live: Boolean get() = obs?.live == true
    val lengthMs: Long get() = obs?.durationMs ?: kept?.let { k -> k.durationMs.takeIf { it > 0 } ?: (k.segments.maxOfOrNull { it.endMs } ?: 0L) } ?: 0L
}

/**
 * A session the phone kept with no OBS recording: its own sound (with its clips under it, if it has any), or, with neither
 * sound nor clips, an empty one. Only those without clips go on the auto-delete day ([ClipStore.pruneOldAudio]). An entry
 * with clips but no sound at all isn't one: its clips stay loose rows.
 */
internal fun isKeptSession(r: Recording) = r.session && !r.live && r.obs.isEmpty() && (r.segments.isNotEmpty() || r.clips.isEmpty())

/** The number the next clip made from [name]'s sound gets, as [dev.sharptalons.obsdirector.core.Director.nextClip] counts them. */
internal fun nextClipNumber(all: List<Recording>, name: String): Int {
    val same = all.flatMap { it.clips }.filter { it.name == name }
    return maxOf(same.size, same.maxOfOrNull { it.number } ?: 0) + 1
}

/** What sharing several clips says when some (or all) had no sound to share; null when every one went. */
internal fun shareWords(shared: Int, asked: Int): String? = when {
    shared == asked -> null
    shared == 0 -> if (asked == 1) "This clip has no sound on this phone" else "None of these clips has sound on this phone"
    else -> "$shared of $asked clips shared. " + (if (asked - shared == 1) "1 has" else "${asked - shared} have") + " no sound on this phone"
}

/** An OBS recording's sound was asked for and still on its way ([state] of its sync): Undo of Remove from list asks again. */
internal fun soundAsked(state: String?) = state == "wanted" || state == "waiting_pc" || state == "fetching" || state == "verifying"

/** A clip as the booth list knows it: its number and who made it ("" when not known). */
internal data class OnList(val n: Int, val by: String)

/**
 * The list's sessions and the clips no OBS recording holds: each OBS recording in [obs] with its clips from every entry in
 * [all] (in the recording's order, numbered as on the booth list ([booth], by OBS file and clip id) or else by their place),
 * then the kept sessions. [me] names this phone's own clips.
 */
internal fun listSessions(all: List<Recording>, obs: List<ObsRecording>, booth: Map<String, Map<String, OnList>>, me: String,
                          now: Long = System.currentTimeMillis()): Pair<List<ListSession>, List<ListClip>> {
    val inObs = HashSet<String>()
    val sessions = obs.map { o ->
        val its = all.flatMap { r -> r.forObsFile(o.file).clips.mapNotNull { fc -> r.clips.firstOrNull { it.id == fc.id }?.let { Triple(r, it, fc) } } }
            .sortedBy { it.third.startMs }
            .mapIndexed { i, (r, c, fc) ->
                inObs += "${r.file}|${c.id}"
                val on = booth[o.file]?.get(c.id)
                ListClip(r, c, o.file, fc, on?.n ?: (i + 1), on?.by?.ifBlank { null } ?: me)
            }
        ListSession(o.file, o.startedAt, sessionWords(o.startedAt, now = now), o, null, its)
    } + all.filter { isKeptSession(it) }.map { r ->
        // a kept session's clips, numbered as they were made, in its own time
        val its = r.clips.sortedBy { it.startMs }.mapIndexed { i, c -> ListClip(r, c, null, c, c.number.takeIf { it > 0 } ?: (i + 1), me) }
        its.forEach { inObs += it.id }
        ListSession(r.file, r.startedAt, sessionWords(r.startedAt, now = now), null, r, its)
    }
    val loose = all.flatMap { r -> r.clips.filter { "${r.file}|${it.id}" !in inObs }.map { c -> ListClip(r, c, null, null, c.number, me) } }
    return sessions to loose
}

/**
 * When clip [c]'s card says its session began: the start of the OBS recording in [obs] that holds it (not the entry's own,
 * which may be later or on the next day), a kept session's start, or for a clip in neither, when it was made.
 */
internal fun cardStart(r: Recording, c: Clip, obs: List<ObsRecording>): Long =
    obs.firstOrNull { o -> r.forObsFile(o.file).clips.any { it.id == c.id } }?.startedAt ?: if (isKeptSession(r)) r.startedAt else c.createdAt

/** What a search or the chips ask for: words, Starred, Has a video, Has a note, one tag. [on] when anything but All is chosen. */
internal data class ListFilter(val query: String = "", val starred: Boolean = false, val video: Boolean = false, val note: Boolean = false, val tag: String? = null) {
    val on: Boolean get() = query.isNotBlank() || starred || video || note || tag != null
}

/** Whether [c] matches what was typed: its note, name, tags, number ("clip 4") or the time it was cut ("10:32"). */
internal fun clipMatches(r: Recording, c: Clip, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    return listOf(c.note, c.name, c.fullName() ?: "", c.tags.joinToString(" ") { tagLabel(it) }, clipTitle(r, c),
        if (c.number > 0) "clip ${c.number}" else "", clockAt(r, c.startMs)).any { it.lowercase().contains(q) }
}

/** Whether clip [x] passes [f]; [hasVideo] says whether its video is on this phone. */
internal fun passes(x: ListClip, f: ListFilter, hasVideo: Boolean): Boolean =
    (!f.starred || x.c.favourite) && (!f.video || hasVideo) && (!f.note || x.c.note.isNotBlank()) &&
        (f.tag == null || hasTag(x.c.tags, f.tag)) && clipMatches(x.r, x.c, f.query)

/** Where [text] holds [query] (any capitals): the stretches to light up. */
internal fun litRanges(text: String, query: String): List<IntRange> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val out = ArrayList<IntRange>()
    var at = text.indexOf(q, ignoreCase = true)
    while (at >= 0) { out += at until at + q.length; at = text.indexOf(q, at + q.length, ignoreCase = true) }
    return out
}

/** "1:42:10 · 4 clips · 2 videos"; "1:23:40 so far · 4 clips" while OBS records; "0:52:10 · no clips". */
internal fun sessionFacts(lengthMs: Long, live: Boolean, clips: Int, videos: Int): String =
    listOfNotNull(lengthWords(lengthMs, live), if (clips == 0) "no clips" else clipsWords(clips), videosWords(videos)).joinToString(" · ")

/** A search's card: "1:20:00 · 1 of 3 clips · 1 video", the videos counted among the clips shown. */
internal fun matchFacts(lengthMs: Long, live: Boolean, shown: Int, of: Int, videos: Int): String =
    listOfNotNull(lengthWords(lengthMs, live), "$shown of ${clipsWords(of)}", videosWords(videos)).joinToString(" · ")

private fun lengthWords(ms: Long, live: Boolean) = clipLength(ms) + if (live) " so far" else ""
private fun clipsWords(n: Int) = if (n == 1) "1 clip" else "$n clips"
private fun videosWords(n: Int) = when (n) { 0 -> null; 1 -> "1 video"; else -> "$n videos" }

/** One line of the Recordings list, in order; [key] stays the same while the list changes, so the list keeps its place. */
internal sealed class Line(val key: String) {
    /** a month's heading ("December 2026"), before the first card of that month; [month] ("2026-12") its key */
    class Month(val label: String, month: String) : Line("month-$month")
    /** a session card's header: its day and time, facts and ⋮; it sticks under the search while its open rows scroll */
    class Head(val s: ListSession, val open: Boolean) : Line("head-${s.id}")
    /** the header of a card of clips no OBS recording holds, made on one day ([at], the newest of them) */
    class Loose(val at: Long, val clips: List<ListClip>, id: String) : Line("loose-$id")
    /** a search's card: the session [s] (or, null, clips no OBS recording holds) made at [at], holding [shown] of its [of] clips, [videos] of them with a video here */
    class Match(val s: ListSession?, val at: Long, val shown: Int, val of: Int, val videos: Int, id: String) : Line("match-$id")
    /** a folded session's sound */
    class Strip(val s: ListSession) : Line("strip-${s.id}")
    /** an open session's Play and sound with the clips' numbers */
    class Sound(val s: ListSession) : Line("sound-${s.id}")
    /** an open session's clip list line */
    class SendLine(val s: ListSession) : Line("send-${s.id}")
    /** a clip in its card ([s] its session, null in a card of loose clips); [last] the card's last clip (no hairline under it); [rail] in an open session */
    class Row(val x: ListClip, val s: ListSession?, val last: Boolean = false, val rail: Boolean = false) : Line("clip-" + (s?.id ?: "") + "|" + x.id)
    /** an open session without clips: what to do (and, for a kept session, Make a clip from the sound) */
    class NoClips(val s: ListSession) : Line("none-${s.id}")
    class OnlyController(val s: ListSession) : Line("only-${s.id}")
    /** the foot of a card: its round bottom corners and the gap to the next card */
    class Foot(id: String) : Line("foot-$id")
    /** where an open session ends: its header stops sticking here */
    class End(val s: ListSession) : Line("end-${s.id}")
    class Count(val shown: Int, val total: Int) : Line("count")
}

/**
 * The whole list, newest first, as cards under a heading for each month ([month] names one, [monthOf] its key). Without a filter:
 * each session one card (open or folded, as [open] says), and the clips no OBS recording holds, each run of them made on one day
 * sharing a card, in their place by time. With one: the same cards holding only the clips that pass, then how many.
 * [hasVideo] says whether a clip's video is on this phone; [controller]: this phone may get videos from the PC.
 */
internal fun listLines(sessions: List<ListSession>, loose: List<ListClip>, open: (String) -> Boolean, filter: ListFilter, hasVideo: (ListClip) -> Boolean,
                       controller: Boolean, month: (Long) -> String = ::monthWords, monthOf: (Long) -> String = ::monthKey, date: (Long) -> String = ::dateKey): List<Line> {
    val out = ArrayList<Line>()
    var lastMonth: String? = null
    fun monthFor(at: Long) { val m = monthOf(at); if (m != lastMonth) { out += Line.Month(month(at), m); lastMonth = m } }
    fun rows(xs: List<ListClip>, s: ListSession?, rail: Boolean) = xs.forEachIndexed { i, x -> out += Line.Row(x, s, last = i == xs.lastIndex, rail = rail) }
    if (filter.on) {
        val all = sessions.flatMap { s -> s.clips.map { it to s } } + loose.map { it to null }
        val shown = all.filter { (x, _) -> passes(x, filter, hasVideo(x)) }
        // a session's matches in its card; the loose ones in a card of their day
        shown.groupBy { (x, s) -> s?.id ?: ("loose " + date(x.c.createdAt)) }
            .map { (id, list) -> Triple(id, list.first().second, list) }
            .sortedByDescending { (_, s, list) -> s?.at ?: list.maxOf { it.first.c.createdAt } }.forEach { (id, s, list) ->
                val at = s?.at ?: list.maxOf { it.first.c.createdAt }
                monthFor(at)
                val of = s?.clips?.size ?: loose.count { date(it.c.createdAt) == date(at) }
                out += Line.Match(s, at, list.size, of, list.count { hasVideo(it.first) }, id)
                rows(list.sortedBy { (x, _) -> x.inFile?.startMs ?: x.c.createdAt }.map { it.first }, s, rail = false)
                out += Line.Foot("match-$id")
            }
        out += Line.Count(shown.size, all.size)
        return out
    }
    val entries: List<Pair<Long, Any>> = (sessions.map { it.at to it } + loose.map { it.c.createdAt to it }).sortedByDescending { it.first }
    var i = 0
    while (i < entries.size) {
        val (at, e) = entries[i]
        monthFor(at)
        if (e is ListClip) {
            // the loose clips next to each other made on one day: one card
            val day = date(at)
            var j = i
            while (j < entries.size && entries[j].second is ListClip && date(entries[j].first) == day) j++
            val run = entries.subList(i, j).map { it.second as ListClip }
            val id = day + "|" + run.first().id
            out += Line.Loose(at, run, id)
            rows(run, null, rail = false)
            out += Line.Foot("loose-$id")
            i = j
            continue
        }
        val s = e as ListSession
        val o = open(s.id)
        out += Line.Head(s, o)
        if (!o) out += Line.Strip(s)
        else {
            out += Line.Sound(s)
            if (s.obs != null && s.clips.isNotEmpty()) out += Line.SendLine(s)
            if (s.clips.isEmpty()) out += Line.NoClips(s)
            rows(s.clips, s, rail = true)
            if (!controller && s.obs != null && s.clips.isNotEmpty()) out += Line.OnlyController(s)
        }
        out += Line.Foot(s.id)
        out += Line.End(s)
        i++
    }
    return out
}

/** "1 clip · not in an OBS recording": a card of clips no OBS recording holds; a search's says "1 of 2 clips · …". */
internal fun looseFacts(clips: Int, of: Int = clips): String =
    (if (of == clips) clipsWords(clips) else "$clips of ${clipsWords(of)}") + " · not in an OBS recording"

/** A date tile's words: the day's number and the month in three capitals ("20" to "DEC"). */
internal fun tileWords(at: Long, locale: java.util.Locale = java.util.Locale.getDefault()): Pair<String, String> =
    java.text.SimpleDateFormat("d", locale).format(java.util.Date(at)) to
        java.text.SimpleDateFormat("MMM", locale).format(java.util.Date(at)).uppercase(locale).take(3)

/** The month a card is in: "December 2026". */
internal fun monthWords(at: Long, locale: java.util.Locale = java.util.Locale.getDefault()): String =
    java.text.SimpleDateFormat("LLLL yyyy", locale).format(java.util.Date(at))

/** A month as a key: "2026-12". */
internal fun monthKey(at: Long): String = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(java.util.Date(at))

/** "Today", "Yesterday", or null for any other day: the one place that decides it. */
internal fun nearDay(at: Long, now: Long = System.currentTimeMillis()): String? {
    val day = java.util.Calendar.getInstance().apply { timeInMillis = now }
    if (dateKey(at) == dateKey(now)) return "Today"
    day.add(java.util.Calendar.DAY_OF_YEAR, -1)
    return if (dateKey(at) == dateKey(day.timeInMillis)) "Yesterday" else null
}

private fun yearOf(at: Long) = java.util.Calendar.getInstance().apply { timeInMillis = at }.get(java.util.Calendar.YEAR)

/**
 * A session's day in words, with its time: "Today, 09:30", "Yesterday, 19:00", "Sunday, 10:00" (the date tile beside it has
 * the day and month); another year's adds it: "Sunday, 10:00 · 2025". Without [time]: "Today", "Sunday" (a card of loose clips).
 */
internal fun sessionWords(at: Long, time: Boolean = true, now: Long = System.currentTimeMillis(), locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val day = nearDay(at, now) ?: java.text.SimpleDateFormat("EEEE", locale).format(java.util.Date(at))
    val words = if (time) day + ", " + java.text.SimpleDateFormat("HH:mm", locale).format(java.util.Date(at)) else day
    return if (yearOf(at) != yearOf(now)) words + " · " + yearOf(at) else words
}

/** A session named with its date, where there is no date tile beside it (Clip info, the player): "Sunday 13 Dec, 10:00"; another year's "… 2025, 10:00". */
internal fun sessionDateWords(at: Long, now: Long = System.currentTimeMillis(), locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val thisYear = yearOf(at) == yearOf(now)
    return java.text.SimpleDateFormat(if (thisYear) "EEEE d MMM, HH:mm" else "EEEE d MMM yyyy, HH:mm", locale).format(java.util.Date(at))
}

/** The hue a card's day is drawn in: Sunday blue, Saturday teal, Monday to Friday violet (green, amber and red stay for states). */
internal enum class DayHue { SUNDAY, SATURDAY, WEEKDAY }

internal fun dayHue(at: Long): DayHue = when (java.util.Calendar.getInstance().apply { timeInMillis = at }.get(java.util.Calendar.DAY_OF_WEEK)) {
    java.util.Calendar.SUNDAY -> DayHue.SUNDAY
    java.util.Calendar.SATURDAY -> DayHue.SATURDAY
    else -> DayHue.WEEKDAY
}

/** The clip list's one line: its words, its text key ([key] shown, [keyName] for TalkBack), [locked] with the reason, [sent] once all are on the PC. */
internal data class SendState(val words: String, val key: String, val keyName: String, val locked: Boolean, val sent: Boolean)

/**
 * Every state the clip list's button had: not connected, nobody chosen as controller, a listener not allowed (locked, with the
 * reason); sent with nothing new (Send again); new clips since it was sent; not sent yet (the controller's or a listener's
 * words). [sentAt] is when it was sent ("11:27") with [sentClips] and the ids then; null when never.
 */
internal fun sendState(ids: List<String>, connected: Boolean, controller: Boolean, hasController: Boolean, canSend: Boolean,
                       sentAt: String?, sentClips: Int, sentIds: List<String>, myName: String): SendState {
    val fresh = ids.count { sentAt == null || it !in sentIds }
    val reason = when {
        !connected -> "Connect to the PC to send the clip list."
        controller -> null
        !hasController -> "Nobody can send clip lists until the booth chooses a controller."
        !canSend -> "The booth hasn't let this phone send clip lists. You still hear the service and keep your own clips."
        else -> null
    }
    val full = if (controller) "Send clip list to the PC" else "Send my clip list to the booth"
    val short = if (controller) "Send to the PC" else "Send to the booth"
    return when {
        reason != null -> SendState(reason, short, full, locked = true, sent = false)
        sentAt != null && fresh == 0 -> SendState((if (controller) "On the PC" else "On the booth, under your name") + ". Sent at $sentAt with " +
            (if (sentClips == 1) "its 1 clip" else if (controller) "all $sentClips clips" else "$sentClips clips"), "Send again", "Send the clip list again", locked = false, sent = true)
        sentAt != null -> SendState(if (fresh == 1) "1 new clip since you sent it at $sentAt" else "$fresh new clips since you sent it at $sentAt", short, full, locked = false, sent = false)
        controller -> SendState("Not sent yet. It goes beside the recording on the PC", short, full, locked = false, sent = false)
        else -> SendState("The booth sees it under your name" + (myName.ifBlank { null }?.let { ", $it" } ?: ""), short, full, locked = false, sent = false)
    }
}

/** The selected clips' star: all starred already takes it off them all, else stars them all. */
internal fun starAll(selected: List<Clip>): Boolean = !selected.all { it.favourite }

/** A tag over the selected clips: on all of them (true), on some (null), on none (false). */
internal fun tagOn(selected: List<Clip>, tag: String): Boolean? {
    val n = selected.count { hasTag(it.tags, tag) }
    return when (n) { 0 -> false; selected.size -> true; else -> null }
}

/** A day as a key: "2026-12-20". */
internal fun dateKey(at: Long): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(at))
