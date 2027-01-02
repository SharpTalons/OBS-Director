package dev.sharptalons.obsdirector.core

import kotlinx.serialization.Serializable

/** One clip inside a recording. Times are milliseconds from the start of the recording file. */
@Serializable
data class Clip(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val note: String = "",
    val tags: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /** the OBS recording's name when the clip started, or the name OBS would have given one */
    val name: String = "",
    /** its number among the clips with that [name]: 1, 2, 3… */
    val number: Int = 0,
    /** the name the person gave it (Save as copy asks for one); "" it goes by its number and note */
    val title: String = "",
    /** saved after the app closed while the clip ran: it ends where the saved sound ends */
    val recovered: Boolean = false,
    /** where its sound comes from: "live" (the phone's own copy) or "obs" (the synced OBS copy) */
    val audioSource: String = "live",
    /** the person chose the source (Use live sound / Use the OBS copy): the app leaves it alone */
    val sourceChosen: Boolean = false,
    /** when its sound was last put together from the OBS copy */
    val repairedAt: Long = 0,
    /** that sound, an .m4a in filesDir/repaired, and the session time its start stands for */
    val repairedFile: String = "",
    val repairedFromMs: Long = 0,
    val repairedToMs: Long = 0,
    /** the name of the PC the phone was connected to when the clip was made (0.11.4 on) */
    val pc: String = "",
    /** the clip's own copy of its sound (an .m4a in filesDir/clipaudio) and the session time it covers; see [ClipKeeper] */
    val ownFile: String = "",
    val ownFromMs: Long = 0,
    val ownToMs: Long = 0,
    /** starred, so the best clips are easy to find */
    val favourite: Boolean = false,
    /** parts cut out of the middle (Cut out in the editor), in the same times as [startMs]; playback and videos skip them */
    val skips: List<Skip> = emptyList(),
    /** offered to the booth list (Suggest to the booth): later changes go to the booth too */
    val suggested: Boolean = false,
    /** put back by a rescue: its own copy of the sound is never cut again from the session, nor thrown away for a new one */
    val rebuilt: Boolean = false,
    /** what of it the rescue had to guess, so a better source can fill just that; what the person changes leaves the list */
    val guessed: List<String> = emptyList(),
    /** where it is in its session is only an estimate: its sound comes from its own copy */
    val unplaced: Boolean = false,
    /** the id a rescue had given it, until the PC said which clip it is */
    val was: String = "",
    /** its times are a PC's, a sent list's or a video's: only where its own copy lies is still a guess */
    val timed: Boolean = false,
    /** the person set its times by its own copy of the sound: it goes on playing that copy, and is never moved for them */
    val ownOnly: Boolean = false,
    /** what Tighten did to it, for Undo ([Tighten]); never sent to the PC */
    val tight: Tightened? = null,
) {
    /** its sound is its own copy */
    val fromOwn: Boolean get() = unplaced || ownOnly

    /** Its sound comes from the clean OBS copy, and that copy covers [fromMs]..[toMs]. */
    fun obsCovers(fromMs: Long, toMs: Long): Boolean =
        audioSource == "obs" && repairedFile.isNotEmpty() && fromMs >= repairedFromMs && toMs <= repairedToMs

    val lengthMs: Long get() = endMs - startMs

    /** what's left once the cut-out parts are taken away */
    val keptMs: Long get() = lengthMs - cleanSkips().sumOf { it.toMs - it.fromMs }

    /** the cut-outs inside the clip, sorted, overlapping ones merged */
    fun cleanSkips(): List<Skip> {
        val out = ArrayList<Skip>()
        for (k in skips.map { Skip(maxOf(startMs, it.fromMs), minOf(endMs, it.toMs)) }.filter { it.toMs - it.fromMs >= 100 }.sortedBy { it.fromMs }) {
            val last = out.lastOrNull()
            if (last != null && k.fromMs <= last.toMs) out[out.lastIndex] = Skip(last.fromMs, maxOf(last.toMs, k.toMs)) else out += k
        }
        return out
    }

    /** the parts that play: [startMs]..[endMs] less the cut-outs */
    fun keptParts(): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var at = startMs
        for (k in cleanSkips()) { if (k.fromMs > at) out += at to k.fromMs; at = maxOf(at, k.toMs) }
        if (endMs > at) out += at to endMs
        return out
    }

    /** what it is called in words: its own name, else its note */
    val label: String get() = title.trim().ifEmpty { note }

    /** Its own name; else "Clip 2 – Choir intro", or the note alone for a clip from before numbers. */
    fun shortName(): String = when {
        title.isNotBlank() -> title.trim()
        number > 0 -> "Clip $number" + (if (note.isNotBlank()) " – ${note.trim()}" else "")
        note.isNotBlank() -> note.trim()
        else -> "Clip"
    }

    /** "2026-11-28 19-02-11 clip 2 – Choir intro"; null for a clip from before names. */
    fun fullName(): String? = if (title.isNotBlank()) title.trim() else if (name.isBlank() || number <= 0) null
        else "$name clip $number" + (if (note.isNotBlank()) " – ${note.trim()}" else "")
}

/**
 * One OBS recording the phone was connected for: [file] is its name on the PC, [startedAt] when it
 * began (wall clock), [live] while OBS is still making it, [endedAt] the last moment this phone saw it (0: not known); after a
 * pause that is later than its start and length say. Worked out from the sessions' OBS spans.
 */
data class ObsRecording(val file: String, val startedAt: Long, val durationMs: Long, val live: Boolean, val endedAt: Long = 0) {
    val baseName: String get() = file.substringBeforeLast('.')
}

/** A clip's start, end and cut-outs before Tighten, and as Tighten left them. */
@Serializable
data class Tightened(val startMs: Long, val endMs: Long, val skips: List<Skip>, val toStartMs: Long, val toEndMs: Long, val toSkips: List<Skip>,
                     /** how sure its place was before ([Clip.unplaced] and the like): cutting it takes that away, Undo gives it back */
                     val unplaced: Boolean = false, val timed: Boolean = false, val ownOnly: Boolean = false, val guessed: List<String> = emptyList())

/** A part cut out of a clip's middle, in the clip's own times. */
@Serializable
data class Skip(val fromMs: Long, val toMs: Long)

/** A gap in the audio saved on the phone (Wi-Fi drop), in file time. */
@Serializable
data class Gap(val atMs: Long, val lengthMs: Long)

/**
 * A stretch of a session that OBS was recording: session time [fromMs] to [toMs] is the
 * recording [file] from [fileStartMs] on. A pause in OBS starts a new span.
 */
@Serializable
data class ObsSpan(
    val file: String,
    val fromMs: Long,
    val toMs: Long,
    val fileStartMs: Long,
    /** once its OBS copy is synced: synced time = this span's file time + [alignMs] (0.11.0) */
    val alignMs: Double? = null,
    val alignConfidence: Double = 0.0,
    /** the copies couldn't be lined up: clips in it keep the live sound */
    val alignFailed: Boolean = false,
    /** the session's own sound for this stretch is OBS's now ([SessionSwap]) */
    val swapped: Boolean = false,
) {
    /**
     * The recording's own time at [fromMs]: [fileStartMs] (what OBS said as the sound arrived) put right by [alignMs] once
     * that is known. Everything that goes between session time and the recording's time uses this.
     */
    val obsStartMs: Long get() = fileStartMs + Math.round(alignMs ?: 0.0)
}

/**
 * [spans] (in session order) with a fault of 0.37.0 and before put right: the first moments of a new recording were saved
 * under the name of the one before (the status naming it lagged the sound). Such a stretch is short, at the very start of
 * a file, and the next one, of another file, carries straight on from it: the two are one stretch of the second file.
 */
fun mendSpans(spans: List<ObsSpan>): List<ObsSpan> {
    var out: ArrayList<ObsSpan>? = null
    var i = 0
    while (i < spans.size) {
        val s = spans[i]
        val n = spans.getOrNull(i + 1)
        val stale = n != null && n.file != s.file && s.toMs - s.fromMs <= 5_000 && s.fileStartMs < 5_000 &&
            kotlin.math.abs(n.fromMs - s.toMs) <= 100 && kotlin.math.abs(n.fileStartMs - (s.fileStartMs + n.fromMs - s.fromMs)) <= 300
        if (stale) {
            if (out == null) out = ArrayList(spans.subList(0, i))
            out.add(n!!.copy(fromMs = s.fromMs, fileStartMs = (n.fileStartMs - (n.fromMs - s.fromMs)).coerceAtLeast(0)))
            i += 2
        } else { out?.add(s); i++ }
    }
    return out ?: spans
}

/** One piece of a session's saved audio (an .m4a in filesDir/sessions), from [startMs] to [endMs] of the session. */
@Serializable
data class AudioSeg(val name: String, val startMs: Long, val endMs: Long)

/**
 * Silent pieces of a session that were let go ([Quiet]): [fromMs] where the kept sound now begins (0: at the start),
 * [toMs] where it ends (0: at the end), how much went in time and room, and the files, which are gone or on their way.
 */
@Serializable
data class Silence(val fromMs: Long = 0, val toMs: Long = 0, val cutMs: Long = 0, val bytes: Long = 0, val files: List<String> = emptyList())

/**
 * One session: the time this phone was connected, with its own copy of the mix, and the clips
 * marked in it. Clip times are milliseconds from the start of the session, so clips don't
 * depend on OBS recording; [obs] says which stretches OBS was recording, for the editor's clip lists.
 *
 * Before 0.9.0 an entry was one OBS recording file ([session] false): its clip times are that
 * file's times, and its audio is [audioFile] from [audioOffsetMs].
 */
@Serializable
data class Recording(
    val file: String,
    val startedAt: Long,
    val durationMs: Long = 0,
    val live: Boolean = false,
    val clips: List<Clip> = emptyList(),
    val gaps: List<Gap> = emptyList(),
    /** local AAC copy of the session audio, relative to filesDir/sessions */
    val audioFile: String? = null,
    /** file time of the first sample in [audioFile] */
    val audioOffsetMs: Long = 0,
    /** loudness envelope, one value 0..1 per 100 ms of file time, for the adjust waveform */
    val envelope: List<Float> = emptyList(),
    /** name of the PC that saved this recording's clip list next to the file, once it has */
    val savedOnPc: String? = null,
    /** a session (0.9.0 on), not one OBS recording */
    val session: Boolean = false,
    /** the stretches OBS was recording, in session time */
    val obs: List<ObsSpan> = emptyList(),
    /** the session's saved audio, in pieces */
    val segments: List<AudioSeg> = emptyList(),
    /** where the saved audio has holes (lost packets never got back), in session time; [gaps] is the pre-0.9.0 file-time list */
    val sessionGaps: List<Gap> = emptyList(),
    /** made by a rescue from what was left: never cleared away by age */
    val rebuilt: Boolean = false,
    /** nothing says when it was made: [startedAt] is the earliest thing known about it */
    val startGuessed: Boolean = false,
    /** minutes lost in a Wi-Fi drop that OBS's sound has since filled in: where each begins and how long it is */
    val swapFills: List<Gap> = emptyList(),
    /** the wall moment its last sound arrived (0: not noted, an older version's) */
    val lastAt: Long = 0,
    /** where the phone was away and the session then went on: nothing was heard there */
    val away: List<Gap> = emptyList(),
    /** silent pieces let go at its start and end; null when none were */
    val silence: Silence? = null,
) {
    /** where the sound that is kept begins and ends, in session time; clip times don't move */
    val shownFromMs: Long get() = silence?.fromMs ?: 0
    val shownToMs: Long get() = silence?.toMs?.takeIf { it > 0 } ?: durationMs.takeIf { it > 0 } ?: segments.maxOfOrNull { it.endMs } ?: 0

    /** The OBS recordings this entry covers, in its own timeline. */
    fun obsSpans(): List<ObsSpan> = if (session) obs else listOf(ObsSpan(file, 0, Long.MAX_VALUE / 4, 0))

    /** Its saved audio, in its own timeline. */
    fun audioSegments(): List<AudioSeg> = if (session) segments else listOfNotNull(audioFile?.let { AudioSeg(it, audioOffsetMs, Long.MAX_VALUE / 4) })

    /** Where session time [ms] is in an OBS recording: its file and the time in it; null outside them. */
    fun toObsFile(ms: Long): Pair<String, Long>? =
        obsSpans().firstOrNull { ms >= it.fromMs && ms < it.toMs }?.let { it.file to (it.obsStartMs + ms - it.fromMs).coerceAtLeast(0) }

    /** Time [fileMs] of OBS recording [file] in this entry's own timeline; null when it isn't in it. */
    fun fromObsFile(file: String, fileMs: Long): Long? =
        obsSpans().firstOrNull { it.file == file && fileMs >= it.obsStartMs && fileMs < it.obsStartMs + (it.toMs - it.fromMs) }
            ?.let { it.fromMs + fileMs - it.obsStartMs }

    /** The OBS recording files this entry overlaps, in order. */
    fun obsFiles(): List<String> = obsSpans().map { it.file }.distinct()

    /** The one OBS recording clip [c] belongs to ([homeOf]); null when OBS recorded none of it. */
    fun homeFile(c: Clip): String? = homeOf(c, obsSpans())

    /** Clip [c]'s part inside [file], in that file's times, whether or not the clip belongs there; null when it has none. */
    fun partIn(file: String, c: Clip): Clip? = part(obsSpans().filter { it.file == file }, c)

    private fun part(spans: List<ObsSpan>, c: Clip): Clip? {
        val parts = spans.mapNotNull { s ->
            val a = maxOf(c.startMs, s.fromMs); val b = minOf(c.endMs, s.toMs)
            if (b > a) (s.obsStartMs + a - s.fromMs).coerceAtLeast(0) to (s.obsStartMs + b - s.fromMs).coerceAtLeast(0) else null
        }
        if (parts.isEmpty()) return null
        // the cut-outs, in the file's times too
        val skips = c.cleanSkips().flatMap { k -> spans.mapNotNull { s ->
            val a = maxOf(k.fromMs, s.fromMs); val b = minOf(k.toMs, s.toMs)
            if (b > a) Skip((s.obsStartMs + a - s.fromMs).coerceAtLeast(0), (s.obsStartMs + b - s.fromMs).coerceAtLeast(0)) else null
        } }
        return c.copy(startMs = parts.minOf { it.first }, endMs = parts.maxOf { it.second }, skips = skips)
    }

    /**
     * The clips that belong to one OBS recording ([homeFile]), as it sees them: each clip's part inside [file], in that
     * file's times. A clip that runs on from one recording into the next is in only one of them, and parts of it outside
     * are left out. For the list, the editor's clip lists and the sidecar files on the PC.
     */
    fun forObsFile(file: String): Recording {
        val all = obsSpans()
        val spans = all.filter { it.file == file }
        val mapped = if (spans.isEmpty()) emptyList() else clips.mapNotNull { c -> if (homeOf(c, all) == file) part(spans, c) else null }
        return copy(file = file, clips = mapped, session = false, obs = emptyList(), segments = emptyList())
    }
}

/**
 * Of the OBS recordings in [spans], the one holding the most of clip [c] (all its stretches in that file together, so a
 * pause counts both sides); at a tie, the one it starts in. Null when none holds any of it.
 */
fun homeOf(c: Clip, spans: List<ObsSpan>): String? {
    val held = LinkedHashMap<String, Long>(4)
    var startsIn: String? = null
    for (s in spans) {
        val n = minOf(c.endMs, s.toMs) - maxOf(c.startMs, s.fromMs)
        if (n <= 0) continue
        held[s.file] = (held[s.file] ?: 0L) + n
        if (c.startMs >= s.fromMs && c.startMs < s.toMs) startsIn = s.file
    }
    val most = held.values.maxOrNull() ?: return null
    return startsIn?.takeIf { held[it] == most } ?: held.entries.first { it.value == most }.key
}

/** Someone who has seen a message: the OBS desk, or a phone or browser with Desk open. */
@Serializable
data class DeskSeer(val name: String, val desk: Boolean = false, val at: Long = 0L)

/** One message in the desk chat, a group chat with the OBS desk and every connected device. */
@Serializable
data class DeskMessage(
    val id: String,
    /** written at the desk in OBS */
    val fromDesk: Boolean,
    val text: String,
    val at: Long = System.currentTimeMillis(),
    val seenAt: Long? = null,
    /** the sender's name: "Desk", or the phone or browser's name in OBS */
    val from: String = "",
    /** sent from this phone */
    val mine: Boolean = false,
    /** for this phone's own messages: sending (one grey tick), sent (OBS has it: two grey), seen (someone looked: two blue), failed */
    val state: String = "sent",
    /** for this phone's own messages: who has seen it, and when, oldest first */
    val seenBy: List<DeskSeer> = emptyList(),
    /** "message"; "alert" (shown on this phone only, with its actions); "note" (connection events) */
    val kind: String = "message",
    val severe: Boolean = false,
    /** alerts: what "Tell the desk" sends, and whether to offer Start recording */
    val deskText: String? = null,
    val offerStart: Boolean = false,
)

enum class Tag(val id: String, val label: String, val color: Long, val resolve: String) {
    KEY("key", "Key point", 0xFFE8C547, "Yellow"),
    FUNNY("funny", "Funny", 0xFFE58AB0, "Pink"),
    STORY("story", "Story", 0xFF7CC0E8, "Sky"),
    QA("qa", "Q&A", 0xFF3FC1C9, "Cyan");

    companion object {
        fun of(id: String): Tag? = entries.firstOrNull { it.id == id }
    }
}

/** A PC running the plugin, found by its beacon or typed in. */
data class FoundPc(
    val name: String,
    val ip: String,
    val port: Int,
    val obs: String = "",
    val plugin: String = "",
    val lastSeen: Long = System.currentTimeMillis(),
    /** The PC's own ID from its beacon, so one PC heard on two of its adapters is listed once. */
    val id: String = "",
)

/** What the plugin reports a few times a second. */
data class Status(
    val recActive: Boolean = false,
    val recPaused: Boolean = false,
    val fileTimeMs: Long = 0,
    val file: String = "",
    val container: String = "",
    val recBytes: Long = 0,
    val diskFreeMb: Long = -1,
    val streamActive: Boolean = false,
    val streamDurationMs: Long = 0,
    val streamKbps: Double = 0.0,
    val dropped: Int = 0,
    val totalFrames: Int = 0,
    val congestion: Double = 0.0,
    val cpu: Double = 0.0,
    val fps: Double = 0.0,
    val renderLag: Long = 0,
    val encodeLag: Long = 0,
    val scene: String = "",
    /** the name OBS would give a recording started now (Settings, Output, Filename Formatting) */
    val nextName: String = "",
    /** SystemClock.elapsedRealtime() when this arrived */
    val receivedAt: Long = 0,
)

enum class LinkState { DISCONNECTED, CONNECTING, CONNECTED, LOST }

data class Alert(
    val id: String,
    val severe: Boolean,
    val title: String,
    val body: String,
    val deskText: String? = null,
    val offerStartRecording: Boolean = false,
    val at: Long = System.currentTimeMillis(),
)
