package dev.sharptalons.obsdirector.ui

/*
 * The thinking behind the clip and session pages, kept free of Compose so it can be tested on its own:
 * which one state a clip's video is in (the video card, and the one status line of a session's clip row),
 * which clip numbers over the session's sound share a pill, and the session's sound across an OBS recording.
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
            button = "Extract video", buttonName = "Extract video using clip", act = VideoAct.EXTRACT, short = "Sound only")
        else VideoCard(VideoStep.NONE, VideoTone.PLAIN, "No video yet", "Only the booth can extract it",
            button = "Ask the booth", buttonName = "Ask the booth for the video", act = VideoAct.ASK, short = "Sound only")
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
