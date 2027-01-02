package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.ClipLists
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.PcApp
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.VideoJob
import dev.sharptalons.obsdirector.core.VideoQueue

/*
 * The thinking behind Clip info and the Recordings list, kept free of Compose so it can be tested on its own:
 * which one state a clip's video is in (the video card, and the one status line of a clip row), which clip
 * numbers over a session's sound share a pill, the session's sound across an OBS recording, and the list
 * itself: sessions by day with their clips, what a search or a chip leaves, and the clip list's one line.
 */

/** The video card's states, in the order they are tried: the first that fits is shown. */
internal enum class VideoStep { DOWNLOADING, UPDATING, CHANGED, FAILED, EXTRACTING, WAITING, COMING, READY, ON_PHONE, NONE }

/** The colour of a state: what it says about the video. */
internal enum class VideoTone { OK, AMBER, RED, BLUE, PLAIN }

/** What the button of the card does; [VideoCard.buttonName] is its whole name for TalkBack. */
internal enum class VideoAct { EXTRACT, ASK, DOWNLOAD, UPDATE, EXTRACT_AGAIN, QUEUE, WHEN_READY, TRY_ROOM }

/**
 * Where a video waiting on the PC stands: the pill's [words] ("In the queue · next"), how many go [ahead] of it, whether it is
 * [paused], waits for the stream to end ([stream]), or the PC app isn't running ([off]).
 */
internal data class QueuePlace(val words: String, val ahead: Int = 0, val paused: Boolean = false, val off: Boolean = false, val space: Boolean = false, val stream: Boolean = false)

/** [job]'s place among [jobs], while it waits; null for a job that doesn't. */
internal fun queuePlace(job: VideoJob?, jobs: List<VideoJob>, app: PcApp?): QueuePlace? {
    if (job == null || job.state != "waiting" && job.state != "paused") return null
    val stream = job.state == "waiting" && app?.waitsForStream == true
    val paused = job.state == "paused" || app?.paused == true && !stream
    return QueuePlace(VideoQueue.words(job, jobs, app), VideoQueue.ahead(job, jobs), paused, app?.running == false, VideoQueue.noSpace(job), stream)
}

/** Why everything waits while OBS streams, on a waiting video's page and above the queue. */
internal const val STREAM_FULL = "OBS is streaming, so the PC waits. It carries on by itself when the stream ends."

/** The waiting video's one line on Clip info. */
private fun queueLine(q: QueuePlace): String = when {
    q.stream -> STREAM_FULL
    q.space -> "Waiting for space on the PC. It starts by itself once there is room."
    q.off -> "The PC app isn't running. It starts it once it is."
    q.paused -> "Paused on the PC."
    q.ahead == 0 -> "The PC starts it as soon as it can."
    q.ahead == 1 -> "1 video is ahead of it."
    else -> "${q.ahead} videos are ahead of it."
}

/** Everything known about a clip's video, as plain facts (see [videoCard]). */
internal data class VideoFacts(
    /** the clip is in an OBS recording the PC can cut it from (a PC with booth lists): else there is no card unless the phone has a video */
    val canExtract: Boolean,
    /** the PC's word for why it failed, and whether asking again would give that same failure ([sameFailureAgain]) */
    val noRetry: Boolean = false,
    /** the finished video's "warning" from the PC, its short words, and, before there is one, what of the clip wasn't recorded */
    val warning: String = "",
    val missing: String? = null,
    val notRecorded: String? = null,
    /** ms of the clip a finished video lacks because it was never recorded ([unrecordedInVideo]) */
    val unrecorded: Long = 0,
    /** some of what it lacks was recorded, in another recording */
    val elsewhere: Boolean = false,
    val controller: Boolean,
    /** the video on this phone: its picture's size in words ("480p"), its bytes, and whether Clip Studio added to it */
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
    val error: String = "",
    val detail: String = "",
    /** the clip changed since the PC's video was made (its booth list signature differs) */
    val jobOutdated: Boolean = false,
    /** asked to come to this phone by itself once it's ready */
    val wanted: Boolean = false,
    /** while it waits on the PC: where it stands */
    val queue: QueuePlace? = null,
    /** when [wanted]: the size chosen ("720p") */
    val wantedSize: String = "",
    /** why the PC couldn't make it, in its own words for it, and where the clip begins in the recording */
    val errorCode: String = "",
    val startMs: Long = 0,
    /** a listener's request for it waits for the controller */
    val asked: Boolean = false,
    /** when [wanted]: the clip's start, end or cut-outs changed since, so that video won't come */
    val changedSince: Boolean = false,
    /** when [wanted] and it's ready: the bytes it needs, while this phone has no room for it */
    val noRoom: Long = 0,
    /** a new video is on its way to take the phone's video's place */
    val updating: Boolean = false,
    /** the connection to the PC is away */
    val away: Boolean = false,
    /** connected, but not the controller: it can't ask for a new video */
    val listener: Boolean = false,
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
    /** a second, quiet action under the main one */
    val second: String? = null, val secondName: String? = null, val secondAct: VideoAct? = null,
    /** the size it will download in once ready ("Downloads when ready · 720p") */
    val note: String? = null,
    /** what the PC said, word for word, behind Details */
    val details: String? = null,
    /** [button] is a quiet text key, not a filled one */
    val quiet: Boolean = false,
    /** in amber under the words: what the video lacks, or will lack */
    val warn: String? = null,
    /** "0:45 missing", for a clip's row */
    val missing: String? = null,
)

/** Why a video didn't work: the one plain sentence to show, and the PC's own words when they say something else. */
internal data class Failure(val line: String, val details: String?)

private val technical = Regex("(?i)ffmpeg|ffprobe|matroska|webm|moov|codec|invalid data|duplicate element|0x[0-9a-f]{4,}|@ [0-9a-f]{6,}|\\[[^\\]]*@|(?<![a-z])[a-z]:[\\\\/]|\\\\|(^|[\\s\"'(:=])/[^\\s/]|[\\\\/][^\\s\\\\/]*\\.(mkv|mp4|mov|m4v|webm|flv|ts|avi)\\b")

/** Whether the PC's words can be shown as they are: one short line with none of its tools' wording, addresses or paths. */
internal fun plainWords(error: String, limit: Int = 160): Boolean = error.isNotBlank() && error.length <= limit && '\n' !in error && !technical.containsMatchIn(error)

/** A video's file name on its own, with no folder: a person knows their recording by it, so it isn't a tool's wording. */
private val fileName = Regex("(?i)(?<![\\\\/])\\b[\\w()-]+\\.(mkv|mp4|mov|m4v|webm|flv|ts|avi)\\b")

private val folders = Regex("(?i)(?:(?<![a-z])[a-z]:[\\\\/]|\\\\+|(?<![\\w.)])/(?=\\S))(?:[^\\\\/:*?\"'<>|\\n]*[\\\\/]+)*" +
    "|(?:[^\\s\\\\/\"':]+[\\\\/])+(?=[^\\s\\\\/]+\\.(?:mkv|mp4|mov|m4v|webm|flv|ts|avi)\\b)")

/** [text] with each folder path cut down to its file name: folders don't belong on a phone's screen. */
internal fun noFolders(text: String): String = folders.replace(text, "")

/** The name the PC gives after "recording" or "recording file": it may have spaces and brackets, or be cut short with "…". */
private val recordingName = Regex("(?i)\\b(recording (?:file )?)[^\\\\/:\\n]*?(?:\\.(?:mkv|mp4|mov|m4v|webm|flv|ts|avi)\\b|…)")

/** [error] with the file names in it put aside: a person's name for a recording isn't a tool's wording. */
private fun withoutNames(error: String) = fileName.replace(recordingName.replace(error, "$1the file"), "the file")

/**
 * What to say of a failed video. [code] is the PC's word for why (an older PC sends none), [error] what it wrote; [startMs]
 * where the clip begins, for the advice to look there.
 */
internal fun failure(error: String, code: String, missing: Boolean, startMs: Long): Failure {
    val at = BoothClock.hms(startMs)
    val look = "check the recording plays at $at on the PC."
    val again = "Try Extract again. If it fails again, $look"
    // a PC that says why in a word of its own also writes one plain sentence: that is the best there is
    // (it may run longer than the 160 an older PC's words are trusted to)
    val line = if (code.isNotEmpty() && plainWords(withoutNames(error), limit = 400)) error else when {
        missing || code == "recording_missing" -> "The PC can't find this recording. Check it's in OBS's recordings folder."
        code == "disk_full" -> "The PC is out of space. Free some there, then try Extract again."
        code == "tools_missing" -> "The PC app is missing a part it needs. Install OBS Director again."
        code == "recording_unreadable" || code == "piece_damaged" -> "The PC couldn't read part of the recording. Check it plays at $at on the PC."
        code == "wrong_length" -> "The video came out the wrong length. $again"
        code == "no_sound" -> "The video came out with no sound. Check the recording's sound at $at on the PC."
        code == "save_failed" -> "The PC couldn't save the video. Check its videos folder, then try Extract again."
        plainWords(error) -> error
        else -> "The PC couldn't make this video. $again"
    }
    return Failure(line, error.takeIf { it.isNotBlank() && it != line }?.let(::noFolders))
}

private fun pct(f: Double) = "${(f.coerceIn(0.0, 1.0) * 100).toInt()}%"

private fun lengthWords(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

/** The words for how the clip's sound changed: "0:25 was cut from the sound". */
internal fun changeWords(shrankMs: Long, grewMs: Long): String =
    listOfNotNull(if (shrankMs > 0) lengthWords(shrankMs) + " was cut from the sound" else null,
        if (grewMs > 0) lengthWords(grewMs) + " was added to the sound" else null).joinToString(" · ").ifBlank { "The sound was edited" }

/**
 * The one state of a clip's video, the first that fits: downloading; the sound changed; failed or missing; extracting;
 * waiting on the PC; comes to this phone by itself; ready on the PC; on this phone; none yet.
 * Null: no card (the clip isn't in an OBS recording the PC can cut, and no video is on the phone). The conditions are
 * the ones the clip page had before as separate rows.
 */
/**
 * How much of clip [clipId] a finished video of recording [file] lacks because it was never recorded: the app asked only for
 * the recorded part, so the PC has nothing to warn about. [madeOf] says whether the video was cut as a given cut. 0 when it
 * was made of anything but that part as it is now (an older cut of the clip): better nothing than something wrong.
 */
internal fun unrecordedInVideo(recs: List<Recording>, file: String, clipId: String, spans: (Recording) -> List<ObsSpan>, madeOf: (String) -> Boolean): Long {
    val r = recs.firstOrNull { r -> r.clips.any { it.id == clipId } } ?: return 0
    val ms = notRecordedMs(r.clips.first { it.id == clipId }, spans(r).filter { it.file == file })
    if (ms == 0L) return 0
    // what is asked for: the clip's part in the file, or as it stands on the booth list, with the holes cut out
    val asked = listOfNotNull(r.copy(obs = spans(r)).forObsFile(file).clips.firstOrNull { it.id == clipId },
        ClipLists.of(recs, file).firstOrNull { it.id == clipId })
    return if (asked.any { madeOf(VideoQueue.cut(it)) }) ms else 0
}

private fun wholeSeconds(ms: Long) = clipLength((ms + 500) / 1000 * 1000)
internal fun unrecordedWords(ms: Long, elsewhere: Boolean = false): String? =
    if (ms > 0) wholeSeconds(ms) + " of this clip isn't in the video: it " + (if (elsewhere) "isn't in this recording." else "wasn't recorded.") else null
internal fun unrecordedShort(ms: Long): String? = if (ms > 0) wholeSeconds(ms) + " missing" else null

/**
 * Whether asking again for failed [job] would only fail the same way: nothing of the clip was captured, and [next], what a
 * new try would be cut from (the booth list's clip, else this phone's own), is still the cut that job was asked for. A clip
 * that isn't known can't be seen to have changed.
 */
internal fun sameFailureAgain(job: VideoJob?, next: Clip?): Boolean =
    job?.errorCode == "nothing_captured" && (next == null || VideoQueue.sameCut(job, VideoQueue.cut(next)))

internal fun videoCard(f: VideoFacts): VideoCard? {
    val card = videoState(f) ?: return null
    val done = f.job == "done"
    // there is a video to speak of: ready on the PC, or on this phone with no other being made. The PC's own warning wins
    if (done || f.onPhone && (f.job == null || f.job == "cancelled")) {
        val pc = f.warning.takeIf { done && it.isNotBlank() }
        return card.copy(warn = pc ?: unrecordedWords(f.unrecorded, f.elsewhere), missing = if (pc != null) f.missing else unrecordedShort(f.unrecorded))
    }
    return card.copy(warn = f.notRecorded?.takeIf { f.canExtract })
}

private fun videoState(f: VideoFacts): VideoCard? {
    if (!f.canExtract && !f.onPhone && !f.downloading) return null
    val failed = f.job == "failed" || f.job == "missing"
    val running = f.job == "cutting" || f.job == "checking"
    val pending = f.job != null && f.job != "done" && f.job != "cancelled" && !failed && !running
    val hasVideo = f.onPhone || f.job == "done"
    // "Extract video again": offered (as before) once a video exists, the clip changed, and nothing is running on the PC
    val again = f.canExtract && hasVideo && (f.soundChanged || f.jobOutdated) && !failed && !running && !pending
    val later = if (f.wanted && !f.onPhone) "Downloads when ready" + (if (f.wantedSize.isNotEmpty()) " · " + f.wantedSize else "") else null
    // the one key that asks for the download ahead of time, or changes its size
    val whenReady = if (!f.controller) null else if (later != null) "Change size" else "Download when ready"
    // once the size is chosen the key steps back: nothing filled is left to press
    val chosen = later != null
    val whenReadyName = if (later != null) "Change the size it downloads in when ready" else "Download when ready"
    val whenReadyAct = whenReady?.let { VideoAct.WHEN_READY }
    return when {
        f.downloading -> VideoCard(VideoStep.DOWNLOADING, VideoTone.BLUE, "Downloading to this phone", f.downloadWords.ifBlank { "Coming from the PC" },
            percent = f.downloadFraction?.let { pct(it.toDouble()) }, extracted = 1f, toPhone = (f.downloadFraction ?: 0f).coerceIn(0f, 1f),
            short = "Downloading" + (f.downloadFraction?.let { " " + pct(it.toDouble()) } ?: ""))
        f.onPhone && f.updating -> updatingCard(f)
        f.onPhone && f.soundChanged -> VideoCard(VideoStep.CHANGED, VideoTone.AMBER, "Doesn't match the sound",
            if (f.listener) "Only the controller can update it" else changeWords(f.shrankMs, f.grewMs),
            button = if (f.listener) null else "Update", buttonName = if (f.listener) null else "Update the video", act = if (f.listener) null else VideoAct.UPDATE,
            extracted = 1f, toPhone = 1f, phoneLabel = "On this phone", short = "Sound changed")
        f.canExtract && f.asked && !running && !pending && !f.onPhone -> VideoCard(VideoStep.WAITING, VideoTone.PLAIN, "Asked. Waiting for the controller",
            "The video is made once the controller says yes.", extractedLabel = "Extracting", short = "Asked")
        f.canExtract && f.wanted && f.changedSince && !f.onPhone -> VideoCard(VideoStep.CHANGED, VideoTone.AMBER, "You changed this clip after asking",
            "The video asked for has the old start and end, so it won't come by itself.",
            button = if (f.controller) "Extract again" else null, buttonName = if (f.controller) "Extract video again" else null,
            act = if (f.controller) VideoAct.EXTRACT_AGAIN else null, short = "Changed since asked")
        f.canExtract && failed -> failure(f.error, f.errorCode, f.job == "missing", f.startMs).let { why ->
            VideoCard(VideoStep.FAILED, VideoTone.RED, if (f.errorCode == "nothing_captured") "This clip has no video" else "The video didn't work", why.line,
                button = if (f.noRetry) null else if (f.controller) "Extract again" else "Ask again",
                buttonName = if (f.noRetry) null else if (f.controller) "Extract video again" else "Ask the booth for the video",
                act = if (f.noRetry) null else if (f.controller) VideoAct.EXTRACT_AGAIN else VideoAct.ASK, short = "Didn't work", details = noFolders(f.detail).ifBlank { why.details.orEmpty() }.ifBlank { null })
        }
        f.canExtract && running -> VideoCard(VideoStep.EXTRACTING, VideoTone.BLUE, "Extracting the video", "The PC is cutting it from the recording",
            button = whenReady, buttonName = whenReady?.let { whenReadyName }, act = whenReadyAct, note = later, quiet = chosen,
            percent = pct(f.progress), extracted = f.progress.toFloat().coerceIn(0f, 1f), extractedLabel = "Extracting", short = "Extracting " + pct(f.progress))
        f.canExtract && pending -> {
            val q = f.queue ?: QueuePlace("In the queue")
            VideoCard(VideoStep.WAITING, VideoTone.PLAIN, q.words, queueLine(q),
                button = whenReady ?: "Queue", buttonName = if (whenReady != null) whenReadyName else "Open the queue", act = whenReadyAct ?: VideoAct.QUEUE,
                quiet = chosen || whenReady == null, second = if (whenReady != null) "Queue" else null, secondName = if (whenReady != null) "Open the queue" else null,
                secondAct = if (whenReady != null) VideoAct.QUEUE else null, note = later, extractedLabel = "Extracting", short = q.words)
        }
        f.canExtract && f.wanted && !f.onPhone && f.job != "done" -> VideoCard(VideoStep.COMING, VideoTone.PLAIN, later.orEmpty(),
            "You don't need to do anything", button = whenReady, buttonName = whenReady?.let { whenReadyName }, act = whenReadyAct, quiet = true, short = "Downloads when ready")
        f.canExtract && !f.onPhone && f.job == "done" && f.noRoom > 0 -> VideoCard(VideoStep.READY, VideoTone.AMBER, "Ready on the PC",
            "Not enough room on this phone · needs " + mbText(f.noRoom), button = "Try again", buttonName = "Try again to download it", act = VideoAct.TRY_ROOM,
            second = "Choose a size", secondName = "Choose a size to download", secondAct = VideoAct.DOWNLOAD, extracted = 1f, short = "No room for it")
        f.canExtract && !f.onPhone && f.job == "done" -> VideoCard(VideoStep.READY, VideoTone.OK, "Ready on the PC",
            when { !f.controller -> "Only the controller can bring it to a phone"; f.jobOutdated -> "The sound changed since the video was made"; else -> "Download extracted video to this phone" },
            button = if (f.controller) "Download" else null, buttonName = if (f.controller) "Download extracted video to this phone" else null,
            act = if (f.controller) VideoAct.DOWNLOAD else null, again = again, extracted = 1f, short = "Ready on the PC")
        f.onPhone -> VideoCard(VideoStep.ON_PHONE, VideoTone.OK, "Video on this phone",
            listOfNotNull(f.quality.ifBlank { null }, if (f.bytes > 0) mbText(f.bytes) else null, if (f.edited) "edited" else null).joinToString(" · "),
            again = again, extracted = 1f, toPhone = 1f, phoneLabel = "On this phone", short = "Video on this phone")
        else -> if (f.controller) VideoCard(VideoStep.NONE, VideoTone.PLAIN, "No video yet", "The PC cuts it from the OBS recording",
            button = "Extract video", buttonName = "Extract video using clip", act = VideoAct.EXTRACT, short = "No video yet")
        else VideoCard(VideoStep.NONE, VideoTone.PLAIN, "No video yet", "Only the booth can extract it",
            button = "Ask the booth", buttonName = "Ask the booth for the video", act = VideoAct.ASK, short = "No video yet")
    }
}

/** The phone's video is being replaced: how far the new one is. The old one stays until it is here. */
private fun updatingCard(f: VideoFacts): VideoCard {
    val title = "Updating the video"
    // with the PC away, what was last heard of the job would look alive
    if (f.away && f.job in listOf(null, "waiting", "paused", "cutting", "checking"))
        return VideoCard(VideoStep.UPDATING, VideoTone.PLAIN, title, "Goes on when the PC is back", short = "Updating")
    return when (f.job) {
        "failed", "missing" -> failure(f.error, f.errorCode, f.job == "missing", f.startMs).let { why ->
            val key = !f.noRetry && !f.listener
            VideoCard(VideoStep.FAILED, VideoTone.RED, "Couldn't update the video", why.line, button = if (key) "Try again" else null,
                buttonName = if (key) "Try again to update the video" else null, act = if (key) VideoAct.UPDATE else null, short = "Didn't update",
                details = noFolders(f.detail).ifBlank { why.details.orEmpty() }.ifBlank { null })
        }
        "cutting", "checking" -> VideoCard(VideoStep.UPDATING, VideoTone.BLUE, title, "The PC is cutting it again", percent = pct(f.progress),
            extracted = f.progress.toFloat().coerceIn(0f, 1f), extractedLabel = "Extracting", short = "Updating " + pct(f.progress))
        "done" -> if (f.noRoom > 0) VideoCard(VideoStep.UPDATING, VideoTone.AMBER, title, "Not enough room on this phone · needs " + mbText(f.noRoom),
            button = "Try again", buttonName = "Try again to download it", act = VideoAct.TRY_ROOM, extracted = 1f, short = "No room for it")
        else VideoCard(VideoStep.UPDATING, VideoTone.BLUE, title, "The new video is ready on the PC", extracted = 1f, short = "Updating")
        else -> VideoCard(VideoStep.UPDATING, VideoTone.PLAIN, title, f.queue?.words ?: "In the queue", button = "Queue",
            buttonName = "Open the queue", act = VideoAct.QUEUE, quiet = true, extractedLabel = "Extracting", short = "Updating")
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

/**
 * A recording's [peaks] over [lengthMs] with its unknown stretches (below zero) taken from its [clips]' own outlines: each
 * one's values, where it starts in the recording and (as stepMs) how long it is.
 */
internal fun withClips(peaks: FloatArray, lengthMs: Long, clips: List<Loud>): FloatArray {
    if (lengthMs <= 0 || clips.isEmpty() || peaks.none { it < 0f }) return peaks
    val out = peaks.copyOf()
    for (i in out.indices) {
        if (out[i] >= 0f) continue
        val from = i * lengthMs / out.size; val to = maxOf(from + 1, (i + 1) * lengthMs / out.size)
        for (c in clips) {
            val n = c.values.size; val long = c.stepMs
            if (n == 0 || long <= 0 || to <= c.fromMs || from >= c.fromMs + long) continue
            val a = ((from - c.fromMs).coerceAtLeast(0) * n / long).toInt().coerceIn(0, n - 1)
            val b = ((to - c.fromMs).coerceAtMost(long) * n / long).toInt().coerceIn(a + 1, n)
            for (j in a until b) out[i] = maxOf(out[i], c.values[j])
        }
    }
    return out
}

/** Sound as loudness, one value 0..1 (linear) every [stepMs] from [fromMs]. */
internal class Loud(val values: FloatArray, val fromMs: Long, val stepMs: Long)

/**
 * The phone's loudness [envelope] between [fromMs] and [toMs] as peaks are: it keeps the square root of the peak, one
 * value per 100 ms, so each is squared. Null when there is nothing but silence, or none of it.
 */
internal fun roughPeaks(envelope: List<Float>, fromMs: Long, toMs: Long): FloatArray? {
    val a = (fromMs / 100).toInt().coerceIn(0, envelope.size)
    val b = ((toMs + 99) / 100).coerceAtMost(envelope.size.toLong()).toInt()
    if (b <= a) return null
    return FloatArray(b - a) { val e = envelope[a + it]; e * e }.takeIf { p -> p.any { it > 0f } }
}

/** [values] in [bars] buckets, each the loudest it holds. */
internal fun bucketPeaks(values: FloatArray, bars: Int): FloatArray {
    if (bars <= 0 || values.isEmpty()) return FloatArray(0)
    return FloatArray(bars) { k ->
        val a = (k.toLong() * values.size / bars).toInt(); val b = maxOf(a + 1, ((k + 1).toLong() * values.size / bars).toInt())
        var p = values[minOf(a, values.size - 1)]; for (i in a + 1 until minOf(b, values.size)) p = maxOf(p, values[i]); p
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
internal data class ListClip(val r: Recording, val c: Clip, val file: String?, val inFile: Clip?, val n: Int, val by: String, val videoFile: String? = file,
                             /** on a session's card, where every clip goes by the time of day, recorded by OBS or not */
                             val inSession: Boolean = false) {
    /** "entry|clip id", the way the app names one clip everywhere */
    val id: String get() = "${r.file}|${c.id}"
    /** "obs file|clip id", the key of its video on this phone ([videoFile] may be the other recording of a clip that ran across two) */
    /** When it was, as its row says it: in an OBS recording the time in the recording; else the time of day. */
    val clock: String get() = if (inSession && r.startedAt > 0 && !c.unplaced) timeOfDay(r.startedAt + c.startMs) else if (file != null && inFile != null) BoothClock.hms(inFile.startMs) else clipClock(r, c)
    val videoKey: String? get() = (videoFile ?: file)?.let { "$it|${c.id}" }
}

/**
 * A card of the list: a session the phone kept ([kept]) with its clips and the OBS recordings it covers ([files]), or an OBS
 * recording [obs] that no session card holds.
 */
internal data class ListSession(val id: String, val at: Long, val title: String, val obs: ObsRecording?, val kept: Recording?, val clips: List<ListClip>,
                                /** nothing says when it was made: [at] is the earliest thing known about it */
                                val dateGuessed: Boolean = false,
                                val files: List<ObsRecording> = listOfNotNull(obs)) {
    val live: Boolean get() = obs?.live == true || kept?.live == true
    val lengthMs: Long get() = obs?.durationMs ?: kept?.let { k -> (k.shownToMs - k.shownFromMs).coerceAtLeast(0) } ?: 0L
    /** where the card's sound begins in the session's time: after any silence that was let go at its start */
    val fromMs: Long get() = kept?.shownFromMs ?: 0L

    /** Where clip [x] is in this card's own time (its sound's): a session's, or an OBS recording's. */
    fun place(x: ListClip): Pair<Long, Long>? = if (kept != null) x.c.startMs - fromMs to x.c.endMs - fromMs else x.inFile?.let { it.startMs to it.endMs }
}

/**
 * Whether the session [r] has a card of its own: it has sound of its own, or is going on now, or is an empty one that no OBS
 * recording covers. Only those without clips or recordings go on the auto-delete day ([ClipStore.pruneOldAudio]). One whose
 * sound is gone and was recorded goes under its recording, and one with clips but no sound at all keeps them as loose rows.
 */
internal fun isKeptSession(r: Recording) = r.session && (r.live || r.segments.isNotEmpty() || (r.obs.isEmpty() && r.clips.isEmpty()))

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

/**
 * The OBS recording whose video stands for clip [c]: the one it belongs to, unless only another of its entry's recordings
 * has one (made while a clip was still listed in both): then that one, so no video is lost from sight. [onPhone]: the
 * keys of the videos on this phone; [jobs]: the PC's, when they count too.
 */
internal fun videoFile(r: Recording, c: Clip, onPhone: Set<String>, jobs: List<VideoJob> = emptyList()): String? {
    val home = r.homeFile(c)
    fun has(f: String) = "$f|${c.id}" in onPhone || jobs.any { it.file == f && it.clipId == c.id && it.kind.isEmpty() && it.state != "cancelled" }
    if (home != null && has(home)) return home
    return r.obsFiles().firstOrNull { it != home && has(it) } ?: home?.takeIf(::has)
        // a video proves a stretch of OBS recording the entry has lost: it is still the clip's
        ?: onPhone.firstOrNull { it.endsWith("|${c.id}") }?.substringBeforeLast('|') ?: home
}

/** A clip as the booth list knows it: its number and who made it ("" when not known). */
internal data class OnList(val n: Int, val by: String)

/**
 * The list's cards and the clips none of them holds: a card for each session in [all] with the clips marked in it, then one for
 * each OBS recording in [obs] that no session card holds, with its clips from the other entries. A session with one recording
 * numbers its clips as on the booth list ([booth], by OBS file and clip id); otherwise in its own order. [me] names this
 * phone's own clips.
 */
internal fun listSessions(all: List<Recording>, obs: List<ObsRecording>, booth: Map<String, Map<String, OnList>>, me: String,
                          now: Long = System.currentTimeMillis(), videos: Set<String> = emptySet()): Pair<List<ListSession>, List<ListClip>> {
    val inCard = HashSet<String>()
    val kept = all.filter { isKeptSession(it) }
    val spanned = all.flatMapTo(HashSet()) { it.obsFiles() }
    val going = kept.firstOrNull { it.live }
    val sessions = kept.map { r ->
        val files = r.obsFiles().map { f -> obs.firstOrNull { it.file == f } ?: recordingOf(r, f) } +
            // the recording just begun, before the session has noted it
            obs.filter { r === going && it.live && it.file !in spanned }
        val one = files.singleOrNull()?.let { booth[it.file] }.orEmpty()
        val own = r.clips.sortedBy { it.startMs }
        val taken = own.mapNotNullTo(HashSet()) { one[it.id]?.n }
        val its = own.mapIndexed { i, c ->
            val file = r.homeFile(c)
            val on = file?.let { booth[it]?.get(c.id) }
            val n = when {
                files.size > 1 -> i + 1
                files.isEmpty() -> c.number.takeIf { it > 0 } ?: (i + 1)
                else -> one[c.id]?.n ?: generateSequence(i + 1) { it + 1 }.first { taken.add(it) }
            }
            ListClip(r, c, file, file?.let { r.partIn(it, c) } ?: c, n, on?.by?.ifBlank { null } ?: me, videoFile(r, c, videos), inSession = true)
        }
        its.forEach { inCard += it.id }
        val at = r.startedAt + r.shownFromMs
        ListSession(r.file, at, sessionWords(at, now = now), null, r, its, r.startGuessed, files)
    }
    val held = sessions.flatMapTo(HashSet()) { s -> s.files.map { it.file } }
    val others = all.filterNot { isKeptSession(it) }
    val recordings = obs.mapNotNull { o ->
        val its = others.flatMap { r ->
            val own = r.clips.associateBy { it.id }
            r.forObsFile(o.file).clips.mapNotNull { fc -> own[fc.id]?.let { Triple(r, it, fc) } }
        }
            .sortedBy { it.third.startMs }
            .mapIndexed { i, (r, c, fc) ->
                inCard += "${r.file}|${c.id}"
                val on = booth[o.file]?.get(c.id)
                ListClip(r, c, o.file, fc, on?.n ?: (i + 1), on?.by?.ifBlank { null } ?: me, videoFile(r, c, videos))
            }
        if (o.file in held && its.isEmpty()) null
        else ListSession(o.file, o.startedAt, sessionWords(o.startedAt, now = now), o, null, its, all.any { it.file == o.file && it.startGuessed })
    }
    val loose = all.flatMap { r -> r.clips.filter { "${r.file}|${it.id}" !in inCard }.map { c -> ListClip(r, c, null, null, c.number, me, videoFile(r, c, videos)) } }
    return (recordings + sessions) to loose
}

/** OBS recording [file] as session [r] alone knows it (one taken off the list here isn't in the phone's list of them). */
private fun recordingOf(r: Recording, file: String): ObsRecording {
    val spans = r.obsSpans().filter { it.file == file }
    return ObsRecording(file, spans.minOf { r.startedAt + it.fromMs - it.fileStartMs }, spans.maxOf { it.fileStartMs + it.toMs - it.fromMs }, false,
        endedAt = spans.maxOf { r.startedAt + it.toMs })
}

/**
 * When clip [c]'s card says it began: its session's start, else the start of the OBS recording in [obs] that holds it (not the
 * entry's own, which may be later or on the next day), else when it was made.
 */
internal fun cardStart(r: Recording, c: Clip, obs: List<ObsRecording>): Long =
    if (isKeptSession(r)) r.startedAt else obs.firstOrNull { o -> r.forObsFile(o.file).clips.any { it.id == c.id } }?.startedAt ?: c.createdAt

/** What a search or the chips ask for: words, Starred, Has a video, Has a note, one tag. [on] when anything but All is chosen. */
internal data class ListFilter(val query: String = "", val starred: Boolean = false, val video: Boolean = false, val note: Boolean = false, val tag: String? = null) {
    val on: Boolean get() = query.isNotBlank() || starred || video || note || tag != null
}

/** Whether [c] matches what was typed: its note, name, tags, number ("clip 4") or the time it was cut ("10:32"). */
internal fun clipMatches(r: Recording, c: Clip, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    return listOf(c.note, c.name, c.fullName() ?: "", c.tags.joinToString(" ") { tagLabel(it) }, clipTitle(r, c),
        if (c.number > 0) "clip ${c.number}" else "", clipClock(r, c)).any { it.lowercase().contains(q) }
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

/**
 * One line of the Recordings list, in order; [key] stays the same while the list changes, so the list keeps its place.
 * [hue] is the colour of its date: every ring under one date heading has it.
 */
internal sealed class Line(val key: String) {
    var hue: DayHue = DayHue.WEEKDAY
    /** the day of the date heading it lies under ("2026-12-26"), which a recording carried past midnight doesn't share */
    var boxKey = ""
    /** a date's heading, above its rings: the day ([at] a moment of it), and how many [sessions] and [clips] stand under it */
    class DayHead(val at: Long, val day: String, val sessions: Int, val clips: Int) : Line("day-$day")
    /** the foot of a card's ring, its round bottom corners (the header of the card begins the ring) */
    class RingFoot(card: String) : Line("ringfoot-$card")
    /** the clear space between one ring and the next of the same date */
    class Gap(card: String) : Line("gap-$card")
    /** a session card's header: its time, facts and ⋮; it sticks under the search while its open rows scroll */
    class Head(val s: ListSession, val open: Boolean) : Line("head-${s.id}")
    /** the header of a card of clips no OBS recording holds, made on one day ([at], the newest of them) */
    class Loose(val at: Long, val clips: List<ListClip>, id: String) : Line("loose-$id")
    /** a search's card: the session [s] (or, null, clips no OBS recording holds) made at [at], holding [shown] of its [of] clips, [videos] of them with a video here */
    class Match(val s: ListSession?, val at: Long, val shown: Int, val of: Int, val videos: Int, id: String) : Line("match-$id")
    /** a folded session's sound */
    class Strip(val s: ListSession) : Line("strip-${s.id}")
    /** an open session's Play and sound with the clips' numbers */
    class Sound(val s: ListSession) : Line("sound-${s.id}")
    /** what was let go as silence at a session's ends */
    class Silence(val s: ListSession, val words: String) : Line("silence-${s.id}")
    /** time the phone was away, between the clips before and after it */
    class Away(val s: ListSession, val atMs: Long, val lengthMs: Long) : Line("away-${s.id}-$atMs")
    /** the live session while it has nothing in it: a card of its own kind, with a dashed ring */
    class Empty(val s: ListSession) : Line("head-${s.id}")
    /** an open session's line about OBS's sound */
    class SyncLine(val s: ListSession) : Line("sync-${s.id}")
    /** an open session's clip list line, one for each recording ([file]) */
    class SendLine(val s: ListSession, val files: List<String>) : Line("send-${s.id}")
    /** a clip in its card ([s] its session, null in a card of loose clips); [last] the card's last clip (no hairline under it) */
    class Row(val x: ListClip, val s: ListSession?, val last: Boolean = false) : Line("clip-" + (s?.id ?: "") + "|" + x.id)
    /** an open session without clips: what to do (and, for a kept session, Make a clip from the sound) */
    class NoClips(val s: ListSession) : Line("none-${s.id}")
    class OnlyController(val s: ListSession) : Line("only-${s.id}")
    /** where a card's parts end: the line before it is the card's last */
    class Foot(id: String) : Line("foot-$id")
    /** where an open session ends: its header stops sticking here */
    class End(val s: ListSession) : Line("end-${s.id}")
    class Count(val shown: Int, val total: Int) : Line("count")
}

/** A recording that starts this soon after the one before it ends (or before that) is the same session, past midnight too. */
internal const val SESSION_JOIN_MS = 10 * 60_000L

/**
 * An OBS recording as the date boxes count it. [lengthMs] 0: not known, unless [live] (then its length so far). [endedAt]: when
 * OBS stopped it (0: not known), which after a pause is later than its start and length say.
 */
internal data class RecTimes(val file: String, val startedAt: Long, val lengthMs: Long, val live: Boolean = false, val endedAt: Long = 0)

/**
 * For each recording, by file: a moment of its date box's day, the start of the recording its session began with. A file
 * given twice counts once, with the earlier start, the longer length and the later end. Worked out over all of them, before a search
 * narrows anything.
 */
internal fun sessionDays(all: List<RecTimes>): Map<String, Long> {
    val days = HashMap<String, Long>()
    var end: Long? = null
    var began = 0L
    all.groupBy { it.file }.map { (file, same) -> RecTimes(file, same.minOf { it.startedAt }, same.maxOf { it.lengthMs }, same.any { it.live }, same.maxOf { it.endedAt }) }
        .sortedWith(compareBy<RecTimes> { it.startedAt }.thenBy { it.file })
        .forEach { r ->
            val last = end
            if (last == null || r.startedAt - last > SESSION_JOIN_MS) began = r.startedAt
            days[r.file] = began
            end = if (r.live || r.lengthMs > 0 || r.endedAt > 0) maxOf(r.startedAt + r.lengthMs, r.endedAt) else null
        }
    return days
}

/**
 * A card of the list: a session, or clips no OBS recording holds; [at] when it began, [clips] how many it shows, [lines] what
 * it draws, [day] a moment of the day whose date heading it goes under.
 */
private class Card(val at: Long, val session: Boolean, val clips: Int, val lines: List<Line>, val day: Long = at, val ringed: Boolean = true)

/** The cards of each day under the date's heading, each in its own ring of that day's colour, a gap between them. */
private fun boxes(cards: List<Card>, date: (Long) -> String): MutableList<Line> {
    // [cards] is newest first, so the box holding the newest thing is on top
    val days = LinkedHashMap<String, MutableList<Card>>()
    for (card in cards) days.getOrPut(date(card.day)) { mutableListOf() } += card
    val hues = boxHues(days.values.map { it.first().day })
    val out = ArrayList<Line>()
    days.entries.forEachIndexed { i, (day, its) ->
        val box = ArrayList<Line>()
        box += Line.DayHead(its.first().day, day, its.count { it.session }, its.sumOf { it.clips })
        its.forEachIndexed { k, card ->
            val id = card.lines.first().key
            if (k > 0) box += Line.Gap(id)
            box += card.lines
            if (card.ringed) box += Line.RingFoot(id)
        }
        box.forEach { it.boxKey = day; it.hue = hues[i] }
        out += box
    }
    return out
}

/**
 * The whole list, newest first: a heading for each day, under it a ringed card for each session (open or folded, as [open] says)
 * and for each run of clips no OBS recording holds, in their place by time. With a filter: the same cards holding only the
 * clips that pass, then how many. [hasVideo] says whether a clip's video is on this phone; [controller]: this phone may get
 * videos from the PC. [date] is a day's key.
 */
internal fun listLines(sessions: List<ListSession>, loose: List<ListClip>, open: (String) -> Boolean, filter: ListFilter, hasVideo: (ListClip) -> Boolean,
                       controller: Boolean, date: (Long) -> String = ::dateKey, sent: Set<String> = emptySet(),
                       recorded: List<RecTimes> = emptyList(), empty: String? = null): List<Line> {
    // from every recording known, whatever the search shows
    val days = sessionDays(recorded + sessions.mapNotNull { s -> s.obs?.let { RecTimes(it.file, it.startedAt, it.durationMs, it.live, it.endedAt) }
        ?: s.files.takeIf { it.isNotEmpty() }?.let { RecTimes(s.id, s.at, s.lengthMs, s.live) } })
    fun rows(xs: List<ListClip>, s: ListSession?) = xs.mapIndexed { i, x -> Line.Row(x, s, last = i == xs.lastIndex) }
    if (filter.on) {
        val all = sessions.flatMap { s -> s.clips.map { it to s } } + loose.map { it to null }
        val shown = all.filter { (x, _) -> passes(x, filter, hasVideo(x)) }
        // a session's matches in its card; the loose ones in a card of their day
        val cards = shown.groupBy { (x, s) -> s?.id ?: ("loose " + date(x.c.createdAt)) }.map { (id, list) ->
            val s = list.first().second
            val at = s?.at ?: list.maxOf { it.first.c.createdAt }
            val of = s?.clips?.size ?: loose.count { date(it.c.createdAt) == date(at) }
            // a session's in its own order; loose ones newest first, as the whole list has them
            val xs = (if (s == null) list.sortedByDescending { (x, _) -> x.c.createdAt } else list.sortedBy { (x, _) -> s.place(x)?.first ?: x.c.createdAt })
                .map { it.first }
            Card(at, s != null, xs.size, listOf(Line.Match(s, at, list.size, of, list.count { hasVideo(it.first) }, id)) + rows(xs, s) + Line.Foot("match-$id"), s?.let { days[it.id] } ?: at)
        }.sortedByDescending { it.at }
        return boxes(cards, date).apply { add(Line.Count(shown.size, all.size)) }
    }
    val entries: List<Pair<Long, Any>> = (sessions.map { it.at to it } + loose.map { it.c.createdAt to it }).sortedByDescending { it.first }
    val cards = ArrayList<Card>()
    var i = 0
    while (i < entries.size) {
        val (at, e) = entries[i]
        if (e is ListClip) {
            // the loose clips next to each other made on one day: one card
            val day = date(at)
            var j = i
            while (j < entries.size && entries[j].second is ListClip && date(entries[j].first) == day) j++
            val run = entries.subList(i, j).map { it.second as ListClip }
            val id = day + "|" + run.first().id
            cards += Card(at, false, run.size, listOf<Line>(Line.Loose(at, run, id)) + rows(run, null) + Line.Foot("loose-$id"))
            i = j
            continue
        }
        val s = e as ListSession
        if (s.id == empty && s.live && s.clips.isEmpty() && s.files.isEmpty()) {
            cards += Card(at, true, 0, listOf(Line.Empty(s)), days[s.id] ?: at, ringed = false)
            i++
            continue
        }
        val o = open(s.id)
        val lines = ArrayList<Line>()
        lines += Line.Head(s, o)
        if (!o) lines += Line.Strip(s)
        else {
            lines += Line.Sound(s)
            s.kept?.silence?.let { silenceWords(it.cutMs, it.bytes) }?.let { lines += Line.Silence(s, it) }
            if (s.kept != null && s.files.isNotEmpty()) lines += Line.SyncLine(s)
            listFiles(s, sent).takeIf { it.isNotEmpty() }?.let { lines += Line.SendLine(s, it) }
            if (s.clips.isEmpty()) lines += Line.NoClips(s)
            // the clips in order, each time away of a minute or more between those before and after it
            val away = s.kept?.away.orEmpty().filter { it.lengthMs >= 60_000 }.sortedBy { it.atMs }.toMutableList()
            fun awayUpTo(ms: Long) {
                while (away.isNotEmpty() && away.first().atMs <= ms) away.removeAt(0).let { lines += Line.Away(s, it.atMs, it.lengthMs) }
            }
            s.clips.forEachIndexed { k, x ->
                awayUpTo(x.c.startMs)
                val next = s.clips.getOrNull(k + 1)
                lines += Line.Row(x, s, last = next == null || away.isNotEmpty() && away.first().atMs <= next.c.startMs)
            }
            awayUpTo(Long.MAX_VALUE)
            if (!controller && s.clips.any { it.file != null }) lines += Line.OnlyController(s)
        }
        lines += Line.Foot(s.id)
        lines += Line.End(s)
        cards += Card(at, true, s.clips.size, lines, days[s.id] ?: at)
        i++
    }
    return boxes(cards, date)
}

/** "2 recordings · 5 clips", as a date box's heading says it; a day of loose clips only says its clips. */
internal fun dayFacts(sessions: Int, clips: Int): String = listOfNotNull(
    if (sessions > 0) (if (sessions == 1) "1 recording" else "$sessions recordings") else null,
    if (clips == 1) "1 clip" else if (clips == 0) "no clips" else "$clips clips").joinToString(" · ")

/** "1 clip · not in an OBS recording": a card of clips no OBS recording holds; a search's says "1 of 2 clips · …". */
internal fun looseFacts(clips: Int, of: Int = clips): String =
    (if (of == clips) clipsWords(clips) else "$clips of ${clipsWords(of)}") + " · not in an OBS recording"

/** A date in full, in the device's language and order: "Sunday, 27 December 2026". */
internal fun fullDate(at: Long, locale: java.util.Locale = java.util.Locale.getDefault()): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL, locale).format(java.util.Date(at))

/** The quiet line under a date: "Today · 2 recordings · 1 clip"; a day that is neither today nor yesterday says only what it holds. */
internal fun dayLine(at: Long, sessions: Int, clips: Int, now: Long = System.currentTimeMillis()): String =
    listOfNotNull(nearDay(at, now), dayFacts(sessions, clips)).joinToString(" · ")

/** "Today", "Yesterday", or null for any other day: the one place that decides it. */
internal fun nearDay(at: Long, now: Long = System.currentTimeMillis()): String? {
    val day = java.util.Calendar.getInstance().apply { timeInMillis = now }
    if (dateKey(at) == dateKey(now)) return "Today"
    day.add(java.util.Calendar.DAY_OF_YEAR, -1)
    return if (dateKey(at) == dateKey(day.timeInMillis)) "Yesterday" else null
}

private fun yearOf(at: Long) = java.util.Calendar.getInstance().apply { timeInMillis = at }.get(java.util.Calendar.YEAR)

/**
 * A session's day in words, with its time: "Today, 09:30", "Yesterday, 19:00", "Sunday, 10:00" (the date's heading has
 * the day and month); another year's adds it: "Sunday, 10:00 · 2025". Without [time]: "Today", "Sunday" (a card of loose clips).
 */
internal fun sessionWords(at: Long, time: Boolean = true, now: Long = System.currentTimeMillis(), locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val day = nearDay(at, now) ?: java.text.SimpleDateFormat("EEEE", locale).format(java.util.Date(at))
    val words = if (time) day + ", " + java.text.SimpleDateFormat("HH:mm", locale).format(java.util.Date(at)) else day
    return if (yearOf(at) != yearOf(now)) words + " · " + yearOf(at) else words
}

/** A session named with its date, where no date heading is over it (Clip info, the player): "Sunday 13 Dec, 10:00"; another year's "… 2025, 10:00". */
internal fun sessionDateWords(at: Long, now: Long = System.currentTimeMillis(), locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val thisYear = yearOf(at) == yearOf(now)
    return java.text.SimpleDateFormat(if (thisYear) "EEEE d MMM, HH:mm" else "EEEE d MMM yyyy, HH:mm", locale).format(java.util.Date(at))
}

/**
 * The colour of a day: Sunday blue, Saturday teal, Monday to Friday violet; rose is only a neighbour's way out. Never green,
 * amber or red, which stay for states.
 */
internal enum class DayHue { SUNDAY, SATURDAY, WEEKDAY, OTHER }

internal fun dayHue(at: Long): DayHue = when (java.util.Calendar.getInstance().apply { timeInMillis = at }.get(java.util.Calendar.DAY_OF_WEEK)) {
    java.util.Calendar.SUNDAY -> DayHue.SUNDAY
    java.util.Calendar.SATURDAY -> DayHue.SATURDAY
    else -> DayHue.WEEKDAY
}

/** Colours a glance could take for one another: the same, blue by violet, violet by rose. */
internal fun alike(a: DayHue, b: DayHue): Boolean = a == b || setOf(a, b) == setOf(DayHue.SUNDAY, DayHue.WEEKDAY) || setOf(a, b) == setOf(DayHue.WEEKDAY, DayHue.OTHER)

/**
 * A colour for each date box, [days] newest first: the day's own, unless that would sit by a box of the same or a look-alike
 * colour. Chosen from the oldest up, so a new day on top never recolours the ones under it.
 */
internal fun boxHues(days: List<Long>): List<DayHue> {
    val out = MutableList(days.size) { DayHue.WEEKDAY }
    var below: DayHue? = null
    for (i in days.indices.reversed()) {
        val pick = (listOf(dayHue(days[i])) + DayHue.entries).first { h -> below == null || !alike(h, below!!) }
        out[i] = pick; below = pick
    }
    return out
}

/** The session's OBS recordings that have a clip list (clips, or a list sent before), in time order. */
internal fun listFiles(s: ListSession, sent: Set<String>): List<String> =
    s.files.filter { f -> (if (s.obs != null) s.clips.isNotEmpty() else s.clips.any { it.file == f.file }) || f.file in sent }.map { it.file }

/** Where a recording's clip list stands with the PC (or, for a listener, the booth). */
internal enum class ListKind { LOCKED, NEW, CHANGED, SENDING, LATEST, FAILED }

/** [words] say it; [key] is what can be done ("" nothing), [keyName] for TalkBack. */
internal data class ListState(val kind: ListKind, val words: String, val key: String, val keyName: String)

/**
 * The one state of a clip list, the same wherever it is spoken of. [now]: each clip as it is on this phone
 * (ClipLists.signatures); [sentSigs] and [sentIds]: as the PC last answered that it has them, at [sentAt] ("12:40"; null:
 * never); [sending]; [failed]: why the list as it is now didn't go. Locked, with the reason: not connected, nobody chosen as
 * controller, or a listener the booth hasn't allowed.
 */
internal fun clipListState(now: Map<String, String>, connected: Boolean, controller: Boolean, hasController: Boolean, canSend: Boolean,
                           sentAt: String?, sentSigs: Map<String, String>, sentIds: List<String>, sending: Boolean, failed: String?): ListState {
    val who = if (controller) "PC" else "booth"
    val full = if (controller) "Send clip list to the PC" else "Send my clip list to the booth"
    val reason = when {
        !connected -> "Connect to the PC to send the clip list."
        controller -> null
        !hasController -> "Nobody can send clip lists until the booth chooses a controller."
        !canSend -> "The booth hasn't let this phone send clip lists. You still hear the service and keep your own clips."
        else -> null
    }
    val changes = if (sentAt == null) 0 else ClipLists.changes(now, sentSigs, sentIds)
    return when {
        reason != null -> ListState(ListKind.LOCKED, reason, "", full)
        sending -> ListState(ListKind.SENDING, "Updating…", "", full)
        failed != null -> ListState(ListKind.FAILED, failed, "Try again", "Try sending the clip list again")
        sentAt == null -> ListState(ListKind.NEW, if (controller) "Not on the PC yet" else "The booth doesn't have it yet", "Send", full)
        changes > 0 -> ListState(ListKind.CHANGED, "The $who has an older list · " + (if (changes == 1) "1 change" else "$changes changes"), "Update the $who",
            "Update the $who's clip list")
        // noted by an older version, which didn't keep what each clip was
        sentSigs.isEmpty() && now.isNotEmpty() -> ListState(ListKind.CHANGED, "Sent before this update", "Update the $who", "Update the $who's clip list")
        else -> ListState(ListKind.LATEST, "The $who has your latest clip list · " + (if (now.isEmpty()) "no clips" else sentAt), "Send again", "Send the clip list again")
    }
}

/** The lists a Send, Update or Try again is about. */
internal val ListState.needsSending get() = kind == ListKind.NEW || kind == ListKind.CHANGED || kind == ListKind.FAILED

/**
 * Several recordings' clip lists ([states], each from [clipListState]) said as one: the first of locked, being sent, failed,
 * to send, all sent. [newest]: when any of them was last sent ("20:07").
 */
internal fun sumListStates(states: List<ListState>, controller: Boolean, newest: String?): ListState {
    val who = if (controller) "PC" else "booth"
    val to = states.filter { it.needsSending }
    val failed = states.filter { it.kind == ListKind.FAILED }
    fun lists(n: Int) = if (n == 1) "1 clip list" else "$n clip lists"
    val send = "Send ${lists(to.size)} to the $who"
    states.firstOrNull { it.kind == ListKind.LOCKED }?.let { return it }
    if (states.any { it.kind == ListKind.SENDING }) return ListState(ListKind.SENDING, "Updating…", "", send)
    if (failed.isNotEmpty()) return ListState(ListKind.FAILED, failed.singleOrNull()?.words ?: "${lists(failed.size)} couldn't be sent",
        "Try again", "Try sending ${lists(to.size)} to the $who again")
    val n = to.size
    return when {
        n == 0 -> ListState(ListKind.LATEST, "The $who has your latest clip lists" + newest?.let { " · $it" }.orEmpty(), "Clip list", "Open the clip lists")
        to.all { it.kind == ListKind.NEW } -> ListState(ListKind.NEW, when {
            n == states.size -> if (controller) "Not on the PC yet" else "The booth doesn't have it yet"
            n == 1 -> "1 clip list isn't on the $who yet"
            else -> "$n clip lists aren't on the $who yet"
        }, "Send", send)
        to.all { it.kind == ListKind.CHANGED } -> ListState(ListKind.CHANGED, "The $who has $n older clip " + if (n == 1) "list" else "lists",
            "Update the $who", "Update ${lists(n)} on the $who")
        else -> ListState(ListKind.CHANGED, "${lists(n)} to send", "Send", send)
    }
}

/** One recording's row in the "Clip lists" box: its clips and how its list stands, in short. [at]: when it was sent. */
internal fun listRowWords(st: ListState, clips: Int, at: String?, controller: Boolean): String {
    val who = if (controller) "PC" else "booth"
    return (when (clips) { 0 -> "no clips"; 1 -> "1 clip"; else -> "$clips clips" }) + " · " + when (st.kind) {
        ListKind.LOCKED -> "can't be sent now"
        ListKind.SENDING -> "updating…"
        ListKind.FAILED -> "couldn't be sent"
        ListKind.NEW -> "not on the $who yet"
        ListKind.CHANGED -> "older on the $who"
        ListKind.LATEST -> "on the $who" + at?.let { ", $it" }.orEmpty()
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

/** "0:45 missing": the short words for a finished video that lacks part of its clip; null when nothing is. */
internal fun missingWords(warning: String, missing: List<Skip>): String? {
    val ms = if (warning.isBlank()) 0L else missing.sumOf { (it.toMs - it.fromMs).coerceAtLeast(0) }
    return if (ms > 0) clipLength(((ms + 500) / 1000 * 1000).coerceAtLeast(1000)) + " missing" else null
}

/**
 * How much of [c] (its cut-outs aside) no stretch of any OBS recording covers: pauses and an early stop included. [spans] are
 * the entry's, in its own time. Under a second is only the seams between status messages. The browser has the same rule.
 */
internal fun notRecordedMs(c: Clip, spans: List<ObsSpan>): Long {
    var missing = 0L
    for ((from, to) in c.keptParts()) {
        var at = from
        for (x in spans.sortedBy { it.fromMs }) {
            if (x.toMs <= at || x.fromMs >= to) continue
            missing += (x.fromMs - at).coerceAtLeast(0)
            at = maxOf(at, x.toMs)
        }
        missing += (to - at).coerceAtLeast(0)
    }
    return if (missing < 1000) 0 else missing
}

internal fun notRecordedWords(ms: Long, elsewhere: Boolean = false): String? =
    if (ms > 0) clipLength((ms + 500) / 1000 * 1000) + " of this clip " + (if (elsewhere) "isn't in this recording" else "wasn't recorded") + ", so it won't be in the video." else null

/** Clip info's two quiet lines about one file: what it is and how big ([title]), and where it is. */
internal data class FileFacts(val title: String, val place: String)

internal const val IN_APP = "In the app's own storage"
internal const val VIDEO_IN_APP = "Only in the app's own storage, not in your folder"
internal const val ON_PC = "On the PC"

/** "Sound · 42 MB", counted as the video card counts ([mbText]); a size that isn't known is left out. */
internal fun sizeLine(what: String, bytes: Long?): String =
    if (bytes == null || bytes <= 0) what else "$what · ${mbText(bytes)}"

/** A file of saved sound: its size and the stretch of the session it holds. */
internal data class Piece(val bytes: Long, val fromMs: Long, val toMs: Long)

/**
 * How many bytes of [pieces] the [kept] stretches of a clip use: from each file the share of its time that is kept, cut-outs
 * left out. Null when none of it is in them, or a file used doesn't say how long it is.
 */
internal fun stretchBytes(pieces: List<Piece>, kept: List<Pair<Long, Long>>): Long? {
    var sum = 0.0
    for (p in pieces) {
        val used = kept.sumOf { (a, b) -> (minOf(b, p.toMs) - maxOf(a, p.fromMs)).coerceAtLeast(0) }
        if (p.toMs <= p.fromMs) { if (kept.any { it.second > p.fromMs }) return null else continue }
        sum += p.bytes.toDouble() * used / (p.toMs - p.fromMs)
    }
    return Math.round(sum).takeIf { it > 0 }
}
